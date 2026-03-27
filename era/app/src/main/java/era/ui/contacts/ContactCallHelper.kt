package era.ui.contacts

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.fragment.app.FragmentManager
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import era.EraApp
import era.R
import era.data.model.Contact
import era.ui.call.SupervisionDialog
import era.utils.AppConstants
import era.utils.SipUtils.buildSipUri
import era.utils.ToastUtils
import org.linphone.core.Factory
import org.linphone.core.MediaDirection

/**
 * Handles call initiation and supervision for contacts.
 * Extracted from ContactsFragment to keep call logic isolated.
 */
class ContactCallHelper(
    private val context: Context,
    private val app: EraApp,
    private val isP2PMode: Boolean
) {

    private val ipRegex = Regex("^(?:(?:25[0-5]|2[0-4]\\d|1\\d{2}|[1-9]?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1\\d{2}|[1-9]?\\d)$")

    /**
     * Initiates a SIP or P2P call to the specified contact.
     * Validates contact data, constructs SIP URI, and starts the call via Linphone core.
     */
    fun callContact(contact: Contact) {
        val sharedPref = context.getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
        val sipUri: String

        if (isP2PMode) {
            val targetIp = contact.ip
            if (targetIp.isNullOrBlank() || !ipRegex.matches(targetIp)) {
                ToastUtils.showError(context, context.getString(R.string.invalid_ip_format))
                return
            }
            val targetPort = contact.port ?: AppConstants.APP_DEFAULT_PORT
            val targetAlias = contact.alias
            if (targetAlias.isBlank()) {
                ToastUtils.showError(context, context.getString(R.string.alias_required_p2p))
                return
            }
            sipUri = buildSipUri(targetAlias, targetIp, targetPort)
        } else {
            val serverIp = sharedPref.getString(AppConstants.SIP_SERVER, "")
            if (serverIp.isNullOrBlank()) {
                ToastUtils.showError(context, context.getString(R.string.sip_not_configured))
                return
            }
            val targetEndpoint = contact.endpoint
            val targetPort = contact.port ?: AppConstants.APP_DEFAULT_PORT
            if (targetEndpoint.isNullOrBlank()) {
                ToastUtils.showError(context, context.getString(R.string.endpoint_required))
                return
            }
            sipUri = buildSipUri(targetEndpoint, serverIp, targetPort)
        }

        try {
            val factory = Factory.instance()
            val address = factory.createAddress(sipUri)
                ?: return ToastUtils.showError(context, context.getString(R.string.invalid_sip))

            val params = app.core.createCallParams(null)
            params?.isMicEnabled = true
            params?.isVideoEnabled = true
            params?.videoDirection = MediaDirection.SendRecv

            if (params != null) {
                app.core.inviteAddressWithParams(address, params)
            } else {
                app.core.inviteAddress(address)
            }

            val intent = Intent(AppConstants.CALL_STATE_ACTION)
            intent.putExtra(AppConstants.CALL_STATE_KEY, AppConstants.CALL_STATE_OUTGOING)
            LocalBroadcastManager.getInstance(context).sendBroadcast(intent)

        } catch (e: Exception) {
            Log.e("ContactCallHelper", "Error initiating call", e)
            ToastUtils.showError(context, "Error starting a call.")
        }
    }

    /**
     * Opens RTSP supervision dialog for the given contact.
     * Only works for Video-type contacts with a populated videoStream URL.
     */
    fun superviseContact(contact: Contact, fragmentManager: FragmentManager) {
        if (contact.type != AppConstants.VIDEO_MODE || contact.videoStream.isNullOrBlank()) {
            ToastUtils.showError(context, context.getString(R.string.supervision_not_available))
            return
        }

        val dialog = SupervisionDialog.newInstance(contact)
        dialog.show(fragmentManager, SupervisionDialog.TAG)
    }
}
