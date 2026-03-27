package era.core

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import era.data.model.CallLog
import era.managers.CallLogManager
import era.managers.DoNotDisturbManager
import era.services.CallKeepAliveService
import era.utils.AppConstants
import era.utils.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.linphone.core.*

/**
 * Handles Linphone call state changes: broadcasts state via LocalBroadcastManager,
 * manages auto-answer, call logging, background notifications, and audio routing.
 */
class CallStateHandler(
    private val context: Context,
    private val getCore: () -> Core,
    private val isCoreAvailable: () -> Boolean,
    private val isInBackground: () -> Boolean,
    private val getSpeakerOverride: () -> Boolean?,
    private val setSpeakerOverride: (Boolean?) -> Unit,
    private val callLogManager: CallLogManager,
    private val doNotDisturbManager: DoNotDisturbManager,
    private val sipRegistrationManager: SipRegistrationManager,
    private val notificationHelper: NotificationHelper,
    private val appScope: CoroutineScope
) {
    companion object {
        private const val TAG = "CallStateHandler"
    }

    private val handler = Handler(Looper.getMainLooper())
    private var callLog: CallLog? = null

    // ── Call state handling ──────────────────────────────────────────────

    fun onCallStateChanged(call: Call, state: Call.State?) {
        val intent = Intent(AppConstants.CALL_STATE_ACTION)
        when (state) {
            Call.State.OutgoingRinging -> {
                updateCallLog(insert = true, call)
            }
            Call.State.IncomingReceived -> {
                updateCallLog(insert = true, call)
                handleAutoAnswer(call)

                intent.putExtra(AppConstants.CALL_STATE_KEY, AppConstants.CALL_STATE_INCOMING)
                LocalBroadcastManager.getInstance(context).sendBroadcast(intent)

                if (isInBackground()) {
                    handleBackgroundIncomingCall(call)
                }
            }
            Call.State.Connected -> {
                updateCallLog(insert = false, call)
                logAudioInfo(call)

                intent.putExtra("audio_mode", AudioManager.MODE_IN_CALL)
                intent.putExtra(AppConstants.CALL_STATE_KEY, AppConstants.CALL_STATE_CONNECTED)
                LocalBroadcastManager.getInstance(context).sendBroadcast(intent)

                forceSpeakerOutput()
            }
            Call.State.IncomingEarlyMedia -> {
                intent.putExtra(AppConstants.CALL_STATE_KEY, AppConstants.CALL_STATE_EARLY_MEDIA)
                LocalBroadcastManager.getInstance(context).sendBroadcast(intent)
            }
            Call.State.StreamsRunning -> {
                intent.putExtra(AppConstants.CALL_STATE_KEY, AppConstants.CALL_STATE_STREAMS_RUNNING)
                LocalBroadcastManager.getInstance(context).sendBroadcast(intent)
                forceSpeakerOutput()
            }
            Call.State.UpdatedByRemote -> {
                Log.d(TAG, "UpdatedByRemote: remote video=${call.remoteParams?.isVideoEnabled}")
                intent.putExtra(AppConstants.CALL_STATE_KEY, AppConstants.CALL_STATE_UPDATED_BY_REMOTE)
                LocalBroadcastManager.getInstance(context).sendBroadcast(intent)
            }
            Call.State.Released -> {
                updateCallLog(insert = false, call)
                setSpeakerOverride(null)
                notificationHelper.cancelIncomingCallNotification()
                intent.putExtra(AppConstants.CALL_STATE_KEY, AppConstants.CALL_STATE_RELEASED)
                intent.putExtra(AppConstants.CALL_END_REASON_KEY, computeFinalStatus(call))
                intent.putExtra("call_duration_ms", call.duration * 1000L)
                LocalBroadcastManager.getInstance(context).sendBroadcast(intent)
            }
            else -> {}
        }
    }

    // ── Registration state handling ─────────────────────────────────────

    fun onRegistrationStateChanged(state: RegistrationState, message: String) {
        Log.d(TAG, "Registration state changed: $state - $message")

        val intent = Intent(AppConstants.SIP_REGISTRATION_STATE_ACTION)
        intent.putExtra("state", state.toString())
        LocalBroadcastManager.getInstance(context).sendBroadcast(intent)

        when (state) {
            RegistrationState.Ok -> {
                Log.d(TAG, "Registration successful")
                sipRegistrationManager.resetRetryCount()
            }
            RegistrationState.Failed -> {
                Log.w(TAG, "Registration failed: $message")
                sipRegistrationManager.scheduleRegistrationRetry()
            }
            RegistrationState.Cleared -> {
                Log.d(TAG, "Registration cleared")
                if (isCoreAvailable() && getCore().defaultAccount != null) {
                    sipRegistrationManager.scheduleRegistrationRetry()
                }
            }
            else -> {}
        }
    }

    // ── Auto-answer ─────────────────────────────────────────────────────

    private fun handleAutoAnswer(call: Call) {
        if (!doNotDisturbManager.isDoNotDisturbEnabled() && sipRegistrationManager.isAutoAnswerEnabled()) {
            handler.postDelayed({
                if (!isCoreAvailable()) return@postDelayed
                try {
                    val params = getCore().createCallParams(call)
                    params?.isVideoEnabled = true
                    params?.videoDirection = MediaDirection.SendRecv
                    call.acceptWithParams(params)
                    Log.d(TAG, "Auto-answer accepted with video SendRecv")
                } catch (e: Exception) {
                    Log.e(TAG, "Auto-answer failed", e)
                }
            }, 1000)
        }
    }

    // ── Background incoming call ────────────────────────────────────────

    private fun handleBackgroundIncomingCall(call: Call) {
        val caller = call.remoteAddress.asStringUriOnly()
        notificationHelper.showIncomingCallNotification(caller)

        // Directly launch MainActivity so the full-screen call dialog appears
        // even when the device is unlocked (e.g. on the home screen).
        // The notification alone only shows a heads-up banner when unlocked.
        val launchIntent = Intent(context, era.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(AppConstants.EXTRA_INCOMING_CALL, true)
        }
        context.startActivity(launchIntent)

        val serviceIntent = Intent(context, CallKeepAliveService::class.java).apply {
            action = CallKeepAliveService.ACTION_LAUNCH_INCOMING_CALL
        }
        context.startService(serviceIntent)
    }

    // ── Call log ────────────────────────────────────────────────────────

    @SuppressLint("NotifyDataSetChanged")
    fun updateCallLog(insert: Boolean, call: Call) {
        if (insert) {
            callLog = CallLog.populateFields(call)
            val startKey = callLog!!.startTime

            appScope.launch {
                val id = callLogManager.insert(callLog!!)
                callLog = callLog!!.copy(id = id)

                CallLog.pendingUpdates.remove(startKey)?.let { pending ->
                    val pendingWithId = pending.copy(id = id)
                    callLogManager.update(pendingWithId)
                }
            }
        } else {
            val finalStatus = computeFinalStatus(call)
            callLog = callLog?.copy(
                duration = ((System.currentTimeMillis() - (callLog?.startTime ?: 0)) / 1000).toInt(),
                status = if (call.state == Call.State.Released) finalStatus else CallLog.mapCallStateToStatus(call.state)
            )

            callLog?.let { log ->
                val startKey = log.startTime
                appScope.launch {
                    if (log.id != null && log.id > 0) {
                        callLogManager.update(log)
                    } else {
                        CallLog.pendingUpdates[startKey] = log
                    }
                }
            }
        }
    }

    private fun computeFinalStatus(call: Call): String {
        // Use call.duration (Linphone reports seconds of actual connected audio) — not callLog status
        // which can be set to "connected" during early negotiation phases
        val wasConnected = call.duration > 0
        Log.d(TAG, "computeFinalStatus: reason=${call.reason}, dir=${callLog?.direction}, wasConnected=$wasConnected, duration=${call.duration}, errorInfo=${call.errorInfo?.reason}")
        return when {
            wasConnected -> AppConstants.CALL_STATE_ENDED
            callLog?.direction == AppConstants.CALL_STATE_INCOMING -> {
                // I am the receiver: if I declined, it's a normal end for me; otherwise I missed it
                if (call.reason == Reason.Declined) AppConstants.CALL_STATE_ENDED
                else AppConstants.CALL_STATE_MISSED
            }
            callLog?.direction == AppConstants.CALL_STATE_OUTGOING -> {
                // I am the caller: check why it ended
                if (call.reason == Reason.Declined || call.reason == Reason.Busy)
                    AppConstants.CALL_STATE_DECLINED
                else AppConstants.CALL_STATE_CANCELLED
            }
            else -> AppConstants.CALL_STATE_ENDED
        }
    }

    // ── Audio routing ───────────────────────────────────────────────────

    private fun forceSpeakerOutput() {
        val shouldUseSpeaker = getSpeakerOverride() ?: true
        val targetType = if (shouldUseSpeaker) AudioDevice.Type.Speaker else AudioDevice.Type.Earpiece
        val device = getCore().audioDevices.find { it.type == targetType }
        if (device != null) {
            getCore().outputAudioDevice = device
            Log.d(TAG, "Audio routed to ${device.deviceName} (override=${getSpeakerOverride()})")
        } else {
            Log.w(TAG, "No ${targetType.name} device found in core.audioDevices")
        }
    }

    private fun logAudioInfo(call: Call) {
        val core = getCore()
        Log.d("$TAG Audio", "Call connected.")
        Log.d("$TAG Audio", "Output device: ${core.outputAudioDevice?.deviceName}")
        Log.d("$TAG Audio", "Input device: ${core.inputAudioDevice?.deviceName}")
        Log.d("$TAG Audio", "Mic enabled: ${core.isMicEnabled}")
        val audioStats = call.audioStats
        Log.d("$TAG Audio", "RTP stats - sent: ${audioStats?.rtpSent}, recv: ${audioStats?.rtpRecv}")
        Log.d("$TAG Audio", "Audio codec used: ${call.currentParams?.usedAudioPayloadType?.mimeType}")
    }
}
