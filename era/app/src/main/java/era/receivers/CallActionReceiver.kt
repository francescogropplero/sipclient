package era.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import era.EraApp
import era.MainActivity
import era.utils.AppConstants
import org.linphone.core.Call
import org.linphone.core.MediaDirection
import org.linphone.core.Reason

/**
 * Handles answer/decline actions from the incoming call notification.
 */
class CallActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as EraApp
        if (app.isCoreStopped) return

        val call = app.core.currentCall ?: return

        when (intent.action) {
            AppConstants.ACTION_ANSWER_CALL -> {
                Log.d("CallActionReceiver", "Answering call from notification")
                try {
                    val params = app.core.createCallParams(call)
                    params?.isVideoEnabled = true
                    params?.videoDirection = MediaDirection.SendRecv
                    call.acceptWithParams(params)
                } catch (e: Exception) {
                    Log.e("CallActionReceiver", "Failed to answer call", e)
                }
                app.cancelIncomingCallNotification()

                // Bring app to foreground
                val launchIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                    putExtra(AppConstants.EXTRA_INCOMING_CALL, true)
                }
                context.startActivity(launchIntent)
            }

            AppConstants.ACTION_DECLINE_CALL -> {
                Log.d("CallActionReceiver", "Declining call from notification")
                if (call.state == Call.State.IncomingReceived || call.state == Call.State.IncomingEarlyMedia) {
                    call.decline(Reason.Declined)
                } else {
                    call.terminate()
                }
                app.cancelIncomingCallNotification()
            }
        }
    }
}
