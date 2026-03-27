package era

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import era.data.model.Contact
import era.managers.CallLogManager
import era.core.CallStateHandler
import era.managers.ContactManager
import era.managers.DoNotDisturbManager
import era.core.LinphoneCoreManager
import era.core.SipRegistrationManager
import era.utils.AppConstants
import era.utils.AppLifecycleObserver
import era.utils.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.linphone.core.Core

/**
 * Main Application class. Thin orchestrator that delegates to:
 * - [LinphoneCoreManager] — Linphone Core lifecycle, audio routing, call control
 * - [SipRegistrationManager] — SIP/P2P account config, registration refresh/retry
 * - [CallStateHandler] — call state broadcasts, auto-answer, call logging
 * - [NotificationHelper] — notification channels, incoming call notifications
 * - [AppLifecycleObserver] — foreground/background tracking, keep-alive service
 */
class EraApp : Application() {

    lateinit var coreManager: LinphoneCoreManager
        private set
    lateinit var sipRegistrationManager: SipRegistrationManager
        private set
    lateinit var notificationHelper: NotificationHelper
        private set

    private lateinit var callStateHandler: CallStateHandler
    private lateinit var lifecycleObserver: AppLifecycleObserver
    private lateinit var doNotDisturbManager: DoNotDisturbManager
    private lateinit var callLogManager: CallLogManager
    private lateinit var contactManager: ContactManager

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var cachedContacts: List<Contact> = emptyList()

    // ── Public accessors for backward compatibility ─────────────────────

    /** Direct access to Linphone Core (used by IncomingCallDialog, ContactsFragment, etc.) */
    val core: Core get() = coreManager.core

    val isCoreStopped: Boolean get() = coreManager.isCoreStopped
    val isInBackground: Boolean get() = lifecycleObserver.isInBackground

    var speakerOverride: Boolean?
        get() = coreManager.speakerOverride
        set(value) { coreManager.speakerOverride = value }

    // ── Lifecycle ───────────────────────────────────────────────────────

    override fun onCreate() {
        super.onCreate()

        applyDarkMode()
        registerLifecycleObserver()
        initializeManagers()

        // Heavy Linphone core init runs async — createCore on background, start on main
        appScope.launch {
            initializeCore()
        }
    }

    override fun onTerminate() {
        super.onTerminate()
        unregisterAndStop()
    }

    private fun applyDarkMode() {
        val prefs = getSharedPreferences(AppConstants.MAIN_SETTINGS, Context.MODE_PRIVATE)
        val isDark = prefs.getBoolean(AppConstants.DARK_MODE_ENABLED, false)
        AppCompatDelegate.setDefaultNightMode(
            if (isDark) AppCompatDelegate.MODE_NIGHT_YES
            else AppCompatDelegate.MODE_NIGHT_NO
        )
    }

    private fun initializeManagers() {
        coreManager = LinphoneCoreManager(this)
        callLogManager = CallLogManager(this)
        contactManager = ContactManager(this)
        doNotDisturbManager = DoNotDisturbManager(this)
        notificationHelper = NotificationHelper(this)
        sipRegistrationManager = SipRegistrationManager(
            context = this,
            getCore = { coreManager.core },
            isCoreAvailable = { coreManager.isCoreAvailable() }
        )
        callStateHandler = CallStateHandler(
            context = this,
            getCore = { coreManager.core },
            isCoreAvailable = { coreManager.isCoreAvailable() },
            isInBackground = { lifecycleObserver.isInBackground },
            getSpeakerOverride = { coreManager.speakerOverride },
            setSpeakerOverride = { coreManager.speakerOverride = it },
            callLogManager = callLogManager,
            doNotDisturbManager = doNotDisturbManager,
            sipRegistrationManager = sipRegistrationManager,
            notificationHelper = notificationHelper,
            appScope = appScope
        )

        notificationHelper.createNotificationChannels()

        // Defer non-critical init to avoid blocking startup
        appScope.launch {
            doNotDisturbManager.cleanUpObsoletePreferences()
            doNotDisturbManager.syncDoNotDisturbState()
        }
        refreshContactsCache()
    }

