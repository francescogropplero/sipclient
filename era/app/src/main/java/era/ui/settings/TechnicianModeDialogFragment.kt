package era.ui.settings

import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.github.angads25.toggle.interfaces.OnToggledListener
import com.github.angads25.toggle.model.ToggleableView
import com.github.angads25.toggle.widget.LabeledSwitch
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import era.MainActivity
import era.R
import era.managers.TechnicianManager
import era.utils.AppConstants
import era.utils.ToastUtils
import kotlinx.coroutines.launch

/**
 * DialogFragment that handles all technician mode interactions:
 * first-time setup, login, active mode toggle, and PIN change.
 *
 * Communicates back to MainActivity via [OnTechnicianModeChangedListener].
 */
class TechnicianModeDialogFragment : DialogFragment() {

    interface OnTechnicianModeChangedListener {
        fun onTechnicianModeChanged()
    }

    companion object {
        private const val ARG_PIN_CHANGE_ONLY = "pin_change_only"

        fun newInstance(pinChangeOnly: Boolean = false): TechnicianModeDialogFragment {
            return TechnicianModeDialogFragment().apply {
                arguments = Bundle().apply { putBoolean(ARG_PIN_CHANGE_ONLY, pinChangeOnly) }
            }
        }
    }

    private lateinit var technicianManager: TechnicianManager
    private val isPinChangeOnly get() = arguments?.getBoolean(ARG_PIN_CHANGE_ONLY, false) ?: false

    override fun onCreateDialog(savedInstanceState: Bundle?): android.app.Dialog {
        val activity = requireActivity() as MainActivity
        technicianManager = activity.technicianManager

        val dialogView = LayoutInflater.from(activity).inflate(R.layout.dialog_technician_mode, null)

        // UI references
        val tvStatus = dialogView.findViewById<TextView>(R.id.tv_technician_status)
        val pinContainer = dialogView.findViewById<LinearLayout>(R.id.pin_container)
        val tvBackdoorLabel = dialogView.findViewById<TextView>(R.id.tv_backdoor_pin_label)
        val etBackdoor = dialogView.findViewById<EditText>(R.id.et_backdoor_pin)
        val tvNormalLabel = dialogView.findViewById<TextView>(R.id.tv_normal_pin_label)
        val tvForgotPin = dialogView.findViewById<TextView>(R.id.tv_forgot_pin)
        val etNormal = dialogView.findViewById<EditText>(R.id.et_normal_pin)
        val btnSubmitPin = dialogView.findViewById<Button>(R.id.btn_submit_pin)
        val switchContainer = dialogView.findViewById<LinearLayout>(R.id.switch_container)
        val techSwitch = dialogView.findViewById<LabeledSwitch>(R.id.technician_switch)
        val changePinContainer = dialogView.findViewById<LinearLayout>(R.id.change_pin_container)
        val etNewPin = dialogView.findViewById<EditText>(R.id.et_new_pin)
        val etConfirmPin = dialogView.findViewById<EditText>(R.id.et_confirm_pin)
        val btnSaveNewPin = dialogView.findViewById<Button>(R.id.btn_save_new_pin)
        val btnCancelChangePin = dialogView.findViewById<Button>(R.id.btn_cancel_change_pin)
        val tvInstructions = dialogView.findViewById<TextView>(R.id.tv_technician_instructions)

        val builder = MaterialAlertDialogBuilder(activity)
            .setView(dialogView)
            .setCancelable(true)

        val alertDialog = builder.create()

        if (isPinChangeOnly) {
            setupPinChangeOnlyUI(
                tvStatus, pinContainer, switchContainer, techSwitch,
                changePinContainer, etNewPin, etConfirmPin, btnSaveNewPin,
                btnCancelChangePin, alertDialog
            )
        } else {
            setupFullDialog(
                tvStatus, pinContainer, tvBackdoorLabel, etBackdoor,
                tvNormalLabel, etNormal, btnSubmitPin, tvForgotPin,
                switchContainer, techSwitch, changePinContainer,
                etNewPin, etConfirmPin, btnSaveNewPin, btnCancelChangePin,
                tvInstructions, alertDialog
            )
        }

        return alertDialog
    }

