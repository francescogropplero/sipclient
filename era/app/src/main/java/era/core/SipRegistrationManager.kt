package era.core

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.edit
import org.linphone.core.*
import era.utils.AppConstants
import era.utils.SipUtils

/**
 * Manages SIP account configuration, registration lifecycle, and connection
 * status for both SIP Server and P2P modes.
 *
 * Depends on a running Linphone [Core] instance provided via [getCore].
 */
class SipRegistrationManager(
    private val context: Context,
    private val getCore: () -> Core,
    private val isCoreAvailable: () -> Boolean
) {
    companion object {
        private const val TAG = "SipRegistrationManager"
    }

    private val registrationHandler = Handler(Looper.getMainLooper())
    private val mainHandler = Handler(Looper.getMainLooper())
    private var registrationRetryCount = 0
    private var isRegistrationRefreshScheduled = false

    private val registrationRefreshRunnable = object : Runnable {
        override fun run() {
            refreshRegistration()
            registrationHandler.postDelayed(this, AppConstants.REGISTRATION_REFRESH_INTERVAL_MS)
        }
    }

    // ── Connection mode helpers ─────────────────────────────────────────

    fun isP2PMode(): Boolean {
        val prefs = context.getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
        return prefs.getBoolean(AppConstants.CONNECTION_MODE_P2P, false)
    }

    fun getSipPort(): Int {
        val prefs = context.getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
        val portString = if (isP2PMode()) {
            prefs.getString(AppConstants.P2P_PORT, AppConstants.APP_DEFAULT_PORT) ?: AppConstants.APP_DEFAULT_PORT
        } else {
            prefs.getString(AppConstants.SIP_PORT, AppConstants.APP_DEFAULT_PORT) ?: AppConstants.APP_DEFAULT_PORT
        }
        return try {
            portString.toInt()
        } catch (e: NumberFormatException) {
            AppConstants.APP_DEFAULT_PORT.toInt()
        }
    }

    // ── Connection status ───────────────────────────────────────────────

    fun isSipConnected(): Boolean {
        val prefs = context.getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
        return if (isP2PMode()) {
            val endpoint = prefs.getString(AppConstants.P2P_ENDPOINT, "") ?: ""
            val url = prefs.getString(AppConstants.P2P_URL, "") ?: ""
            val port = prefs.getString(AppConstants.P2P_PORT, AppConstants.APP_DEFAULT_PORT) ?: AppConstants.APP_DEFAULT_PORT

            if (endpoint.isEmpty() || url.isEmpty() || port.isEmpty()) return false
            if (!SipUtils.isValidUrl(url)) return false

            val portNumber = port.toIntOrNull() ?: return false
            if (portNumber <= 0 || portNumber > 65535) return false

            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork
            val caps = cm.getNetworkCapabilities(network)
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } else {
            if (!isCoreAvailable()) return false
            val account = getCore().defaultAccount ?: return false
            account.state == RegistrationState.Ok
        }
    }

    // ── Auto-answer ─────────────────────────────────────────────────────

    fun isAutoAnswerEnabled(): Boolean {
        val prefs = context.getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
        return prefs.getBoolean(AppConstants.AUTO_ANSWER_PREFS, false)
    }

    fun updateAutoAnswerSetting(enabled: Boolean) {
        val prefs = context.getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
        prefs.edit { putBoolean(AppConstants.AUTO_ANSWER_PREFS, enabled) }
    }

    // ── Account configuration ───────────────────────────────────────────

    fun configureSipAccount() {
        val prefs = context.getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
        if (isP2PMode()) {
            configureP2PAccount(prefs)
        } else {
            configureSipServerAccount(prefs)
        }
    }

    private fun configureSipServerAccount(prefs: SharedPreferences) {
        val username = prefs.getString(AppConstants.SIP_USERNAME, "") ?: ""
        val password = prefs.getString(AppConstants.SIP_PASSWORD, "") ?: ""
        val serverIp = prefs.getString(AppConstants.SIP_SERVER, "") ?: ""

        if (username.isEmpty() || password.isEmpty() || serverIp.isEmpty()) return

        val core = getCore()
        core.accountList.forEach { core.removeAccount(it) }
        core.clearAllAuthInfo()

        try {
            val factory = Factory.instance()
            val authInfo = factory.createAuthInfo(username, null, password, null, null, serverIp, null)
            core.addAuthInfo(authInfo)

            val accountParams = core.createAccountParams()
            val identity = factory.createAddress(SipUtils.buildSipUri(username, serverIp))
            identity?.displayName = username
            accountParams.identityAddress = identity

            val serverAddress = factory.createAddress("sip:$serverIp")
            serverAddress?.transport = TransportType.Udp
            accountParams.serverAddress = serverAddress
            accountParams.isRegisterEnabled = true
            accountParams.expires = AppConstants.SIP_REGISTRATION_EXPIRES

            val account = core.createAccount(accountParams)
            core.addAccount(account)
            core.defaultAccount = account
            core.isKeepAliveEnabled = true
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun configureP2PAccount(prefs: SharedPreferences) {
        val endpoint = prefs.getString(AppConstants.P2P_ENDPOINT, "") ?: ""
        val url = prefs.getString(AppConstants.P2P_URL, "") ?: ""
        val port = prefs.getString(AppConstants.P2P_PORT, AppConstants.APP_DEFAULT_PORT) ?: AppConstants.APP_DEFAULT_PORT

        if (endpoint.isEmpty() || url.isEmpty()) return

        val core = getCore()
        core.accountList.forEach { core.removeAccount(it) }
        core.clearAllAuthInfo()

        try {
            val factory = Factory.instance()
            val domain = extractDomainFromUrl(url)
            if (domain.isEmpty()) return

            val accountParams = core.createAccountParams()
            val identity = factory.createAddress(SipUtils.buildSipUri(endpoint, domain))
            identity?.displayName = endpoint
            accountParams.identityAddress = identity

            val proxyAddress = factory.createAddress("sip:$domain:$port")
            proxyAddress?.transport = TransportType.Udp
            accountParams.serverAddress = proxyAddress
            accountParams.isRegisterEnabled = false

            val account = core.createAccount(accountParams)
            core.addAccount(account)
            core.defaultAccount = account
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun extractDomainFromUrl(url: String): String {
        return try {
            val urlPattern = "^(https?|sip)://([\\w\\-]+(\\.[\\w\\-]+)*)(:\\d+)?(/.*)?$".toRegex()
            val matchResult = urlPattern.find(url)
            matchResult?.groups?.get(2)?.value ?: ""
        } catch (e: Exception) {
            ""
        }
    }

    // ── Registration refresh cycle ──────────────────────────────────────

    fun startRegistrationRefreshCycle() {
        if (isRegistrationRefreshScheduled) return
        if (isP2PMode()) return

        isRegistrationRefreshScheduled = true
        registrationHandler.postDelayed(
            registrationRefreshRunnable,
            AppConstants.REGISTRATION_REFRESH_INTERVAL_MS
        )
        Log.d(TAG, "Registration refresh cycle started (interval=${AppConstants.REGISTRATION_REFRESH_INTERVAL_MS}ms)")
    }

    fun stopRegistrationRefreshCycle() {
        registrationHandler.removeCallbacksAndMessages(null)
        isRegistrationRefreshScheduled = false
        Log.d(TAG, "All registration callbacks cancelled")
    }

    fun resetRetryCount() {
        registrationRetryCount = 0
    }

    fun scheduleRegistrationRetry() {
        if (isP2PMode()) return
        if (!isCoreAvailable()) return
        if (registrationRetryCount >= AppConstants.REGISTRATION_MAX_RETRIES) {
            Log.w(TAG, "Max registration retries reached ($registrationRetryCount)")
            return
        }

        registrationRetryCount++
        val delay = AppConstants.REGISTRATION_RETRY_DELAY_MS * registrationRetryCount
        Log.d(TAG, "Scheduling registration retry #$registrationRetryCount in ${delay}ms")

        registrationHandler.postDelayed({ refreshRegistration() }, delay)
    }

    // ── Registration operations ─────────────────────────────────────────

    fun refreshRegistration(): Boolean {
        if (isP2PMode()) return true
        if (!isCoreAvailable()) {
            Log.w(TAG, "refreshRegistration: skipped (core unavailable)")
            return false
        }

        return try {
            val core = getCore()
            val account = core.defaultAccount
            if (account == null) {
                Log.w(TAG, "refreshRegistration: no default account configured")
                return false
            }

            val hasNetwork = isNetworkAvailable()
            core.isNetworkReachable = hasNetwork
            if (!hasNetwork) {
                Log.w(TAG, "refreshRegistration: no network available")
                return false
            }

            val preState = account.state
            Log.d(TAG, "refreshRegistration: pre-state=$preState")

            if (preState == RegistrationState.Failed || preState == RegistrationState.Cleared) {
                Log.d(TAG, "refreshRegistration: state is $preState, performing full re-register")
                account.params?.clone()?.let { newParams ->
                    newParams.isRegisterEnabled = false
                    account.params = newParams
                }
                mainHandler.postDelayed({
                    if (!isCoreAvailable()) return@postDelayed
                    account.params?.clone()?.let { newParams ->
                        newParams.isRegisterEnabled = true
                        account.params = newParams
                    }
                    core.refreshRegisters()
                }, 500)
            } else {
                core.refreshRegisters()
            }

            Log.d(TAG, "refreshRegistration: refresh initiated")
            true
        } catch (e: Exception) {
            Log.e(TAG, "refreshRegistration error", e)
            false
        }
    }

    fun forceReRegister(onComplete: (Boolean) -> Unit) {
        if (isP2PMode()) { onComplete(true); return }
        if (!isCoreAvailable()) {
            Log.w(TAG, "forceReRegister: skipped (core unavailable)")
            onComplete(false); return
        }

        val core = getCore()
        val account = core.defaultAccount
        if (account == null) {
            Log.w(TAG, "forceReRegister: no default account")
            onComplete(false); return
        }

        // Step 1: unREGISTER (expires=0)
        account.params.clone().let { params ->
            params.expires = 0
            params.isRegisterEnabled = true
            account.params = params
        }
        core.refreshRegisters()
        Log.d(TAG, "forceReRegister: unregister sent (expires=0)")

        // Step 2: re-register after delay
        mainHandler.postDelayed({
            if (!isCoreAvailable()) { onComplete(false); return@postDelayed }
            try {
                account.params?.clone()?.let { params ->
                    params.expires = AppConstants.SIP_REGISTRATION_EXPIRES
                    params.isRegisterEnabled = true
                    account.params = params
                }
                core.refreshRegisters()
                Log.d(TAG, "forceReRegister: re-register sent (expires=${AppConstants.SIP_REGISTRATION_EXPIRES})")
                onComplete(true)
            } catch (e: Exception) {
                Log.e(TAG, "forceReRegister: error during re-register", e)
                onComplete(false)
            }
        }, 1500)
    }

    fun reconfigureSip(onComplete: (() -> Unit)? = null) {
        if (!isCoreAvailable()) { onComplete?.invoke(); return }

        val core = getCore()
        val account = core.defaultAccount
        if (account == null || isP2PMode()) {
            applyNewSipConfiguration()
            onComplete?.invoke()
            return
        }

        try {
            account.params?.clone()?.let { params ->
                params.expires = 0
                params.isRegisterEnabled = true
                account.params = params
            }
            core.refreshRegisters()
            Log.d(TAG, "reconfigureSip: unregister sent (expires=0)")

            val deadline = System.currentTimeMillis() + 3000
            mainHandler.post(object : Runnable {
                override fun run() {
                    if (!isCoreAvailable()) { onComplete?.invoke(); return }
                    val cleared = account.state == RegistrationState.Cleared
                    val timedOut = System.currentTimeMillis() >= deadline
                    if (cleared || timedOut) {
                        if (cleared) Log.d(TAG, "reconfigureSip: unregister confirmed (Cleared)")
                        else Log.w(TAG, "reconfigureSip: unregister timed out, proceeding anyway")
                        applyNewSipConfiguration()
                        onComplete?.invoke()
                    } else {
                        mainHandler.postDelayed(this, 200)
                    }
                }
            })
        } catch (e: Exception) {
            Log.e(TAG, "reconfigureSip: error during unregister", e)
            applyNewSipConfiguration()
            onComplete?.invoke()
        }
    }

    private fun applyNewSipConfiguration() {
        try {
            val core = getCore()
            core.accountList.forEach { core.removeAccount(it) }
            core.clearAllAuthInfo()

            val transport = core.transports
            transport.udpPort = getSipPort()
            transport.tcpPort = -1
            transport.tlsPort = -1
            core.transports = transport

            configureSipAccount()
            Log.d(TAG, "applyNewSipConfiguration: done")
        } catch (e: Exception) {
            Log.e(TAG, "applyNewSipConfiguration: error", e)
        }
    }

    fun clearSipRegistration(onComplete: (Boolean) -> Unit) {
        if (!isCoreAvailable()) { onComplete(false); return }

        val core = getCore()
        val account = core.defaultAccount
        if (account == null || isP2PMode()) {
            core.accountList.forEach { core.removeAccount(it) }
            core.clearAllAuthInfo()
            onComplete(true)
            return
        }

        try {
            account.params?.clone()?.let { params ->
                params.expires = 0
                params.isRegisterEnabled = true
                account.params = params
            }
            core.refreshRegisters()
            Log.d(TAG, "clearSipRegistration: unregister sent (expires=0)")

            val deadline = System.currentTimeMillis() + 3000
            mainHandler.post(object : Runnable {
                override fun run() {
                    if (!isCoreAvailable()) { onComplete(false); return }
                    val cleared = account.state == RegistrationState.Cleared
                    val timedOut = System.currentTimeMillis() >= deadline
                    if (cleared || timedOut) {
                        Log.d(TAG, "clearSipRegistration: ${if (cleared) "cleared" else "timed out"}")
                        core.accountList.forEach { core.removeAccount(it) }
                        core.clearAllAuthInfo()
                        onComplete(true)
                    } else {
                        mainHandler.postDelayed(this, 200)
                    }
                }
            })
        } catch (e: Exception) {
            Log.e(TAG, "clearSipRegistration: error", e)
            core.accountList.forEach { core.removeAccount(it) }
            core.clearAllAuthInfo()
            onComplete(false)
        }
    }

    // ── Unregister + stop flow ──────────────────────────────────────────

    /**
     * Sends unREGISTER (expires=0) and polls for Cleared state, then calls [onDone].
     * For P2P mode, calls [onDone] immediately.
     */
    fun unregisterThenDo(onDone: () -> Unit) {
        stopRegistrationRefreshCycle()

        if (isP2PMode()) { onDone(); return }

        try {
            val core = getCore()
            core.defaultAccount?.let { account ->
                account.params?.clone()?.let { params ->
                    params.expires = 0
                    params.isRegisterEnabled = true
                    account.params = params
                }
                core.refreshRegisters()
                Log.d(TAG, "Unregister sent (expires=0)")
            }

            val deadline = System.currentTimeMillis() + 2000
            mainHandler.post(object : Runnable {
                override fun run() {
                    val cleared = core.defaultAccount?.state == RegistrationState.Cleared
                    val timedOut = System.currentTimeMillis() >= deadline
                    if (cleared || timedOut) {
                        if (cleared) Log.d(TAG, "Unregister confirmed (state=Cleared)")
                        else Log.w(TAG, "Unregister timed out, stopping anyway")
                        onDone()
                    } else {
                        mainHandler.postDelayed(this, 200)
                    }
                }
            })
        } catch (e: Exception) {
            Log.e(TAG, "Error during unregistration", e)
            onDone()
        }
    }

    // ── Helpers ─────────────────────────────────────────────────────────

    private fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
