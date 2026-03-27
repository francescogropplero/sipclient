package era.utils

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.MenuItem
import androidx.core.content.ContextCompat
import era.EraApp
import era.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ConnectivityHelper {

    private val debounceHandler = Handler(Looper.getMainLooper())
    private var pendingIconUpdate: Runnable? = null
    private const val DEBOUNCE_MS = 300L

    fun isP2PMode(context: Context): Boolean {
        val prefs = context.getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
        return prefs.getBoolean(AppConstants.CONNECTION_MODE_P2P, false)
    }

    fun validateP2PConfig(context: Context): Boolean {
        val prefs = context.getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
        val endpoint = prefs.getString(AppConstants.P2P_ENDPOINT, "") ?: ""
        val url = prefs.getString(AppConstants.P2P_URL, "") ?: ""

        if (!SipUtils.isValidUrl(url)) return false

        val port = prefs.getString(AppConstants.P2P_PORT, AppConstants.APP_DEFAULT_PORT)
            ?: AppConstants.APP_DEFAULT_PORT
        val uri = SipUtils.buildSipUri(endpoint, url, port)
        val pattern = Regex("^sip:[^@]+@[^:]+:\\d+$")
        return pattern.matches(uri) && endpoint.isNotEmpty() && url.isNotEmpty()
    }

    fun updateConnectivityIcon(context: Context, app: EraApp, item: MenuItem?) {
        pendingIconUpdate?.let { debounceHandler.removeCallbacks(it) }
        pendingIconUpdate = Runnable {
            val isConnected = if (isP2PMode(context)) validateP2PConfig(context) else app.isSipConnected()
            val connIcon = ContextCompat.getDrawable(context, R.drawable.ic_connection)?.apply {
                setTint(ContextCompat.getColor(context, if (isConnected) R.color.green else R.color.red))
            }
            item?.icon = connIcon
            Log.d("ConnectivityHelper", "Connectivity icon updated: connected=$isConnected")
        }
        debounceHandler.postDelayed(pendingIconUpdate!!, DEBOUNCE_MS)
    }

    suspend fun performConnectivityRefresh(
        context: Context,
        app: EraApp,
        onMenuInvalidate: () -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        return@withContext if (isP2PMode(context)) {
            validateP2PConfig(context).also {
                withContext(Dispatchers.Main) { onMenuInvalidate() }
            }
        } else {
            val success = app.refreshRegistration()
            withContext(Dispatchers.Main) { onMenuInvalidate() }
            success
        }
    }

    fun performManualConnectivityRefresh(
        context: Context,
        app: EraApp,
        onMenuInvalidate: () -> Unit,
        launchCoroutine: (suspend () -> Unit) -> Unit
    ) {
        if (isP2PMode(context)) {
            launchCoroutine {
                val success = performConnectivityRefresh(context, app, onMenuInvalidate)
                val msgRes = if (success) R.string.re_register_success else R.string.re_register_error
                withContext(Dispatchers.Main) {
                    if (success) ToastUtils.showSuccess(context, context.getString(msgRes))
                    else ToastUtils.showError(context, context.getString(msgRes))
                }
            }
        } else {
            app.forceReRegister { success ->
                val msgRes = if (success) R.string.re_register_success else R.string.re_register_error
                if (success) ToastUtils.showSuccess(context, context.getString(msgRes))
                else ToastUtils.showError(context, context.getString(msgRes))
                onMenuInvalidate()
            }
        }
    }
}