    private suspend fun initializeCore() {
        coreManager.initialize(
            sipPort = sipRegistrationManager.getSipPort(),
            onCallStateChanged = { call, state -> callStateHandler.onCallStateChanged(call, state) },
            onRegistrationStateChanged = { state, msg -> callStateHandler.onRegistrationStateChanged(state, msg) },
            onReady = {
                // Post SIP registration so it doesn't compete with first frame rendering
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    sipRegistrationManager.configureSipAccount()
                    sipRegistrationManager.startRegistrationRefreshCycle()
                    Log.d("EraApp", "Core initialized and SIP registration started")
                }, 500)
            }
        )
    }

    private fun registerLifecycleObserver() {
        lifecycleObserver = AppLifecycleObserver(
            app = this,
            onEnteredForeground = { onForegroundReturn() },
            onEnteredBackground = { /* keep-alive is handled by observer itself */ }
        )
        registerActivityLifecycleCallbacks(lifecycleObserver)
    }

    // ── Foreground / background transitions ─────────────────────────────

    private fun onForegroundReturn() {
        if (coreManager.isShuttingDown && !coreManager.isCoreStopped) {
            cancelShutdown()
            Log.d("EraApp", "Cancelled in-progress shutdown on foreground return")
        } else if (coreManager.isCoreStopped) {
            // Defer heavy core restart so the first frame renders immediately
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                restartCoreAndRegister()
            }, 100)
        }
    }

    // ── Core lifecycle: shutdown / restart ───────────────────────────────

    fun unregisterAndStop() {
        if (coreManager.isShuttingDown) return
        coreManager.isShuttingDown = true

        sipRegistrationManager.stopRegistrationRefreshCycle()
        coreManager.cancelAllHandlerCallbacks()

        sipRegistrationManager.unregisterThenDo { coreManager.finalizeStop() }
    }

    private fun cancelShutdown() {
        sipRegistrationManager.resetRetryCount()
        coreManager.cancelShutdown()
        sipRegistrationManager.configureSipAccount()
        sipRegistrationManager.startRegistrationRefreshCycle()
        Log.d("EraApp", "cancelShutdown: core kept alive")
    }

    fun restartCoreAndRegister() {
        if (!coreManager.isCoreStopped) {
            Log.d("EraApp", "restartCoreAndRegister: core is already running, skipping")
            return
        }

        Log.d("EraApp", "restartCoreAndRegister: restarting core after background stop")

        sipRegistrationManager.resetRetryCount()
        coreManager.prepareRestart()

        appScope.launch {
            coreManager.initialize(
                sipPort = sipRegistrationManager.getSipPort(),
                onCallStateChanged = { call, state -> callStateHandler.onCallStateChanged(call, state) },
                onRegistrationStateChanged = { state, msg -> callStateHandler.onRegistrationStateChanged(state, msg) },
                onReady = {
                    sipRegistrationManager.configureSipAccount()
                    coreManager.applyNetworkReachability()
                    sipRegistrationManager.startRegistrationRefreshCycle()
                    Log.d("EraApp", "restartCoreAndRegister: done")
                }
            )
        }
    }

    // ── Contacts ────────────────────────────────────────────────────────

    /**
     * Returns the cached contacts list. Call [refreshContactsCache] to update.
     * This is safe to call from the main thread (no DB access).
     */
    fun getContacts(): List<Contact> = cachedContacts

    /**
     * Reloads contacts from the database in the background and updates the cache.
     * Call this after adding/editing/deleting contacts or changing connection mode.
     */
    fun refreshContactsCache() {
        appScope.launch {
            try {
                val prefs = getSharedPreferences(AppConstants.SIP_SETTINGS, MODE_PRIVATE)
                val isP2PMode = prefs.getBoolean(AppConstants.CONNECTION_MODE_P2P, false)
                val mode = if (isP2PMode) AppConstants.P2P_MODE else AppConstants.SIP_MODE
                cachedContacts = contactManager.getContactsByMode(mode)
            } catch (e: Exception) {
                Log.e("EraApp", "Error refreshing contacts cache: ${e.message}", e)
            }
        }
    }

    // ── Facade methods (backward compatibility) ─────────────────────────

    fun isAutoAnswerEnabled() = sipRegistrationManager.isAutoAnswerEnabled()
    fun isSipConnected() = sipRegistrationManager.isSipConnected()
    fun refreshRegistration() = sipRegistrationManager.refreshRegistration()
    fun forceReRegister(onComplete: (Boolean) -> Unit) = sipRegistrationManager.forceReRegister(onComplete)
    fun updateAutoAnswerSetting(enabled: Boolean) = sipRegistrationManager.updateAutoAnswerSetting(enabled)
    fun reconfigureSip(onComplete: (() -> Unit)? = null) = sipRegistrationManager.reconfigureSip(onComplete)
    fun clearSipRegistration(onComplete: (Boolean) -> Unit) = sipRegistrationManager.clearSipRegistration(onComplete)
    fun getDoNotDisturbManager() = doNotDisturbManager
    fun cancelIncomingCallNotification() = notificationHelper.cancelIncomingCallNotification()
    fun close_call() = coreManager.closeCall()
}
