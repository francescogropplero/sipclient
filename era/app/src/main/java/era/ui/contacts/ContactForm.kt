package era.ui.contacts

import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView


/**
 * Data class holding dialog views for contact form.
 */
data class ContactFormViews(
    val title: TextView,
    val tvSectionContactType: TextView?,
    val typeRadioGroup: RadioGroup,
    val radioSip: RadioButton,
    val radioVideo: RadioButton,
    val videoFieldsContainer: LinearLayout,
    val etEndpointOrIp: EditText,
    val etIntercomIp: EditText?,
    val etAlias: EditText,
    val etPort: EditText?,
    val etVideoStream: EditText,
    val spinnerBrand: Spinner,
    val etApiUrl: EditText,
    val etApiUsername: EditText,
    val etApiPassword: EditText,
    val etSwitchNumber: EditText,
    val tvEndpointOrIp: TextView?,
    val tvSectionSipDetails: TextView?,
    val tvApiUsername: TextView?,
    val tvApiPassword: TextView?,
    val tvApiCode: TextView,
    val etApiCode: EditText
)

/**
 * Data class holding collected form data.
 */
data class ContactFormData(
    val type: String,
    val alias: String,
    val videoStream: String?,
    val brand: String?,
    val apiUrl: String?,
    val apiUsername: String?,
    val apiPassword: String?,
    val apiCode: String?,
    val switchNumber: Int,
    val endpointOrIp: String,
    val intercomIp: String?,
    val port: String?
)