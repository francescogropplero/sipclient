package era.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.linphone.core.*

/**
 * Owns the Linphone [Core] lifecycle: creation, start/stop, iterate loop,
 * transport configuration, video policy, and network reachability.
 *
 * Nobody else should call [core].start() or [core].stop() directly.
 */
class LinphoneCoreManager(private val context: Context) {

    companion object {
        private const val TAG = "LinphoneCoreManager"
    }

    lateinit var core: Core
        private set

    private val handler = Handler(Looper.getMainLooper())
    private val loopRunnable = object : Runnable {
        override fun run() {
            if (isCoreStopped || isShuttingDown) return
            core.iterate()
            handler.postDelayed(this, 50)
        }
    }

    @Volatile var isShuttingDown = false
    @Volatile var isCoreStopped = false
        private set

    /**
     * User-controlled speaker override. When non-null, [forceSpeakerOutput]
     * respects this preference instead of always routing to speaker.
     * Set by IncomingCallDialog when the user toggles speaker.
     * Reset to null on call Released.
     */
    var speakerOverride: Boolean? = null

    private var coreListener: CoreListenerStub? = null

    /** True when the core is usable (not stopped and not shutting down). */
    fun isCoreAvailable(): Boolean = !isCoreStopped && !isShuttingDown

    // ── Initialization ──────────────────────────────────────────────────

    /**
     * Creates or restarts the Linphone Core.
     * Heavy native work (createCore, codec scanning) runs on [Dispatchers.Default],
     * then core.start() and iterate loop run on the main thread.
     *
     * @param sipPort UDP port to bind (from SipRegistrationManager)
     * @param onCallStateChanged callback for call state changes
     * @param onRegistrationStateChanged callback for registration state changes
     * @param onReady called on the main thread once the core is started and ready
     */
    suspend fun initialize(
        sipPort: Int,
        onCallStateChanged: (Call, Call.State?) -> Unit,
        onRegistrationStateChanged: (RegistrationState, String) -> Unit,
        onReady: (() -> Unit)? = null
    ) {
        val isRestart = ::core.isInitialized

        if (!isRestart) {
            // Heavy native work: load .so libs, scan codecs, start core — off the main thread
            withContext(Dispatchers.Default) {
                val factory = Factory.instance()
                core = factory.createCore(null, null, context)
                Log.d(TAG, "Core created on background thread")

                configureTransports(sipPort)

                core.isMicEnabled = true
                core.isEchoCancellationEnabled = true
                core.isVideoCaptureEnabled = true
                core.isVideoDisplayEnabled = true

                val videoPolicy = core.videoActivationPolicy
                videoPolicy.automaticallyAccept = true
                videoPolicy.automaticallyInitiate = true
                videoPolicy.automaticallyAcceptDirection = MediaDirection.SendRecv
                core.videoActivationPolicy = videoPolicy

                core.audioDevices.find { it.type == AudioDevice.Type.Speaker }
                    ?.let { core.outputAudioDevice = it }

                coreListener = object : CoreListenerStub() {
                    override fun onCallStateChanged(
                        core: Core, call: Call, state: Call.State?, message: String
                    ) {
                        onCallStateChanged(call, state)
                    }

                    override fun onAccountRegistrationStateChanged(
                        core: Core, account: Account, state: RegistrationState, message: String
                    ) {
                        onRegistrationStateChanged(state, message)
                    }
                }
                coreListener?.let { core.addListener(it) }

                isCoreStopped = false
                core.start()
                Log.d(TAG, "Core started on background thread")
            }
        } else {
            Log.d(TAG, "initialize: reusing existing Core (restart path)")
            core.nativeVideoWindowId = null
            core.nativePreviewWindowId = null
            core.accountList.forEach { core.removeAccount(it) }
            core.clearAllAuthInfo()
            Log.d(TAG, "Cleared stale accounts before restart")

            isCoreStopped = false
            core.start()
        }

        // Iterate loop and onReady must run on main thread
        withContext(Dispatchers.Main) {
            if (isRestart) {
                configureTransports(sipPort)
                Log.d(TAG, "Restart: transports re-applied AFTER start (udp=$sipPort)")

                core.isAutoIterateEnabled = false
                handler.post(loopRunnable)
                Log.d(TAG, "Restart path: forced manual iterate loop")
            } else {
                if (!core.isAutoIterateEnabled) {
                    handler.post(loopRunnable)
                    Log.d(TAG, "Manual iterate loop started")
                } else {
                    Log.d(TAG, "Auto-iterate is enabled, skipping manual loop")
                }
            }

            onReady?.invoke()
        }
    }

