package era.ui.call

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer as AndroidMediaPlayer
import android.media.RingtoneManager
import android.util.Log
import android.view.View
import android.widget.TextView
import era.EraApp
import era.R
import era.databinding.IncomingCallDialogBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.linphone.core.AudioDevice
import org.linphone.core.Call
import android.content.res.ColorStateList
import androidx.core.content.ContextCompat

/**
 * Encapsulates all audio-related logic for the call dialog:
 * - Ringtone playback (start/stop)
 * - Microphone mute toggle
 * - Speaker toggle
 * - Call timer (elapsed time display)
 *
 * The dialog must call [release] in onDestroyView to clean up resources.
 */
class CallAudioHelper(
    private val app: EraApp,
    private val contextProvider: () -> Context,
    private val scope: CoroutineScope
) {
    companion object {
        private const val TAG = "CallAudioHelper"
    }

    private var ringtonePlayer: AndroidMediaPlayer? = null
    private var callTimerJob: Job? = null

    var isMicMuted: Boolean = false
        private set
    var isSpeakerEnabled: Boolean = true
        private set

    // ── Ringtone ─────────────────────────────────────────────────────────

    fun startRingtone() {
        stopRingtone()

        try {
            val context = contextProvider()
            val ringtoneUri = RingtoneManager.getValidRingtoneUri(context)
                ?: RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE)

            if (ringtoneUri == null) {
                Log.w(TAG, "No default ringtone URI found")
                return
            }

            ringtonePlayer = AndroidMediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(context, ringtoneUri)
                isLooping = true
                prepare()
                start()
            }
            Log.d(TAG, "Ringtone started")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start ringtone: ${e.message}", e)
            ringtonePlayer?.release()
            ringtonePlayer = null
        }
    }

    fun stopRingtone() {
        ringtonePlayer?.apply {
            try {
                if (isPlaying) stop()
                release()
                Log.d(TAG, "Ringtone stopped")
            } catch (e: Exception) {
                Log.e(TAG, "Error stopping ringtone: ${e.message}", e)
            }
        }
        ringtonePlayer = null
    }

    // ── Call timer ───────────────────────────────────────────────────────

    fun startCallTimer(call: Call, timerView: TextView) {
        timerView.visibility = View.VISIBLE

        callTimerJob = scope.launch(Dispatchers.Main) {
            while (isActive) {
                val duration = call.duration
                val minutes = duration / 60
                val seconds = duration % 60
                timerView.text = String.format("%02d:%02d", minutes, seconds)
                delay(1000)
            }
        }
    }

    fun stopCallTimer() {
        callTimerJob?.cancel()
        callTimerJob = null
    }

    // ── Microphone toggle ────────────────────────────────────────────────

    fun toggleMicrophone(binding: IncomingCallDialogBinding) {
        val call = app.core.currentCall ?: return
        isMicMuted = !isMicMuted
        call.microphoneMuted = isMicMuted
        updateMuteButtonAppearance(binding)
        Log.d(TAG, "Microphone ${if (isMicMuted) "muted" else "unmuted"}")
    }

    fun updateMuteButtonAppearance(binding: IncomingCallDialogBinding) {
        val context = contextProvider()
        if (isMicMuted) {
            binding.fabMute.setImageResource(R.drawable.mic_off_24px)
            binding.fabMute.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(context, R.color.fab_toggle_danger))
            binding.labelMute.text = context.getString(R.string.unmute)
        } else {
            binding.fabMute.setImageResource(R.drawable.mic_24px)
            binding.fabMute.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(context, R.color.fab_toggle_active))
            binding.labelMute.text = context.getString(R.string.mute)
        }
    }

    // ── Speaker toggle ───────────────────────────────────────────────────

    fun toggleSpeaker(binding: IncomingCallDialogBinding) {
        isSpeakerEnabled = !isSpeakerEnabled
        app.speakerOverride = isSpeakerEnabled

        val targetType = if (isSpeakerEnabled) {
            AudioDevice.Type.Speaker
        } else {
            AudioDevice.Type.Earpiece
        }
        val device = app.core.audioDevices.find { it.type == targetType }
        if (device != null) {
            app.core.currentCall?.outputAudioDevice = device
            Log.d(TAG, "Audio routed to ${device.deviceName}")
        } else {
            Log.w(TAG, "No ${targetType.name} device found")
        }

        updateSpeakerButtonAppearance(binding)
    }

    fun updateSpeakerButtonAppearance(binding: IncomingCallDialogBinding) {
        val context = contextProvider()
        if (isSpeakerEnabled) {
            binding.fabSpeaker.setImageResource(R.drawable.volume_up_24px)
            binding.fabSpeaker.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(context, R.color.fab_toggle_active))
            binding.labelSpeaker.text = context.getString(R.string.speaker_on)
        } else {
            binding.fabSpeaker.setImageResource(R.drawable.volume_off_24px)
            binding.fabSpeaker.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(context, R.color.fab_toggle_inactive))
            binding.labelSpeaker.text = context.getString(R.string.speaker_off)
        }
    }

    // ── Cleanup ──────────────────────────────────────────────────────────

    /**
     * Resets mutable audio state to defaults (used when releasing video views / ending call).
     */
    fun resetState() {
        isMicMuted = false
        isSpeakerEnabled = true
    }

    /**
     * Releases all audio resources. Must be called in onDestroyView.
     */
    fun release() {
        stopRingtone()
        stopCallTimer()
    }
}
