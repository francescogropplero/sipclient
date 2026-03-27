package era.ui.settings.subpages

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.edit
import androidx.fragment.app.Fragment
import com.google.android.material.slider.Slider
import era.databinding.FragmentBrightnessBinding
import java.time.LocalTime

class BrightnessFragment : Fragment() {

    private var _binding: FragmentBrightnessBinding? = null
    private val binding get() = _binding!!

    private lateinit var sliderPrefs: SharedPreferences
    private lateinit var checkPrefs: SharedPreferences

    private val handler = Handler(Looper.getMainLooper())
    private var hideRunnable: Runnable? = null

    // Periodic brightness check (every 15 min)
    private val brightnessCheckRunnable = object : Runnable {
        override fun run() {
            if (_binding == null) return
            applyCurrentModeBrightness()
            handler.postDelayed(this, BRIGHTNESS_CHECK_INTERVAL_MS)
        }
    }

    // Slider <-> prefs mapping
    private val sliderKeys by lazy {
        mapOf(
            binding.mainBrightnessSlider to "slider_position",
            binding.dayBrightnessSlider to "day_brightness_slider",
            binding.nightBrightnessSlider to "night_brightness_slider"
        )
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Lifecycle
    // ═══════════════════════════════════════════════════════════════════════════

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentBrightnessBinding.inflate(inflater, container, false)
        initPrefs()
        binding.percentBar.visibility = View.GONE
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupSliders()
        setupMainBrightnessSlider()
        setupCheckbox()

        updateVisibility()
        applyCurrentModeBrightness()
        startBrightnessCheckLoop()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        handler.removeCallbacksAndMessages(null)
        _binding = null
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Initialization
    // ═══════════════════════════════════════════════════════════════════════════

    private fun initPrefs() {
        sliderPrefs = requireContext().getSharedPreferences("slider_prefs", Context.MODE_PRIVATE)
        checkPrefs = requireContext().getSharedPreferences("checkbox_prefs", Context.MODE_PRIVATE)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Sliders
    // ═══════════════════════════════════════════════════════════════════════════

    private fun setupSliders() {
        sliderKeys.forEach { (slider, key) ->
            slider.value = sliderPrefs.getFloat(key, slider.value)

            slider.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(s: Slider) = showPercentBar(s.value)
                override fun onStopTrackingTouch(s: Slider) {
                    sliderPrefs.edit { putFloat(key, s.value) }
                    delayedHidePercentBar()
                }
            })

            slider.addOnChangeListener { _, value, fromUser ->
                if (!fromUser) return@addOnChangeListener
                showPercentBar(value)
                applyCurrentModeBrightness()
            }
        }
    }

    private fun setupMainBrightnessSlider() {
        binding.mainBrightnessSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser && binding.mainBrightnessSlider.isEnabled) {
                applyBrightness(value / 100f)
            }
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Checkbox
    // ═══════════════════════════════════════════════════════════════════════════

    private fun setupCheckbox() = with(binding) {
        automaticBrightnessCheckbox.isChecked = checkPrefs.getBoolean("check_auto", false)

        automaticBrightnessCheckbox.setOnCheckedChangeListener { _, isChecked ->
            checkPrefs.edit { putBoolean("check_auto", isChecked) }

            mainBrightnessSlider.isEnabled = !isChecked
            updateVisibility()
            applyCurrentModeBrightness()
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Visibility
    // ═══════════════════════════════════════════════════════════════════════════

    private val isAutoMode: Boolean
        get() = binding.automaticBrightnessCheckbox.isChecked

    private fun updateVisibility() = with(binding) {
        val auto = isAutoMode

        // Manual section: visible only when auto is OFF
        headerManual.visibility = if (auto) View.GONE else View.VISIBLE
        cardManualBrightness.visibility = if (auto) View.GONE else View.VISIBLE

        // Day/Night sections: visible only when auto is ON
        headerDay.visibility = if (auto) View.VISIBLE else View.GONE
        cardDayBrightness.visibility = if (auto) View.VISIBLE else View.GONE
        headerNight.visibility = if (auto) View.VISIBLE else View.GONE
        cardNightBrightness.visibility = if (auto) View.VISIBLE else View.GONE
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Brightness logic
    // ═══════════════════════════════════════════════════════════════════════════

    private fun startBrightnessCheckLoop() {
        handler.removeCallbacks(brightnessCheckRunnable)
        handler.post(brightnessCheckRunnable)
    }

    private fun applyCurrentModeBrightness() {
        if (isAutoMode) {
            applyDayNightBrightness()
        }
        // Manual mode: the main slider listener handles it directly
    }

    private fun applyDayNightBrightness() {
        val now = LocalTime.now()
        val isDaytime = now.isAfter(DAY_START) && now.isBefore(DAY_END)
        val brightness = if (isDaytime) {
            binding.dayBrightnessSlider.value
        } else {
            binding.nightBrightnessSlider.value
        }
        applyBrightness(brightness / 100f)
    }

    private fun applyBrightness(level: Float) {
        activity?.window?.let { window ->
            window.attributes = window.attributes.apply {
                screenBrightness = level.coerceIn(0.2f, 1.0f)
            }
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Percent bar
    // ═══════════════════════════════════════════════════════════════════════════

    private fun showPercentBar(value: Float) {
        binding.percentBar.apply {
            hideRunnable?.let { handler.removeCallbacks(it) }
            text = "${value.toInt()}%"
            if (visibility != View.VISIBLE) {
                alpha = 1f
                visibility = View.VISIBLE
            }
        }
    }

    private fun delayedHidePercentBar() {
        hideRunnable?.let { handler.removeCallbacks(it) }
        hideRunnable = Runnable {
            binding.percentBar.animate()
                .alpha(0f)
                .setDuration(PERCENT_BAR_FADE_MS)
                .withEndAction {
                    binding.percentBar.visibility = View.GONE
                    binding.percentBar.alpha = 1f
                }
        }
        handler.postDelayed(hideRunnable!!, PERCENT_BAR_DELAY_MS)
    }

    companion object {
        private const val BRIGHTNESS_CHECK_INTERVAL_MS = 15 * 60 * 1000L  // 15 minutes
        private const val PERCENT_BAR_DELAY_MS = 2000L
        private const val PERCENT_BAR_FADE_MS = 300L

        private val DAY_START = LocalTime.of(7, 0)   // 07:00
        private val DAY_END = LocalTime.of(19, 0)     // 19:00
    }
}