    private fun setupPinChangeOnlyUI(
        tvStatus: TextView, pinContainer: LinearLayout,
        switchContainer: LinearLayout, techSwitch: LabeledSwitch,
        changePinContainer: LinearLayout, etNewPin: EditText,
        etConfirmPin: EditText, btnSaveNewPin: Button,
        btnCancelChangePin: Button, dialog: android.app.Dialog
    ) {
        if (!technicianManager.isActive()) {
            ToastUtils.showError(requireContext(), getString(R.string.technician_mode_required))
            dismiss()
            return
        }

        tvStatus.text = getString(R.string.change_pin)
        pinContainer.visibility = View.GONE
        switchContainer.visibility = View.GONE
        techSwitch.setOn(true)
        changePinContainer.visibility = View.VISIBLE

        btnSaveNewPin.setOnClickListener {
            handleChangePinClick(etNewPin, etConfirmPin, changePinContainer, switchContainer) {
                dialog.dismiss()
            }
        }
        btnCancelChangePin.setOnClickListener { dialog.dismiss() }
    }

    private fun setupFullDialog(
        tvStatus: TextView, pinContainer: LinearLayout,
        tvBackdoorLabel: TextView, etBackdoor: EditText,
        tvNormalLabel: TextView, etNormal: EditText,
        btnSubmitPin: Button, tvForgotPin: TextView,
        switchContainer: LinearLayout, techSwitch: LabeledSwitch,
        changePinContainer: LinearLayout, etNewPin: EditText,
        etConfirmPin: EditText, btnSaveNewPin: Button,
        btnCancelChangePin: Button, tvInstructions: TextView,
        dialog: android.app.Dialog
    ) {
        lifecycleScope.launch {
            val state = technicianManager.getCurrentState()

            when (state) {
                TechnicianManager.TechnicianModeState.FIRST_TIME -> {
                    setupFirstTimeUI(
                        tvStatus, pinContainer, tvBackdoorLabel, etBackdoor,
                        tvNormalLabel, etNormal, btnSubmitPin, tvForgotPin,
                        switchContainer, changePinContainer, tvInstructions
                    )
                    btnSubmitPin.setOnClickListener {
                        handleFirstTimeSetupClick(
                            etBackdoor, etNormal, pinContainer, tvStatus,
                            switchContainer, techSwitch, tvInstructions
                        ) { dialog.dismiss() }
                    }
                }

                TechnicianManager.TechnicianModeState.LOGIN -> {
                    setupLoginUI(
                        tvStatus, pinContainer, tvBackdoorLabel, etBackdoor,
                        tvNormalLabel, etNormal, btnSubmitPin, tvForgotPin,
                        switchContainer, changePinContainer
                    )

                    var failedAttempts = 0
                    var isUsingBackdoor = false

                    btnSubmitPin.setOnClickListener {
                        handleLoginClick(
                            if (isUsingBackdoor) etBackdoor else etNormal,
                            isUsingBackdoor, failedAttempts, tvForgotPin,
                            onFailedAttemptsUpdate = { failedAttempts = it },
                            pinContainer, tvStatus, switchContainer, techSwitch
                        ) { dialog.dismiss() }
                    }

                    tvForgotPin.setOnClickListener {
                        isUsingBackdoor = true
                        failedAttempts = 0
                        switchToBackdoorRecoveryUI(
                            tvNormalLabel, etNormal, tvBackdoorLabel,
                            etBackdoor, btnSubmitPin, tvForgotPin
                        )
                    }
                }

                TechnicianManager.TechnicianModeState.ACTIVE -> {
                    setupActiveUI(tvStatus, pinContainer, switchContainer, techSwitch, changePinContainer)
                    setupActiveModeSwitchListener(techSwitch, tvStatus)
                }
            }

            btnSaveNewPin.setOnClickListener {
                handleChangePinClick(etNewPin, etConfirmPin, changePinContainer, switchContainer)
            }
            btnCancelChangePin.setOnClickListener {
                hideChangePinUI(changePinContainer, switchContainer, etNewPin, etConfirmPin)
            }
        }
    }

    // ── UI setup methods ──

