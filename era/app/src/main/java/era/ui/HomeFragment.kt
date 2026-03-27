package era.ui

import android.content.Context
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import era.R
import era.databinding.FragmentHomeBinding
import era.managers.CallLogManager
import era.utils.AnimationUtils
import era.utils.AppConstants
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HomeFragment : Fragment() {
    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupHero()

        binding.btnRubrica.setOnClickListener {
            findNavController().navigate(R.id.nav_contacts)
        }

        binding.btnImpostazioni.setOnClickListener {
            findNavController().navigate(R.id.nav_settings)
        }

        binding.btnSupervisions.setOnClickListener {
            findNavController().navigate(R.id.nav_supervisions)
        }

        binding.btnCallLog.setOnClickListener {
            findNavController().navigate(R.id.nav_call_log)
        }

        // Show/hide call log card based on technician contact setting (default true)
        val prefs = requireContext().getSharedPreferences(AppConstants.MAIN_SETTINGS, Context.MODE_PRIVATE)
        val callLogVisible = prefs.getBoolean(AppConstants.CONTACT_SECTION_ACTIVE, true)
        binding.btnCallLog.isVisible = callLogVisible

        // Equalize card heights after layout
        equalizeCardHeights()
    }

    override fun onResume() {
        super.onResume()
        updateMissedCallBadge()
    }

    private fun updateMissedCallBadge() {
        val ctx = context ?: return
        val prefs = ctx.getSharedPreferences(AppConstants.MAIN_SETTINGS, Context.MODE_PRIVATE)
        val lastSeen = prefs.getLong(AppConstants.MISSED_CALLS_LAST_SEEN, 0L)

        viewLifecycleOwner.lifecycleScope.launch {
            val count = withContext(Dispatchers.IO) {
                CallLogManager(ctx).countMissedSince(lastSeen)
            }
            if (_binding == null) return@launch
            val badge = binding.missedCallBadge
            if (count > 0) {
                badge.text = if (count > 99) "99+" else count.toString()
                badge.visibility = View.VISIBLE
            } else {
                badge.visibility = View.GONE
            }
        }
    }

    private fun equalizeCardHeights() {
        val cards = listOf(binding.btnRubrica, binding.btnSupervisions, binding.btnCallLog, binding.btnImpostazioni)
            .filter { it.isVisible }
        if (cards.isEmpty()) return
        binding.homeCardsGrid.post {
            if (_binding == null) return@post
            val maxHeight = cards.maxOf { it.height }
            cards.forEach { card ->
                val lp = card.layoutParams
                lp.height = maxHeight
                card.layoutParams = lp
            }
        }
    }

    private fun setupHero() {
        val ctx = context ?: return
        val startColor = ContextCompat.getColor(ctx, R.color.hero_gradient_start)
        val endColor = ContextCompat.getColor(ctx, R.color.hero_gradient_end)

        // Apply per-flavor gradient to title text
        applyGradient(binding.heroTitle, startColor, endColor)

        // Build mode pill chip (use endColor = darker shade for better light-mode contrast)
        setupModeChip(endColor)

        // Animations
        AnimationUtils.fadeUp(binding.heroTitle, delay = 80, duration = 600)
        AnimationUtils.fadeUp(binding.heroModeChip, delay = 100, duration = 600)
        AnimationUtils.fadeUp(binding.heroSubtitle, delay = 140, duration = 600)
        AnimationUtils.fadeUp(binding.btnRubrica, delay = 200)
        AnimationUtils.fadeUp(binding.btnSupervisions, delay = 280)
        AnimationUtils.fadeUp(binding.btnCallLog, delay = 360)
        AnimationUtils.fadeUp(binding.btnImpostazioni, delay = 440)
    }

    /**
     * Builds the mode pill chip with icon, text, and semi-transparent pill background.
     * e.g. "SIP · Endpoint 106" or "P2P · touch@192.168.76.150"
     */
    private fun setupModeChip(brandColor: Int) {
        val ctx = context ?: return
        val prefs = ctx.getSharedPreferences(AppConstants.SIP_SETTINGS, Context.MODE_PRIVATE)
        val isP2P = prefs.getBoolean(AppConstants.CONNECTION_MODE_P2P, false)

        val modeLabel: String
        val detail: String
        val iconRes: Int

        if (isP2P) {
            modeLabel = getString(R.string.hero_mode_p2p)
            iconRes = R.drawable.ic_mode_p2p
            val endpoint = prefs.getString(AppConstants.P2P_ENDPOINT, "") ?: ""
            val url = prefs.getString(AppConstants.P2P_URL, "") ?: ""
            detail = if (endpoint.isNotEmpty() && url.isNotEmpty()) "$endpoint@$url" else ""
        } else {
            modeLabel = getString(R.string.hero_mode_sip)
            iconRes = R.drawable.ic_mode_sip
            val username = prefs.getString(AppConstants.SIP_USERNAME, "") ?: ""
            detail = if (username.isNotEmpty()) "${getString(R.string.sip_username)} $username" else ""
        }

        val chipText = if (detail.isNotEmpty()) "$modeLabel · $detail" else modeLabel
        binding.heroModeChip.text = chipText

        // Set icon
        val icon = ContextCompat.getDrawable(ctx, iconRes)
        val iconSize = (16 * resources.displayMetrics.density).toInt()
        icon?.setBounds(0, 0, iconSize, iconSize)
        binding.heroModeChip.setCompoundDrawables(icon, null, null, null)

        // Pill background: brand color at ~12% opacity, fully rounded
        val pillBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 100f * resources.displayMetrics.density
            setColor((brandColor and 0x00FFFFFF) or 0x1F000000) // ~12% alpha
        }
        binding.heroModeChip.background = pillBg
    }

    /**
     * Applies a horizontal linear gradient to a TextView's text paint.
     */
    private fun applyGradient(textView: TextView, startColor: Int, endColor: Int) {
        textView.post {
            if (_binding == null) return@post
            val shader = LinearGradient(
                0f, 0f,
                textView.width.toFloat(), 0f,
                intArrayOf(startColor, endColor),
                null,
                Shader.TileMode.CLAMP
            )
            textView.paint.shader = shader
            textView.invalidate()
        }
    }
}
