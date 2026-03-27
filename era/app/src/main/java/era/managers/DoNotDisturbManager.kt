package era.managers

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.edit
import android.app.NotificationManager
import androidx.core.content.ContextCompat.getString
import era.R
import era.utils.ToastUtils

/**
 * Manager class to handle Do Not Disturb functionality.
 * Uses NotificationManager to control Android's native DND mode and syncs with device state.
 */
class DoNotDisturbManager(private val context: Context) {

    private val sharedPreferences = context.getSharedPreferences("do_not_disturb_settings", Context.MODE_PRIVATE)
    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        const val KEY_DO_NOT_DISTURB_ENABLED = "do_not_disturb_enabled"
    }

    /**
     * Checks if Do Not Disturb mode is currently enabled.
     * @return Boolean indicating if Do Not Disturb is active
     */
    fun isDoNotDisturbEnabled(): Boolean {
        return sharedPreferences.getBoolean(KEY_DO_NOT_DISTURB_ENABLED, false)
    }

    /**
     * Enables Do Not Disturb mode.
     * Requests notification policy access if not granted, otherwise sets DND mode to NONE.
     */
    fun enableDoNotDisturb() {
        // Check if notification policy access is granted
        if (!notificationManager.isNotificationPolicyAccessGranted) {
            // Request permission from the user
            val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            ToastUtils.showError(context, getString(context, R.string.dnd_permission_required))
            return
        }

        // Set DND mode to NONE (full silence)
        notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)

        // Update preference
        sharedPreferences.edit {
            putBoolean(KEY_DO_NOT_DISTURB_ENABLED, true)
        }
    }

    /**
     * Disables Do Not Disturb mode.
     * Sets DND mode to ALL (normal mode) if permission is granted.
     */
    fun disableDoNotDisturb() {
        // Check if notification policy access is granted
        if (!notificationManager.isNotificationPolicyAccessGranted) {
            // Request permission from the user
            val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            ToastUtils.showError(context, getString(context, R.string.dnd_permission_required))
            return
        }

        // Set DND mode to ALL (normal mode)
        notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)

        // Update preference
        sharedPreferences.edit {
            putBoolean(KEY_DO_NOT_DISTURB_ENABLED, false)
        }
    }

    /**
     * Synchronizes the app's Do Not Disturb state with the device's DND state.
     * Reads the current interruption filter and updates SharedPreferences accordingly.
     */
    fun syncDoNotDisturbState() {
        // If permission is not granted, maintain current state (no changes)
        if (!notificationManager.isNotificationPolicyAccessGranted) {
            return
        }

        // Read device DND state
        val isDndActive = when (notificationManager.currentInterruptionFilter) {
            NotificationManager.INTERRUPTION_FILTER_NONE,
            NotificationManager.INTERRUPTION_FILTER_PRIORITY,
            NotificationManager.INTERRUPTION_FILTER_ALARMS -> true
            NotificationManager.INTERRUPTION_FILTER_ALL -> false
            else -> false // Default to false for unknown states
        }

        // Update SharedPreferences to match device state
        sharedPreferences.edit {
            putBoolean(KEY_DO_NOT_DISTURB_ENABLED, isDndActive)
        }
    }

    /**
     * Cleans up obsolete volume-related SharedPreferences keys.
     */
    fun cleanUpObsoletePreferences() {
        sharedPreferences.edit {
            remove("original_media_volume")
            remove("original_ring_volume")
            remove("original_notification_volume")
            remove("original_alarm_volume")
        }
    }
}