package era.ui.supervisions

import android.content.Context
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import androidx.core.content.edit
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import era.R
import era.databinding.FragmentSupervisionsSettingsBinding
import era.utils.AnimationUtils
import era.utils.AppConstants
import era.utils.ToastUtils

/**
 * Fragment for configuring Supervisions settings.
 * Allows user to set URL, username, and password for WebView authentication.
 */
class SupervisionsSettingsFragment : Fragment() {
    private var _binding: FragmentSupervisionsSettingsBinding? = null
    private val binding get() = _binding!!
    private val sharedViewModel: SharedViewModel by activityViewModels()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSupervisionsSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Touch listener to hide keyboard when empty portion of the screen is touched
        view.setOnTouchListener { v, _ ->
            hideKeyboard()
            v.performClick()
            false
        }

        loadSavedValues()
        setupTextWatchers()

        binding.btnClearSupervisions.setOnClickListener {
            clearAllData()
        }

        setupAnimations()
    }

    private fun setupAnimations() {
        AnimationUtils.fadeDown(binding.headerTitle, delay = 80, translateDp = 25f)
        AnimationUtils.fadeDown(binding.headerSubtitle, delay = 130, translateDp = 25f)
        AnimationUtils.fadeUp(binding.sectionHeaderConnection, delay = 180, translateDp = 25f)
        AnimationUtils.fadeUp(binding.urlCard, delay = 250)
        AnimationUtils.fadeUp(binding.sectionHeaderAuth, delay = 320, translateDp = 25f)
        AnimationUtils.fadeUp(binding.credentialsCard, delay = 390)
        AnimationUtils.fadeUp(binding.infoContainer, delay = 440)
        AnimationUtils.fadeUp(binding.btnClearSupervisions, delay = 500)
    }

    /**
     * Loads saved values from SharedPreferences and populates the fields.
     */
    private fun loadSavedValues() {
        val sharedPref = requireActivity().getSharedPreferences(
            AppConstants.SUPERVISIONS_SETTINGS,
            Context.MODE_PRIVATE
        )

        val savedUrl = sharedPref.getString(AppConstants.SUPERVISIONS_URL, "") ?: ""
        val savedUser = sharedPref.getString(AppConstants.SUPERVISIONS_USER, "") ?: ""
        val savedPassword = sharedPref.getString(AppConstants.SUPERVISIONS_PASSWORD, "") ?: ""

        binding.etUrl.setText(savedUrl)
        binding.etUser.setText(savedUser)
        binding.etPassword.setText(savedPassword)

        sharedViewModel.Url.value = savedUrl
        sharedViewModel.User.value = savedUser
        sharedViewModel.Password.value = savedPassword
    }

    /**
     * Sets up text watchers to save changes to SharedPreferences.
     */
    private fun setupTextWatchers() {
        val sharedPref = requireActivity().getSharedPreferences(
            AppConstants.SUPERVISIONS_SETTINGS,
            Context.MODE_PRIVATE
        )

        // URL watcher
        binding.etUrl.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                sharedPref.edit { putString(AppConstants.SUPERVISIONS_URL, s.toString()) }
                sharedViewModel.Url.value = s.toString()
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        // User watcher
        binding.etUser.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                sharedPref.edit { putString(AppConstants.SUPERVISIONS_USER, s.toString()) }
                sharedViewModel.User.value = s.toString()
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        // Password watcher
        binding.etPassword.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                sharedPref.edit { putString(AppConstants.SUPERVISIONS_PASSWORD, s.toString()) }
                sharedViewModel.Password.value = s.toString()
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
    }

    /**
     * Clears all supervision settings: input fields, SharedPreferences, ViewModel,
     * and signals SupervisionsFragment to stop the WebView connection.
     */
    private fun clearAllData() {
        binding.etUrl.setText("")
        binding.etUser.setText("")
        binding.etPassword.setText("")

        requireActivity().getSharedPreferences(AppConstants.SUPERVISIONS_SETTINGS, Context.MODE_PRIVATE)
            .edit {
                putString(AppConstants.SUPERVISIONS_URL, "")
                putString(AppConstants.SUPERVISIONS_USER, "")
                putString(AppConstants.SUPERVISIONS_PASSWORD, "")
            }

        sharedViewModel.Url.value = ""
        sharedViewModel.User.value = ""
        sharedViewModel.Password.value = ""
        sharedViewModel.clearTrigger.value = true

        hideKeyboard()
        ToastUtils.showSuccess(requireContext(), getString(R.string.supervisions_clear_data_confirm))
    }

    /**
     * Hides the soft keyboard.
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