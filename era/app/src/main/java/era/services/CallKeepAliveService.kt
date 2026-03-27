package era.services

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import era.MainActivity
import era.utils.AppConstants

/**
 * Foreground service that keeps the process alive while the app is in background.
 * Does NOT manage the Linphone Core — EraApp retains full ownership.
 * This service provides the persistent notification required by Android
 * to prevent the system from killing the process, and also launches
 * MainActivity on incoming calls (foreground services have the background
 * activity start exemption on Android 10+).
 */
class CallKeepAliveService : Service() {

    companion object {
        const val ACTION_LAUNCH_INCOMING_CALL = "era.action.LAUNCH_INCOMING_CALL"
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Handle incoming call launch request
        if (intent?.action == ACTION_LAUNCH_INCOMING_CALL) {
            Log.d("CallKeepAliveService", "Launching MainActivity for incoming call")
            val launchIntent = Intent(this, MainActivity::class.java).apply {
                this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                putExtra(AppConstants.EXTRA_INCOMING_CALL, true)
            }
            startActivity(launchIntent)
            return START_STICKY
        }

        val notification = NotificationCompat.Builder(this, AppConstants.NOTIFICATION_CHANNEL_SERVICE)
            .setContentTitle(getString(era.R.string.notification_service_title))
            .setContentText(getString(era.R.string.notification_service_text))
            .setSmallIcon(era.R.drawable.ic_launcher_adaptive)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                AppConstants.NOTIFICATION_ID_FOREGROUND_SERVICE,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                    or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(AppConstants.NOTIFICATION_ID_FOREGROUND_SERVICE, notification)
        }

        Log.d("CallKeepAliveService", "Foreground service started")
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d("CallKeepAliveService", "Foreground service stopped")
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
