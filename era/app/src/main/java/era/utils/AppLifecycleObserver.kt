package era.utils

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import era.services.CallKeepAliveService

/**
 * Tracks foreground/background transitions and manages the keep-alive
 * service lifecycle accordingly.
 */
class AppLifecycleObserver(
    private val app: Application,
    private val onEnteredForeground: () -> Unit,
    private val onEnteredBackground: () -> Unit
) : Application.ActivityLifecycleCallbacks {

    companion object {
        private const val TAG = "AppLifecycleObserver"
    }

    private var activityCount = 0

    var isInBackground = false
        private set

    override fun onActivityStarted(activity: Activity) {
        val wasInBackground = activityCount == 0
        activityCount++
        if (wasInBackground) {
            isInBackground = false
            Log.d(TAG, "App returned to foreground")

            // Stop keep-alive service — no longer needed in foreground
            app.stopService(Intent(app, CallKeepAliveService::class.java))
            // Cancel any incoming call notification (user is now in the app)
            NotificationManagerCompat.from(app)
                .cancel(AppConstants.NOTIFICATION_ID_INCOMING_CALL)

            onEnteredForeground()
        }
    }

    override fun onActivityStopped(activity: Activity) {
        activityCount--
        if (activityCount == 0 && !activity.isChangingConfigurations) {
            isInBackground = true
            Log.d(TAG, "App entered background, starting keep-alive service")
            val serviceIntent = Intent(app, CallKeepAliveService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                app.startForegroundService(serviceIntent)
            } else {
                app.startService(serviceIntent)
            }
            onEnteredBackground()
        }
    }

    override fun onActivityCreated(a: Activity, b: Bundle?) {}
    override fun onActivityResumed(a: Activity) {}
    override fun onActivityPaused(a: Activity) {}
    override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
    override fun onActivityDestroyed(a: Activity) {}
}
