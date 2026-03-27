package era.utils

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.graphics.drawable.IconCompat
import era.MainActivity
import era.R

/**
 * Centralizes all notification logic: channel creation, incoming call
 * notification display, and cancellation.
 */
class NotificationHelper(private val context: Context) {

    fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)

        val serviceChannel = NotificationChannel(
            AppConstants.NOTIFICATION_CHANNEL_SERVICE,
            context.getString(R.string.notification_channel_service),
            NotificationManager.IMPORTANCE_LOW
        ).apply { description = context.getString(R.string.notification_channel_service_desc) }

        val callChannel = NotificationChannel(
            AppConstants.NOTIFICATION_CHANNEL_INCOMING_CALL,
            context.getString(R.string.notification_channel_incoming_call),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notification_channel_incoming_call_desc)
            setSound(null, null) // Ringtone handled by IncomingCallDialog
        }

        nm.createNotificationChannels(listOf(serviceChannel, callChannel))
    }

    /**
     * Shows a high-priority incoming call notification with fullScreenIntent.
     * Called when a call arrives while the app is in the background.
     */
    @SuppressLint("MissingPermission")
    fun showIncomingCallNotification(callerAddress: String) {
        val fullScreenIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(AppConstants.EXTRA_INCOMING_CALL, true)
        }
        val fullScreenPi = PendingIntent.getActivity(
            context, 0, fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val answerIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra(AppConstants.EXTRA_INCOMING_CALL, true)
            putExtra(AppConstants.EXTRA_AUTO_ANSWER, true)
        }
        val answerPi = PendingIntent.getActivity(
            context, 1, answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val declineIntent = Intent(AppConstants.ACTION_DECLINE_CALL).setPackage(context.packageName)
        val declinePi = PendingIntent.getBroadcast(
            context, 2, declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val caller = Person.Builder()
            .setName(callerAddress)
            .setIcon(IconCompat.createWithResource(context, R.drawable.ic_launcher_adaptive))
            .setImportant(true)
            .build()

        val notification = NotificationCompat.Builder(context, AppConstants.NOTIFICATION_CHANNEL_INCOMING_CALL)
            .setSmallIcon(R.drawable.ic_launcher_adaptive)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setAutoCancel(false)
            .setFullScreenIntent(fullScreenPi, true)
            .setStyle(NotificationCompat.CallStyle.forIncomingCall(caller, declinePi, answerPi))
            .build()

        NotificationManagerCompat.from(context)
            .notify(AppConstants.NOTIFICATION_ID_INCOMING_CALL, notification)
    }

    fun cancelIncomingCallNotification() {
        NotificationManagerCompat.from(context)
            .cancel(AppConstants.NOTIFICATION_ID_INCOMING_CALL)
    }
}