    private fun setupFirstTimeUI(
        tvStatus: TextView, pinContainer: LinearLayout,
        tvBackdoorLabel: TextView, etBackdoor: EditText,
        tvNormalLabel: TextView, etNormal: EditText,
        btnSubmitPin: Button, tvForgotPin: TextView,
        switchContainer: LinearLayout, changePinContainer: LinearLayout,
        tvInstructions: TextView
    ) {
        tvBackdoorLabel.isVisible = false
        etBackdoor.isVisible = false
        etBackdoor.setText(AppConstants.APP_DEFAULT_BACKDOOR)
        etBackdoor.isFocusable = false
        etBackdoor.isClickable = false

        tvInstructions.visibility = View.VISIBLE
        tvStatus.text = getString(R.string.setup_technician_mode)
        pinContainer.visibility = View.VISIBLE
        tvNormalLabel.visibility = View.VISIBLE
        etNormal.visibility = View.VISIBLE
        btnSubmitPin.text = getString(R.string.setup)
        tvForgotPin.visibility = View.GONE
        switchContainer.visibility = View.GONE
        changePinContainer.visibility = View.GONE
    }

    private fun setupLoginUI(
        tvStatus: TextView, pinContainer: LinearLayout,
        tvBackdoorLabel: TextView, etBackdoor: EditText,
        tvNormalLabel: TextView, etNormal: EditText,
        btnSubmitPin: Button, tvForgotPin: TextView,
        switchContainer: LinearLayout, changePinContainer: LinearLayout
    ) {
        tvStatus.text = getString(R.string.technician_mode_deactivated)
        pinContainer.visibility = View.VISIBLE
        tvBackdoorLabel.visibility = View.GONE
        etBackdoor.visibility = View.GONE
        tvNormalLabel.visibility = View.VISIBLE
        etNormal.visibility = View.VISIBLE
        btnSubmitPin.text = getString(R.string.login)
        tvForgotPin.visibility = View.GONE
        switchContainer.visibility = View.GONE
        changePinContainer.visibility = View.GONE
    }

    private fun setupActiveUI(
        tvStatus: TextView, pinContainer: LinearLayout,
        switchContainer: LinearLayout, techSwitch: LabeledSwitch,
        changePinContainer: LinearLayout
    ) {
        tvStatus.text = getString(R.string.technician_mode_active)
        pinContainer.visibility = View.GONE
        switchContainer.visibility = View.VISIBLE
        techSwitch.setOn(true)
        changePinContainer.visibility = View.GONE
    }

    private fun switchToBackdoorRecoveryUI(
        tvNormalLabel: TextView, etNormal: EditText,
        tvBackdoorLabel: TextView, etBackdoor: EditText,
        btnSubmitPin: Button, tvForgotPin: TextView
    ) {
        tvNormalLabel.visibility = View.GONE
        etNormal.visibility = View.GONE
        tvBackdoorLabel.visibility = View.VISIBLE
        tvBackdoorLabel.text = getString(R.string.enter_backdoor_pin_for_recovery)
        etBackdoor.visibility = View.VISIBLE
        etBackdoor.text?.clear()
        btnSubmitPin.text = getString(R.string.recover_with_backdoor)
        tvForgotPin.visibility = View.GONE
    }

    private fun hideChangePinUI(
        changePinContainer: LinearLayout, switchContainer: LinearLayout,
        etNewPin: EditText, etConfirmPin: EditText
    ) {
        changePinContainer.visibility = View.GONE
        switchContainer.visibility = View.VISIBLE
        etNewPin.text?.clear()
        etConfirmPin.text?.clear()
    }

    // ── Action handlers ──

    private fun notifyModeChanged() {
        (activity as? OnTechnicianModeChangedListener)?.onTechnicianModeChanged()
    }

    private fun handleFirstTimeSetupClick(
        etBackdoor: EditText, etNormal: EditText,
        pinContainer: LinearLayout, tvStatus: TextView,
        switchContainer: LinearLayout, techSwitch: LabeledSwitch,
        tvInstructions: TextView, onSuccess: () -> Unit
    ) {
        val backdoorPin = etBackdoor.text.toString().trim()
        val normalPin = etNormal.text.toString().trim()

        lifecycleScope.launch {
            val result = technicianManager.handleFirstTimeSetup(backdoorPin, normalPin)

            result.onSuccess {
                pinContainer.visibility = View.GONE
                tvStatus.text = getString(R.string.technician_mode_active)
                switchContainer.visibility = View.VISIBLE
                techSwitch.setOn(true)
                setupActiveModeSwitchListener(techSwitch, tvStatus)
                tvInstructions.visibility = View.GONE

                notifyModeChanged()
                ToastUtils.showSuccess(requireContext(), getString(R.string.setup_complete))
                onSuccess()
            }

            result.onFailure { error ->
                val messageRes = when (error.message) {
                    "Invalid backdoor PIN format" -> R.string.invalid_backdoor_pin_length
                    "Invalid normal PIN format" -> R.string.invalid_pin_length
                    "Encryption failed" -> R.string.encryption_error
                    else -> R.string.error_saving_pin
                }
                ToastUtils.showError(requireContext(), getString(messageRes))
            }
        }
    }