    private fun configureTransports(sipPort: Int) {
        val transport = core.transports
        transport.udpPort = sipPort
        transport.tcpPort = -1
        transport.tlsPort = -1
        core.transports = transport
    }

    // ── Audio routing ───────────────────────────────────────────────────

    fun forceSpeakerOutput() {
        val shouldUseSpeaker = speakerOverride ?: true
        val targetType = if (shouldUseSpeaker) AudioDevice.Type.Speaker else AudioDevice.Type.Earpiece
        val device = core.audioDevices.find { it.type == targetType }
        if (device != null) {
            core.outputAudioDevice = device
            Log.d(TAG, "Audio routed to ${device.deviceName} (override=$speakerOverride)")
        } else {
            Log.w(TAG, "No ${targetType.name} device found in core.audioDevices")
        }
    }

    // ── Call control ────────────────────────────────────────────────────

    fun closeCall() {
        if (isCoreStopped) return
        val call = core.currentCall ?: return
        if (call.state == Call.State.IncomingReceived || call.state == Call.State.IncomingEarlyMedia) {
            call.decline(Reason.Declined)
        } else {
            call.terminate()
        }
    }

    // ── Shutdown / restart ──────────────────────────────────────────────

    fun finalizeStop() {
        if (!isShuttingDown) {
            Log.d(TAG, "finalizeStop: shutdown was cancelled, skipping core.stop()")
            return
        }
        try {
            core.stop()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping core", e)
        }
        isCoreStopped = true
        Log.d(TAG, "Core stopped")
    }

    /**
     * Cancels an in-progress shutdown. Restarts the iterate loop and
     * restores network reachability.
     */
    fun cancelShutdown() {
        isShuttingDown = false
        handler.removeCallbacksAndMessages(null)

        if (!isCoreStopped && !core.isAutoIterateEnabled) {
            handler.post(loopRunnable)
            Log.d(TAG, "cancelShutdown: iterate loop restarted")
        }

        val networkNow = isNetworkAvailable()
        core.isNetworkReachable = networkNow
        Log.d(TAG, "cancelShutdown: networkReachable=$networkNow")
        if (!networkNow) {
            scheduleNetworkReachabilityRetry()
        }
    }

    /**
     * Prepares for restart: resets flags so [initialize] can run again.
     */
    fun prepareRestart() {
        isShuttingDown = false
        isCoreStopped = false
    }

    /**
     * Sets network reachability on the core and schedules retries if needed.
     */
    fun applyNetworkReachability() {
        val networkNow = isNetworkAvailable()
        core.isNetworkReachable = networkNow
        Log.d(TAG, "networkReachable=$networkNow")
        if (!networkNow) {
            scheduleNetworkReachabilityRetry()
        }
    }

    fun cancelAllHandlerCallbacks() {
        handler.removeCallbacksAndMessages(null)
    }

    // ── Network helpers ─────────────────────────────────────────────────

    fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun scheduleNetworkReachabilityRetry() {
        val retryDelays = longArrayOf(1000L, 3000L, 6000L)
        for (delayMs in retryDelays) {
            handler.postDelayed({
                if (isShuttingDown || isCoreStopped) return@postDelayed
                if (core.isNetworkReachable) return@postDelayed
                val available = isNetworkAvailable()
                if (available) {
                    core.isNetworkReachable = true
                    Log.d(TAG, "Network reachability restored after ${delayMs}ms delay")
                } else {
                    Log.d(TAG, "Network still unavailable after ${delayMs}ms delay")
                }
            }, delayMs)
        }
    }
}
