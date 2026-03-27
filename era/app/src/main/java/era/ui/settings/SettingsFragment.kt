package era.ui.settings

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.fragment.app.Fragment
import androidx.navigation.findNavController
import com.google.android.flexbox.FlexDirection
import com.google.android.flexbox.FlexboxLayout
import com.google.android.flexbox.FlexboxLayoutManager
import com.google.android.flexbox.JustifyContent
import era.MainActivity
import era.R
import era.databinding.FragmentSettingsBinding
import era.managers.OnTechnicianModeStateChangeListener
import era.managers.TechnicianManager
import era.utils.AnimationUtils
import era.utils.AppConstants
import java.util.Locale

class SettingsFragment : Fragment(), View.OnClickListener, OnTechnicianModeStateChangeListener  {
    private var _binding: FragmentSettingsBinding? = null
    private lateinit var technicianManager: TechnicianManager
    private val binding get() = _binding!!

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        technicianManager = (requireActivity() as MainActivity).technicianManager
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    @SuppressLint("ClickableViewAccessibility", "ResourceType")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Register as listener for technician mode state changes
        technicianManager.addStateChangeListener(this)

        // Set up button listeners for language selection
        binding.Italiano.setOnClickListener(this)
        binding.English.setOnClickListener(this)
        binding.EspaOl.setOnClickListener(this)
        binding.Deutsch.setOnClickListener(this)
        binding.FranAis.setOnClickListener(this)

        // Setting up listeners for the different settings' pages
        binding.advancedBrightnessSettings.setOnClickListener {
            view.findNavController().navigate(R.id.nav_brightness)
        }

        binding.sipSettings.setOnClickListener {
            view.findNavController().navigate(R.id.nav_sip)
        }

        // Change PIN button - opens technician dialog directly in change PIN state
        binding.changePinSettings.setOnClickListener {
            (requireActivity() as? MainActivity)?.showTechnicianModeDialogForPinChange()
        }

        binding.technicianModeSettings.setOnClickListener {
            // Delegate to MainActivity's unified dialog
            (requireActivity() as? MainActivity)?.showTechnicianModeDialogFromSettings()
        }

        binding.contactsSettings.setOnClickListener {
            // Delegate to MainActivity's unified dialog
            (requireActivity() as? MainActivity)?.showContactSettingsPopup()
        }

        binding.supervisionSettings.setOnClickListener {
            view.findNavController().navigate(R.id.nav_supervisions_settings)
        }


        // Mapping the language to langCode (needed in order to apply to locale)
        val langCode = mapOf<com.google.android.material.chip.Chip, String>(
            binding.Italiano to "it",
            binding.English  to "en",
            binding.FranAis  to "fr",
            binding.EspaOl   to "es",
            binding.Deutsch  to "de"
        )
        val savedCode = getSavedLanguage(requireContext())
        val selectedChip = langCode.entries.find { it.value == savedCode }?.key
        selectedChip?.let { highlightSelectedLanguageButton(it) }

        // Hide keyboard on root touch
        this.binding.root.setOnTouchListener { _, _ ->
            hideKeyboard()
            false
        }

        // Customize navigation icon to home icon
        val activity = requireActivity() as AppCompatActivity
        activity.supportActionBar?.apply {
            setDisplayHomeAsUpEnabled(true)
            setHomeAsUpIndicator(ContextCompat.getDrawable(requireContext(), R.drawable.ic_home))
        }