    private fun handleLoginClick(
        etPin: EditText, isUsingBackdoor: Boolean,
        failedAttempts: Int, tvForgotPin: TextView,
        onFailedAttemptsUpdate: (Int) -> Unit,
        pinContainer: LinearLayout, tvStatus: TextView,
        switchContainer: LinearLayout, techSwitch: LabeledSwitch,
        onSuccess: () -> Unit
    ) {
        val pin = etPin.text.toString().trim()

        lifecycleScope.launch {
            val result = technicianManager.handleLogin(pin, isUsingBackdoor)

            result.onSuccess {
                pinContainer.visibility = View.GONE
                tvStatus.text = getString(R.string.technician_mode_active)
                switchContainer.visibility = View.VISIBLE
                techSwitch.setOn(true)
                setupActiveModeSwitchListener(techSwitch, tvStatus)

                notifyModeChanged()
                ToastUtils.showSuccess(requireContext(), getString(R.string.login_success))
                onSuccess()
            }

            result.onFailure { error ->
                var updatedAttempts = failedAttempts
                if (!isUsingBackdoor) {
                    updatedAttempts++
                    Log.d("TechnicianDialog", "Login attempt $updatedAttempts failed")
                    if (updatedAttempts >= 2) {
                        tvForgotPin.visibility = View.VISIBLE
                    }
                } else {
                    Log.d("TechnicianDialog", "Backdoor recovery failed")
                }
                onFailedAttemptsUpdate(updatedAttempts)

                val messageRes = when (error.message) {
                    "Invalid PIN format" -> R.string.invalid_pin_length
                    "Encryption failed" -> R.string.encryption_error
                    "Invalid PIN" -> R.string.invalid_pin
                    else -> R.string.error_during_login
                }
                ToastUtils.showError(requireContext(), getString(messageRes))
            }
        }
    }

    private fun setupActiveModeSwitchListener(techSwitch: LabeledSwitch, tvStatus: TextView) {
        techSwitch.setOnToggledListener(object : OnToggledListener {
            override fun onSwitched(toggleableView: ToggleableView, isOn: Boolean) {
                lifecycleScope.launch {
                    try {
                        if (isOn) {
                            technicianManager.activate()
                            tvStatus.text = getString(R.string.technician_mode_active)
                            ToastUtils.showSuccess(requireContext(), getString(R.string.technician_mode_activated))
                        } else {
                            technicianManager.deactivate()
                            tvStatus.text = getString(R.string.technician_mode_deactivated)
                            ToastUtils.showSuccess(requireContext(), getString(R.string.technician_mode_deactivated))
                        }
                        notifyModeChanged()
                    } catch (e: Exception) {
                        Log.e("TechnicianDialog", "Error toggling mode", e)
                        val currentState = technicianManager.isActive()
                        techSwitch.setOn(currentState)
                        ToastUtils.showError(requireContext(), getString(R.string.error_toggling_technician_mode))
                    }
                }
            }
        })
    }

    private fun handleChangePinClick(
        etNewPin: EditText, etConfirmPin: EditText,
        changePinContainer: LinearLayout, switchContainer: LinearLayout,
        onSuccess: (() -> Unit)? = null
    ) {
        val newPin = etNewPin.text.toString().trim()
        val confirmPin = etConfirmPin.text.toString().trim()

        lifecycleScope.launch {
            val result = technicianManager.handlePinChange(newPin, confirmPin)

            result.onSuccess {
                if (onSuccess == null) {
                    changePinContainer.visibility = View.GONE
                    switchContainer.visibility = View.VISIBLE
                    etNewPin.text?.clear()
                    etConfirmPin.text?.clear()
                }
                ToastUtils.showSuccess(requireContext(), getString(R.string.pin_changed))
                onSuccess?.invoke()
            }

            result.onFailure { error ->
                val messageRes = when (error.message) {
                    "Invalid new PIN format" -> R.string.invalid_pin_length
                    "PINs do not match" -> R.string.pins_do_not_match_or_invalid
                    "Encryption failed" -> R.string.encryption_error
                    else -> R.string.error_changing_pin
                }
                ToastUtils.showError(requireContext(), getString(messageRes))
            }
        }
    }
}
