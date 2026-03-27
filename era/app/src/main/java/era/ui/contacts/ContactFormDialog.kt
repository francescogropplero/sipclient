package era.ui.contacts

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import era.R
import era.data.model.Contact
import era.managers.ContactManager
import era.managers.TechnicianManager
import era.utils.AnimationUtils
import era.utils.AppConstants
import era.utils.ToastUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Handles the contact add/edit form dialog.
 * Manages view setup, validation, data collection, and saving.
 */
class ContactFormDialog(
    private val context: Context,
    private val inflater: LayoutInflater,
    private val isP2PMode: Boolean,
    private val contactManager: ContactManager,
    private val technicianManager: TechnicianManager,
    private val coroutineScope: CoroutineScope,
    private val onContactSaved: () -> Unit
) {

    private val TAG = "ContactFormDialog"

    /**
     * Shows the form dialog for adding or editing a contact.
     *
     * @param contact Contact? the contact to edit (null for add new)
     */
    fun show(contact: Contact?) {
        Log.d(TAG, "showForm called, contact = $contact")
        val isEdit = contact != null
        val layoutId = if (isP2PMode) R.layout.dialog_add_contact_p2p else R.layout.dialog_add_contact
        val dialogView = inflater.inflate(layoutId, null)

        val views = setupViews(dialogView)
        setupTitle(views.title, isEdit)
        val initialType = contact?.type ?: AppConstants.SIP_MODE
        setupRadioGroup(views.typeRadioGroup, views.radioSip, views.radioVideo, views.videoFieldsContainer, initialType)
        val brands = AppConstants.INTERCOM_BRANDS
        setupBrandSpinner(views.spinnerBrand, brands, views.etApiUrl, views.tvApiUsername, views.etApiUsername,
            views.tvApiPassword, views.etApiPassword, views.tvApiCode, views.etApiCode, views.etIntercomIp, contact)

        if (isEdit) {
            prefillFields(contact!!, views)
        }

        val dialog = MaterialAlertDialogBuilder(context)
            .setView(dialogView)
            .setPositiveButton(R.string.save, null)
            .setNegativeButton(R.string.cancel, null)
            .create()

        dialog.show()
        animateDialogContent(dialogView)

        val positiveButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        positiveButton.setOnClickListener {
            Log.d(TAG, "Save button clicked")
            val collectedData = collectData(views)

            clearFieldErrors(views)
            if (!validateData(collectedData)) {
                setFieldErrors(collectedData, views)
                return@setOnClickListener
            }
            val newContact = createContact(collectedData, contact?.id ?: 0)
            Log.d(TAG, "Attempting to save contact: $newContact")
            coroutineScope.launch {
                try {
                    saveContact(newContact, isEdit)
                    Log.d(TAG, "Contact saved successfully")
                    dialog.dismiss()
                    onContactSaved()
                } catch (e: Exception) {
                    Log.e(TAG, "Error saving contact", e)
                    ToastUtils.showError(context, context.getString(R.string.error_saving_contact))
                }
            }
        }

        // Dialog width customization
        val screenWidthDp = context.resources.displayMetrics.widthPixels /
                context.resources.displayMetrics.density
        val widthPercent = if (screenWidthDp < 600f) 0.95 else 0.80
        val width = (context.resources.displayMetrics.widthPixels * widthPercent).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun animateDialogContent(dialogView: View) {
        val container = dialogView as? ViewGroup ?: return
        val mainLayout = container.getChildAt(0) as? ViewGroup ?: return
        for (i in 0 until mainLayout.childCount) {
            val child = mainLayout.getChildAt(i)
            if (child.visibility != View.VISIBLE) continue
            AnimationUtils.fadeUp(child, delay = (60 + i * 40).toLong(), translateDp = 20f, duration = 400)
        }
    }

    private fun setupViews(dialogView: View): ContactFormViews {
        return ContactFormViews(
            title = dialogView.findViewById(R.id.tv_title),
            tvSectionContactType = dialogView.findViewById(R.id.tv_section_contact_type),
            typeRadioGroup = dialogView.findViewById(R.id.type_radio_group),
            radioSip = dialogView.findViewById(R.id.radio_sip),
            radioVideo = dialogView.findViewById(R.id.radio_video),
            videoFieldsContainer = dialogView.findViewById(R.id.video_fields_container),
            etEndpointOrIp = if (isP2PMode) {
                dialogView.findViewById(R.id.et_ip)
            } else {
                dialogView.findViewById(R.id.et_endpoint)
            },
            etIntercomIp = if (!isP2PMode) {
                dialogView.findViewById(R.id.et_intercom_ip)
            } else {
                null
            },
            etAlias = dialogView.findViewById(R.id.et_alias),
            etPort = if (isP2PMode) {
                dialogView.findViewById(R.id.et_port)
            } else {
                null
            },
            etVideoStream = dialogView.findViewById(R.id.et_video_stream),
            spinnerBrand = dialogView.findViewById(R.id.spinner_brand),
            etApiUrl = dialogView.findViewById(R.id.et_api_url),
            etApiUsername = dialogView.findViewById(R.id.et_api_username),
            etApiPassword = dialogView.findViewById(R.id.et_api_password),
            etSwitchNumber = dialogView.findViewById(R.id.et_switch_number),
            tvEndpointOrIp = dialogView.findViewById(R.id.tv_endpoint),
            tvSectionSipDetails = dialogView.findViewById(R.id.tv_section_sip_details),
            tvApiUsername = dialogView.findViewById(R.id.tv_api_username),
            tvApiPassword = dialogView.findViewById(R.id.tv_api_password),
            tvApiCode = dialogView.findViewById(R.id.tv_api_code),
            etApiCode = dialogView.findViewById(R.id.et_api_code)
        )
    }

    @SuppressLint("SetTextI18n")
    private fun setupTitle(title: TextView, isEdit: Boolean) {
        val baseTitle = context.getString(if (isEdit) R.string.edit_contact else R.string.add_contact)
        val mode = if (isP2PMode) AppConstants.P2P_MODE else AppConstants.SIP_MODE
        title.text = "$baseTitle $mode"
    }

    private fun setupRadioGroup(
        typeRadioGroup: RadioGroup,
        radioSip: RadioButton,
        radioVideo: RadioButton,
        videoFieldsContainer: LinearLayout,
        initialType: String
    ) {
        if (initialType == AppConstants.SIP_MODE) {
            radioSip.isChecked = true
            videoFieldsContainer.visibility = View.GONE
        } else {
            radioVideo.isChecked = true
            videoFieldsContainer.visibility = View.VISIBLE
        }
        typeRadioGroup.setOnCheckedChangeListener { _, checkedId ->
            videoFieldsContainer.visibility = if (checkedId == R.id.radio_video) View.VISIBLE else View.GONE
        }
    }

    private fun setupBrandSpinner(
        spinnerBrand: Spinner,
        brands: Array<String>,
        etApiUrl: EditText,
        tvApiUsername: TextView?,
        etApiUsername: EditText,
        tvApiPassword: TextView?,
        etApiPassword: EditText,
        tvApiCode: TextView,
        etApiCode: EditText,
        etIntercomIp: EditText?,
        contact: Contact?
    ) {
        val adapter = ArrayAdapter(context, R.layout.spinner_item_white, brands)
        adapter.setDropDownViewResource(R.layout.spinner_item_white)
        spinnerBrand.adapter = adapter
        spinnerBrand.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val selectedBrand = brands[position]
                val apiUrl = when (selectedBrand) {
                    AppConstants.AKUVOX_BRAND -> AppConstants.AKUVOX_API_URL
                    AppConstants.TWO_N_BRAND -> AppConstants.TWO_N_API_URL
                    AppConstants.IPDOOR_BRAND -> AppConstants.IPDOOR_API_URL
                    AppConstants.HIKVISION_BRAND -> AppConstants.HIKVISION_API_URL
                    AppConstants.DOORBIRD_BRAND -> AppConstants.DOORBIRD_API_URL
                    else -> ""
                }
                etApiUrl.setText(apiUrl)
                if (apiUrl == AppConstants.IPDOOR_API_URL) {
                    tvApiUsername?.visibility = View.GONE
                    etApiUsername.visibility = View.GONE
                    tvApiPassword?.visibility = View.GONE
                    etApiPassword.visibility = View.GONE
                    etApiUsername.setText("")
                    etApiPassword.setText("")
                    tvApiCode.visibility = View.VISIBLE
                    etApiCode.visibility = View.VISIBLE
                    etApiCode.setText(contact?.apiCode)
                    etIntercomIp?.setText(contact?.ip)
                } else {
                    tvApiUsername?.visibility = View.VISIBLE
                    etApiUsername.visibility = View.VISIBLE
                    tvApiPassword?.visibility = View.VISIBLE
                    etApiPassword.visibility = View.VISIBLE
                    tvApiCode.visibility = View.GONE
                    etApiCode.visibility = View.GONE
                    etApiCode.setText("")
                }
            }
            override fun onNothingSelected(p0: AdapterView<*>?) {}
        }
    }

    private fun prefillFields(contact: Contact, views: ContactFormViews) {
        if (!technicianManager.isActive()) {
            views.tvSectionContactType?.visibility = View.GONE
            views.typeRadioGroup.visibility = View.GONE
            views.tvSectionSipDetails?.visibility = View.GONE
            views.tvEndpointOrIp?.visibility = View.GONE
            views.etEndpointOrIp.visibility = View.GONE

            if (contact.type == AppConstants.VIDEO_MODE) {
                views.videoFieldsContainer.visibility = View.GONE
            }
        }

        views.etEndpointOrIp.setText(if (isP2PMode) contact.ip else contact.endpoint)
        views.etAlias.setText(contact.alias)
        views.etPort?.setText(contact.port ?: AppConstants.APP_DEFAULT_PORT)
        if (contact.type == AppConstants.VIDEO_MODE) {
            views.etVideoStream.setText(contact.videoStream)
            val brandIndex = AppConstants.INTERCOM_BRANDS.indexOf(contact.brand)
            if (brandIndex >= 0) views.spinnerBrand.setSelection(brandIndex)
            views.etApiUrl.setText(contact.apiUrl)
            views.etApiUsername.setText(contact.apiUsername)
            views.etApiPassword.setText(contact.apiPassword)
            views.etSwitchNumber.setText(contact.switchNumber.toString())
            views.etIntercomIp?.setText(contact.ip)
        }
    }

    private fun collectData(views: ContactFormViews): ContactFormData {
        val type = if (views.radioSip.isChecked) AppConstants.SIP_MODE else AppConstants.VIDEO_MODE
        val alias = views.etAlias.text.toString().trim()
        val videoStream = if (type == AppConstants.VIDEO_MODE) views.etVideoStream.text.toString().trim() else null
        val brand = if (type == AppConstants.VIDEO_MODE) views.spinnerBrand.selectedItem.toString() else null
        val apiUrl = if (type == AppConstants.VIDEO_MODE) views.etApiUrl.text.toString().trim() else null
        val apiUsername = if (type == AppConstants.VIDEO_MODE) views.etApiUsername.text.toString().trim() else null
        val apiPassword = if (type == AppConstants.VIDEO_MODE) views.etApiPassword.text.toString().trim() else null
        val apiCode = if (type == AppConstants.VIDEO_MODE) views.etApiCode.text.toString().trim() else null
        val switchNumberStr = if (type == AppConstants.VIDEO_MODE) views.etSwitchNumber.text.toString().trim() else "1"
        val switchNumber = switchNumberStr.toIntOrNull() ?: 1
        val endpointOrIp = views.etEndpointOrIp.text.toString().trim()
        val intercomIp = views.etIntercomIp?.text.toString().trim()
        val port = views.etPort?.text.toString().trim()
        return ContactFormData(type, alias, videoStream, brand, apiUrl, apiUsername, apiPassword, apiCode, switchNumber,
            endpointOrIp, intercomIp, port)
    }

    private val ipRegex = Regex("^(?:(?:25[0-5]|2[0-4]\\d|1\\d{2}|[1-9]?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1\\d{2}|[1-9]?\\d)$")

    private fun validateData(data: ContactFormData): Boolean {
        if (data.endpointOrIp.isEmpty()) {
            ToastUtils.showError(context, context.getString(if (isP2PMode) R.string.invalid_ip else R.string.endpoint_required))
            return false
        }
        if (isP2PMode && !ipRegex.matches(data.endpointOrIp)) {
            ToastUtils.showError(context, context.getString(R.string.invalid_ip))
            return false
        }
        if (isP2PMode && (data.port.isNullOrEmpty() || data.port.toIntOrNull() == null)) {
            ToastUtils.showError(context, context.getString(R.string.invalid_port))
            return false
        }
        if (data.type == AppConstants.SIP_MODE) {
            if (isP2PMode && data.alias.isEmpty()) {
                ToastUtils.showError(context, context.getString(R.string.alias_required_p2p))
                return false
            }
        } else { // VIDEO_MODE
            if (data.apiUrl.isNullOrEmpty()) {
                ToastUtils.showError(context, context.getString(R.string.api_url_required))
                return false
            }
            val isIpDoor = data.brand == AppConstants.IPDOOR_BRAND
            if (!isP2PMode && data.intercomIp.isNullOrEmpty()) {
                ToastUtils.showError(context, context.getString(R.string.invalid_ip))
                return false
            }
            if (isIpDoor) {
                if (data.apiCode.isNullOrEmpty()) {
                    ToastUtils.showError(context, context.getString(R.string.api_code_required))
                    return false
                }
            } else {
                if (data.apiUsername.isNullOrEmpty() || data.apiPassword.isNullOrEmpty()) {
                    ToastUtils.showError(context, context.getString(R.string.credentials_required))
                    return false
                }
            }
        }
        return true
    }

    private fun createContact(data: ContactFormData, id: Long): Contact {
        val builtUrl = if (data.type == AppConstants.VIDEO_MODE) {
            val ipForUrl = if (isP2PMode) data.endpointOrIp else data.intercomIp
            buildIntercomUrl(data.apiUrl, data.apiUsername, data.apiPassword, ipForUrl, data.apiCode, data.switchNumber.toString())
        } else null

        return if (isP2PMode) {
            Contact(
                id = id,
                ip = data.endpointOrIp,
                alias = data.alias,
                port = data.port,
                type = data.type,
                videoStream = data.videoStream,
                brand = data.brand,
                apiUrl = builtUrl ?: data.apiUrl,
                apiUsername = data.apiUsername,
                apiPassword = data.apiPassword,
                apiCode = data.apiCode,
                switchNumber = data.switchNumber,
                mode = AppConstants.P2P_MODE
            )
        } else {
            Contact(
                id = id,
                ip = data.intercomIp,
                endpoint = data.endpointOrIp,
                alias = data.alias,
                type = data.type,
                videoStream = data.videoStream,
                brand = data.brand,
                apiUrl = builtUrl ?: data.apiUrl,
                apiUsername = data.apiUsername,
                apiPassword = data.apiPassword,
                apiCode = data.apiCode,
                switchNumber = data.switchNumber,
                mode = AppConstants.SIP_MODE
            )
        }
    }

    private suspend fun saveContact(contact: Contact, isEdit: Boolean) {
        if (isEdit) {
            contactManager.update(contact)
            Log.d(TAG, "Contact updated in DB: ${contact.id}")
        } else {
            val id = contactManager.insert(contact)
            Log.d(TAG, "Contact inserted into DB, new id=$id")
        }
        (context.applicationContext as era.EraApp).refreshContactsCache()
    }

    private fun clearFieldErrors(views: ContactFormViews) {
        views.etEndpointOrIp.error = null
        views.etAlias.error = null
        views.etPort?.error = null
        views.etVideoStream.error = null
        views.etApiUrl.error = null
        views.etIntercomIp?.error = null
        views.etApiUsername.error = null
        views.etApiPassword.error = null
        views.etApiCode.error = null
        views.etSwitchNumber.error = null
    }

    private fun setFieldErrors(data: ContactFormData, views: ContactFormViews) {
        if (data.endpointOrIp.isEmpty()) {
            views.etEndpointOrIp.error = context.getString(if (isP2PMode) R.string.invalid_ip else R.string.endpoint_required)
        }
        if (isP2PMode && !ipRegex.matches(data.endpointOrIp)) {
            views.etEndpointOrIp.error = context.getString(R.string.invalid_ip)
        }
        if (isP2PMode && (data.port.isNullOrEmpty() || data.port.toIntOrNull() == null)) {
            views.etPort?.error = context.getString(R.string.invalid_port)
        }
        if (data.type == AppConstants.SIP_MODE) {
            if (isP2PMode && data.alias.isEmpty()) {
                views.etAlias.error = context.getString(R.string.alias_required_p2p)
            }
        } else {
            if (data.apiUrl.isNullOrEmpty()) {
                views.etApiUrl.error = context.getString(R.string.api_url_required)
            }
            val isIpDoor = data.brand == AppConstants.IPDOOR_BRAND
            if (!isP2PMode && data.intercomIp.isNullOrEmpty()) {
                views.etIntercomIp?.error = context.getString(R.string.invalid_ip)
            }
            if (isIpDoor) {
                if (data.apiCode.isNullOrEmpty()) {
                    views.etApiCode.error = context.getString(R.string.api_code_required)
                }
            } else {
                if (data.apiUsername.isNullOrEmpty()) {
                    views.etApiUsername.error = context.getString(R.string.required_field)
                }
                if (data.apiPassword.isNullOrEmpty()) {
                    views.etApiPassword.error = context.getString(R.string.required_field)
                }
            }
        }
    }

    /**
     * Populates template variables {{username}}, {{password}}, {{ip}}, {{apiCode}}, {{switchNumber}}
     * with provided values.
     */
    private fun buildIntercomUrl(template: String?, username: String?, password: String?, ip: String?, code: String?, switchNumber: String?): String? {
        if (template == null || ip == null) return null

        // IpDoor
        if ((username.isNullOrEmpty() || password.isNullOrEmpty()) && code != null) {
            return template
                .replace("{{apiCode}}", code)
                .replace("{{ip}}", ip)
        }

        // Akuvox
        if (username == null || password == null) {
            return template
                .replace("{{ip}}", ip)
        }

        return template
            .replace("{{username}}", username)
            .replace("{{password}}", password)
            .replace("{{ip}}", ip)
            .replace("{{switchNumber}}", switchNumber ?: "1")
    }
}