        updateTechnicianModeDependentVisibility()
        setupAnimations()
    }

    private fun setupAnimations() {
        // Language section: fade-down (from top)
        AnimationUtils.fadeDown(binding.languageSectionHeader, delay = 80, translateDp = 30f)
        AnimationUtils.fadeDown(binding.languageButtonsFlexbox, delay = 150)

        // Configuration section: fade-up (from bottom)
        AnimationUtils.fadeUp(binding.configSectionHeader, delay = 200, translateDp = 30f)
        AnimationUtils.fadeUp(binding.settingsButtonsFlexbox, delay = 300)
    }

    /**
     * Updates visibility and layout of technician-mode-dependent settings based on current state.
     *
     * Responsibilities:
     * - Toggles visibility of SIP, Change PIN, and Contacts buttons (visible only if active)
     * - Adjusts FlexboxLayout justifyContent: FLEX_START if active (left-align for expanded options),
     *   CENTER if inactive (balanced centering)
     * - Logs changes for debugging
     * - Safe for repeated calls (e.g., on state change or init)
     *
     * @param isActive Boolean indicating if technician mode is active (overrides manager check for flexibility)
     * @return Unit (side effects: updates UI elements)
     */
    private fun updateTechnicianModeDependentVisibility(isActive: Boolean? = null) {
        val active = isActive ?: technicianManager.isActive()  // Use param if provided, else query manager
        binding.sipSettings.visibility = if (active) View.VISIBLE else View.GONE
        binding.changePinSettings.visibility = if (active) View.VISIBLE else View.GONE
        binding.contactsSettings.visibility = if (active) View.VISIBLE else View.GONE
        binding.supervisionSettings.visibility = if (active) View.VISIBLE else View.GONE
        binding.changePinSettingsInv2.visibility = if (!active) View.GONE else View.INVISIBLE

        // Show version label only in technician mode
        binding.versionLabel.visibility = if (active) View.VISIBLE else View.GONE
        if (active) {
            val versionName = requireContext().packageManager
                .getPackageInfo(requireContext().packageName, 0).versionName
            binding.versionLabel.text = getString(R.string.version_format, versionName)
        }

        // New: Adjust FlexboxLayout based on state
        val flexboxLayout = binding.settingsButtonsFlexbox  // Type-safe via binding
        flexboxLayout.let {
            it.justifyContent = if (active) JustifyContent.SPACE_AROUND else JustifyContent.CENTER
        }

        Log.d("SettingsFragment", "Technician-dependent settings updated: active=$active, justifyContent=${if (active) "FLEX_START" else "CENTER"}")
    }

    /**
     * Called when technician mode state changes.
     * Implements OnTechnicianModeStateChangeListener interface.
     *
     * Responsibilities:
     * - Updates visibility and layout of dependent UI elements (buttons and Flexbox)
     * - Runs on main thread (safe for UI updates)
     * - Logs state change for debugging
     *
     * @param isActive Boolean true if mode is now active, false if deactivated
     * @return Unit (side effects: updates UI via helper method)
     */
    override fun onTechnicianModeStateChanged(isActive: Boolean) {
        Log.d("SettingsFragment", "Technician mode state changed: isActive=$isActive")
        updateTechnicianModeDependentVisibility(isActive)  // Pass param for direct state
    }

    override fun onClick(v: View) {
        if (v !is com.google.android.material.chip.Chip) return
        highlightSelectedLanguageButton(v)
        val langCode = when (v) {
            binding.Italiano -> "it"
            binding.English  -> "en"
            binding.FranAis  -> "fr"
            binding.EspaOl   -> "es"
            binding.Deutsch  -> "de"
            else -> return
        }
        saveLanguage(requireContext(), langCode)
        // Capture screenshot for smooth crossfade transition
        //try {
        //    val rootView = requireActivity().window.decorView.rootView
        //    val bitmap = android.graphics.Bitmap.createBitmap(
        //        rootView.width, rootView.height, android.graphics.Bitmap.Config.ARGB_8888
        //    )
        //    rootView.draw(android.graphics.Canvas(bitmap))
        //    MainActivity.themeTransitionScreenshot = bitmap
        //} catch (e: Exception) {
        //    android.util.Log.w("SettingsFragment", "Could not capture screenshot for transition", e)
        //}
        requireActivity().recreate()
    }

    // Highlight selected button function
    fun highlightSelectedLanguageButton(selected: com.google.android.material.chip.Chip) {
        listOf(
            binding.Italiano, binding.Deutsch, binding.English,
            binding.EspaOl, binding.FranAis
        ).forEach { chip ->
            val isSelected = chip.id == selected.id
            chip.isChecked = isSelected
            chip.chipBackgroundColor = ColorStateList.valueOf(
                if (isSelected)
                    ContextCompat.getColor(requireContext(), R.color.side_menu)
                else
                    ContextCompat.getColor(requireContext(), R.color.background_color)
            )
        }
    }

    // Function to hide keyboard when empty portion of the screen is touched
    private fun hideKeyboard() {
        val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(view?.windowToken, 0)
        view?.clearFocus()
    }
    // Function to get past user's saved language
    private fun getSavedLanguage(context: Context): String? {
        val prefs = context.getSharedPreferences(AppConstants.MAIN_SETTINGS, Context.MODE_PRIVATE)
        return prefs.getString(AppConstants.SELECTED_LANGUAGE, AppConstants.DEFAULT_LANGUAGE)
    }
    // FUnction to save in memory currently slected language
    private fun saveLanguage(context: Context, langCode: String) {
        context.getSharedPreferences(AppConstants.MAIN_SETTINGS, Context.MODE_PRIVATE)
            .edit {
                putString(AppConstants.SELECTED_LANGUAGE, langCode)
            }
    }
    override fun onDestroyView() {
        super.onDestroyView()
        // Deregister listener to prevent callbacks on destroyed fragment
        technicianManager.removeStateChangeListener(this)
        _binding = null
    }
    // FUnction to actually upload the language and make the changes on screen
    companion object {
        fun applyLocale(context: Context): Context {
            val prefs = context.getSharedPreferences(AppConstants.MAIN_SETTINGS, Context.MODE_PRIVATE)
            val lang = prefs.getString(AppConstants.SELECTED_LANGUAGE, AppConstants.DEFAULT_LANGUAGE)!!
            val locale = Locale(lang)
            Locale.setDefault(locale)
            val config = Configuration(context.resources.configuration)
            config.setLocale(locale)
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                context.createConfigurationContext(config)
            } else {
                @Suppress("DEPRECATION")
                context.resources.updateConfiguration(config, context.resources.displayMetrics)
                context
            }
        }
    }
}