package era.ui.settings.subpages

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import era.EraApp
import era.MainActivity
import era.R
import era.databinding.FragmentSipBinding
import androidx.core.content.edit
import era.utils.AnimationUtils
import era.utils.AppConstants
import era.utils.SipUtils
import era.utils.ToastUtils

/**
 * Fragment for managing SIP configuration settings.
 * Supports both SIP server mode and peer-to-peer (P2P) mode.
 */
class SipFragment : Fragment() {
    private var _binding: FragmentSipBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSipBinding.inflate(inflater, container, false)

        loadSavedSettings()
        setupConnectionModeSwitch()
        setupSaveButton()
        setupResetButton()
        setupAutoAnswerSwitch()

        return binding.root
    }

    /**
     * Sets up the connection mode toggle group with change listener.
     * Manages visibility of SIP server vs P2P forms based on selected button and updates button colors.
     * Shows a confirmation dialog when switching between SIP and P2P modes.
     */
    private fun setupConnectionModeSwitch() {
        val sharedPref = requireContext().getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
        val isP2PMode = sharedPref.getBoolean(AppConstants.CONNECTION_MODE_P2P, false)

        // Set initial checked button based on saved preference
        binding.connectionModeToggleGroup.check(
            if (isP2PMode) R.id.p2p_button else R.id.sip_server_button
        )
        updateFormVisibility(isP2PMode)
        updateModeDescription(isP2PMode)
        updateButtonColors()

        // Set up listener for toggle group
        binding.connectionModeToggleGroup.addOnButtonCheckedListener { group, checkedId, isChecked ->
            if (isChecked) {
                val newIsP2PMode = checkedId == R.id.p2p_button
                val previousIsP2PMode = sharedPref.getBoolean(AppConstants.CONNECTION_MODE_P2P, false)

                // Show confirmation dialog only if the mode is actually changing
                if (newIsP2PMode != previousIsP2PMode) {
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.attention)
                        .setMessage(R.string.confirm_mode_change)
                        .setPositiveButton(android.R.string.yes) { _, _ ->
                            updateFormVisibility(newIsP2PMode)
                            updateModeDescription(newIsP2PMode)
                            updateButtonColors()
                            sharedPref.edit { putBoolean(AppConstants.CONNECTION_MODE_P2P, newIsP2PMode) }
                            (requireActivity().application as era.EraApp).refreshContactsCache()
                        }
                        .setNegativeButton(android.R.string.no) { _, _ ->
                            // Revert to previous mode
                            group.check(if (previousIsP2PMode) R.id.p2p_button else R.id.sip_server_button)
                        }
                        .setCancelable(false)
                        .show()
                } else {
                    updateFormVisibility(newIsP2PMode)
                    updateModeDescription(newIsP2PMode)
                    updateButtonColors()
                    sharedPref.edit { putBoolean(AppConstants.CONNECTION_MODE_P2P, newIsP2PMode) }
                    (requireActivity().application as era.EraApp).refreshContactsCache()
                }
            }
        }
    }

    /**
     * Updates the button colors based on the checked state.
     * Selected button gets @color/side_menu, unselected gets transparent.
     */
    private fun updateButtonColors() {
        val selectedColor = ContextCompat.getColor(requireContext(), R.color.side_menu)
        val unselectedColor = ContextCompat.getColor(requireContext(), android.R.color.transparent)

        binding.sipServerButton.backgroundTintList = ColorStateList.valueOf(
            if (binding.connectionModeToggleGroup.checkedButtonId == R.id.sip_server_button) selectedColor else unselectedColor
        )

        binding.p2pButton.backgroundTintList = ColorStateList.valueOf(
            if (binding.connectionModeToggleGroup.checkedButtonId == R.id.p2p_button) selectedColor else unselectedColor
        )
    }

    /**
     * Updates the visibility of form containers based on connection mode.
     * Also updates the constraint chain so the Options section follows the visible card.
     * @param isP2PMode Boolean indicating if P2P mode is selected
     */
    private fun updateFormVisibility(isP2PMode: Boolean) {
        if (isP2PMode) {
            binding.sipServerContainer.visibility = View.GONE
            binding.p2pContainer.visibility = View.VISIBLE

            // Options section header should follow the P2P card
            val layoutParams = binding.sectionHeaderOptions.layoutParams
                    as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
            layoutParams.topToBottom = binding.p2pContainer.id
            binding.sectionHeaderOptions.layoutParams = layoutParams
        } else {
            binding.sipServerContainer.visibility = View.VISIBLE
            binding.p2pContainer.visibility = View.GONE

            // Options section header should follow the SIP server card
            val layoutParams = binding.sectionHeaderOptions.layoutParams
                    as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
            layoutParams.topToBottom = binding.sipServerContainer.id
            binding.sectionHeaderOptions.layoutParams = layoutParams
        }
    }

    /**
     * Updates the mode description text based on connection mode.
     * @param isP2PMode Boolean indicating if P2P mode is selected
     */
    private fun updateModeDescription(isP2PMode: Boolean) {
        binding.modeDescriptionText.text = if (isP2PMode) {
            getString(R.string.p2p_mode_description)
        } else {
            getString(R.string.sip_server_mode_description)
        }
    }

    /**
     * Loads saved SIP settings from SharedPreferences and fills the input fields.
     * Loads settings for both SIP server and P2P modes.
     */
    private fun loadSavedSettings() {
        val sharedPref = requireContext().getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)

        with(binding) {
            sipUsername.setText(sharedPref.getString(AppConstants.SIP_USERNAME, ""))
            sipPassword.setText(sharedPref.getString(AppConstants.SIP_PASSWORD, ""))
            sipServer.setText(sharedPref.getString(AppConstants.SIP_SERVER, ""))
            sipPort.setText(sharedPref.getString(AppConstants.SIP_PORT, AppConstants.APP_DEFAULT_PORT))

            p2pEndpoint.setText(sharedPref.getString(AppConstants.P2P_ENDPOINT, ""))
            val savedP2pUrl = sharedPref.getString(AppConstants.P2P_URL, "")
            if (savedP2pUrl.isNullOrEmpty()) {
                p2pUrl.setText(SipUtils.getLocalIpAddress() ?: "")
            } else {
                p2pUrl.setText(savedP2pUrl)
            }
            p2pPort.setText(sharedPref.getString(AppConstants.P2P_PORT, AppConstants.APP_DEFAULT_PORT))

            autoAnswerCheckbox.isChecked = sharedPref.getBoolean(AppConstants.AUTO_ANSWER_PREFS, false)
        }
    }

    /**
     * Sets up the auto answer switch with change listener.
     * Saves the preference when switch state changes.
     */
    private fun setupAutoAnswerSwitch() {
        binding.autoAnswerCheckbox.setOnCheckedChangeListener { _, isChecked ->
            val sharedPref = requireContext().getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
            sharedPref.edit { putBoolean(AppConstants.AUTO_ANSWER_PREFS, isChecked) }

            try {
                val app = requireActivity().application as EraApp
                app.updateAutoAnswerSetting(isChecked)
            } catch (e: Exception) {
                // Handle error silently
            }
        }
    }

    /**
     * Connects the "Save settings" button to the save action.
     */
    private fun setupSaveButton() {
        binding.saveSettingsButton.setOnClickListener {
            saveSipSettings()
        }
    }

    /**
     * Sets up the reset button to unregister from the SIP server and clear all settings.
     * Shows a confirmation dialog before proceeding.
     */
    private fun setupResetButton() {
        binding.resetSipButton.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.attention)
                .setMessage(R.string.sip_reset_warning)
                .setPositiveButton(android.R.string.yes) { _, _ ->
                    performReset()
                }
                .setNegativeButton(android.R.string.no, null)
                .show()
        }
    }

    /**
     * Performs a full reset: unregisters from the SIP server, clears SharedPreferences,
     * and resets the UI fields.
     */
    private fun performReset() {
        try {
            val app = requireActivity().application as EraApp
            app.clearSipRegistration { _ ->
                if (!isAdded) return@clearSipRegistration

                val sharedPref = requireContext().getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
                sharedPref.edit {
                    putString(AppConstants.SIP_USERNAME, "")
                    putString(AppConstants.SIP_PASSWORD, "")
                    putString(AppConstants.SIP_SERVER, "")
                    putString(AppConstants.SIP_PORT, AppConstants.APP_DEFAULT_PORT)
                    putString(AppConstants.P2P_ENDPOINT, "")
                    putString(AppConstants.P2P_URL, "")
                    putString(AppConstants.P2P_PORT, AppConstants.APP_DEFAULT_PORT)
                }

                with(binding) {
                    sipUsername.setText("")
                    sipPassword.setText("")
                    sipServer.setText("")
                    sipPort.setText(AppConstants.APP_DEFAULT_PORT)
                    p2pEndpoint.setText("")
                    p2pUrl.setText("")
                    p2pPort.setText(AppConstants.APP_DEFAULT_PORT)
                }

                (requireActivity() as? MainActivity)?.invalidateOptionsMenu()

                hideKeyboard()
                ToastUtils.showSuccess(requireContext(), getString(R.string.sip_reset_confirm))
            }
        } catch (e: Exception) {
            ToastUtils.showError(requireContext(), getString(R.string.error_updating_sip))
        }
    }

    /**
     * Validates the user input based on current connection mode,
     * saves the settings to SharedPreferences, and restarts SIP configuration.
     */
    private fun saveSipSettings() {
        val sharedPref = requireContext().getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
        val isP2PMode = sharedPref.getBoolean(AppConstants.CONNECTION_MODE_P2P, false)

        if (isP2PMode) {
            saveP2PSettings()
        } else {
            saveSipServerSettings()
        }
    }

    /**
     * Validates and saves SIP server settings.
     */
    private fun saveSipServerSettings() {
        val username = binding.sipUsername.text.toString().trim()
        val password = binding.sipPassword.text.toString().trim()
        val server = binding.sipServer.text.toString().trim()
        val port = binding.sipPort.text.toString().trim()

        if (username.isEmpty() || password.isEmpty() || server.isEmpty() || port.isEmpty()) {
            ToastUtils.showError(requireContext(), getString(R.string.fill_all_fields))
            return
        }

        val portNumber = port.toIntOrNull()
        if (portNumber == null || portNumber <= 0 || portNumber > 65535) {
            ToastUtils.showError(requireContext(), getString(R.string.invalid_port))
            return
        }

        val sharedPref = requireContext().getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
        sharedPref.edit {
            putString(AppConstants.SIP_USERNAME, username)
            putString(AppConstants.SIP_PASSWORD, password)
            putString(AppConstants.SIP_SERVER, server)
            putString(AppConstants.SIP_PORT, port)
            putBoolean(AppConstants.AUTO_ANSWER_PREFS, binding.autoAnswerCheckbox.isChecked)
        }

        completeSettingsSave()
    }

    /**
     * Validates and saves P2P settings.
     */
    private fun saveP2PSettings() {
        val endpoint = binding.p2pEndpoint.text.toString().trim()
        val url = binding.p2pUrl.text.toString().trim()
        val port = binding.p2pPort.text.toString().trim()

        if (endpoint.isEmpty() || url.isEmpty() || port.isEmpty()) {
            ToastUtils.showError(requireContext(), getString(R.string.fill_all_fields))
            return
        }

        val portNumber = port.toIntOrNull()
        if (portNumber == null || portNumber <= 0 || portNumber > 65535) {
            ToastUtils.showError(requireContext(), getString(R.string.invalid_port))
            return
        }

        if (!SipUtils.isValidUrl(url)) {
            ToastUtils.showError(requireContext(), getString(R.string.invalid_url))
            return
        }

        if (SipUtils.getLocalIpAddress() != url) {
            ToastUtils.showError(requireContext(), getString(R.string.p2p_mismatch))
        }

        val sharedPref = requireContext().getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
        sharedPref.edit {
            putString(AppConstants.P2P_ENDPOINT, endpoint)
            putString(AppConstants.P2P_URL, url)
            putString(AppConstants.P2P_PORT, port)
            putBoolean(AppConstants.AUTO_ANSWER_PREFS, binding.autoAnswerCheckbox.isChecked)
        }

        completeSettingsSave()
    }

    /**
     * Completes the settings save process by updating toolbar and restarting SIP configuration.
     */
    private fun completeSettingsSave() {
        restartSipConfiguration()
        ToastUtils.showSuccess(requireContext(), getString(R.string.settings_saved))
        hideKeyboard()
        (requireActivity() as? MainActivity)?.invalidateOptionsMenu()
    }

    /**
     * Restarts SIP configuration through the main application.
     */
    private fun restartSipConfiguration() {
        try {
            val app = requireActivity().application as EraApp
            app.reconfigureSip()
        } catch (e: Exception) {
            ToastUtils.showError(requireContext(), getString(R.string.error_updating_sip))
        }
    }

    /**
     * Sets up touch events: hides the keyboard when tapping outside input fields.
     */
    @SuppressLint("ClickableViewAccessibility")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        view.setOnTouchListener { v, _ ->
            hideKeyboard()
            v.performClick()
            false
        }

        // Animations
        AnimationUtils.fadeDown(binding.sectionHeaderMode, delay = 80, translateDp = 25f)
        AnimationUtils.fadeDown(binding.modeCard, delay = 150)
        AnimationUtils.fadeUp(binding.sectionHeaderCredentials, delay = 200, translateDp = 25f)
        val visibleContainer = if (binding.p2pContainer.visibility == View.VISIBLE)
            binding.p2pContainer else binding.sipServerContainer
        AnimationUtils.fadeUp(visibleContainer, delay = 280)
        AnimationUtils.fadeUp(binding.sectionHeaderOptions, delay = 350, translateDp = 25f)
        AnimationUtils.fadeUp(binding.autoAnswerCard, delay = 420)
        AnimationUtils.fadeUp(binding.saveSettingsButton, delay = 480)
        AnimationUtils.fadeUp(binding.resetSipButton, delay = 530)
    }

    /**
     * Hides the keyboard if it is currently visible.
     */
    private fun hideKeyboard() {
        val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val view = requireActivity().currentFocus ?: View(requireContext())
        imm.hideSoftInputFromWindow(view.windowToken, 0)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}