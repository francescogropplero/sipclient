package era.ui.call_log

import com.google.android.material.datepicker.MaterialDatePicker
import android.graphics.Color
import android.graphics.PorterDuff
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.core.widget.addTextChangedListener
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import era.R
import era.databinding.FragmentCallLogBinding
import era.databinding.ItemCallLogBinding
import era.data.model.CallLog
import era.managers.CallLogManager
import era.utils.ToastUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.text.ParseException
import android.content.Context
import androidx.core.view.isVisible
import era.utils.AnimationUtils
import era.utils.AppConstants

class CallLogFragment : Fragment() {
    private var _binding: FragmentCallLogBinding? = null
    private val binding get() = _binding!!
    private lateinit var callLogManager: CallLogManager
    private lateinit var adapter: CallLogAdapter
    private var fullLogs: List<CallLog> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        callLogManager = CallLogManager(requireContext())
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCallLogBinding.inflate(inflater, container, false)
        setupUI()
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // filter_pill exists only in phone layout (nullable on tablet)
        binding.filterPill?.let { AnimationUtils.fadeUp(it, delay = 0) }
        if (binding.filterCard.isVisible) AnimationUtils.fadeUp(binding.filterCard, delay = 0)
        if (binding.callsHeader.isVisible) AnimationUtils.fadeUp(binding.callsHeader, delay = 100)
        AnimationUtils.fadeUp(binding.callLogList, delay = 180)
    }

    /**
     * Initialises the UI components, configures the RecyclerView adapter,
     * wires the collapsible filter toggle, and loads call logs from the database.
     *
     * On phone-portrait layouts the filter card starts collapsed and is
     * shown/hidden via [btn_toggle_filters].  On tablet (sw600dp) the toggle
     * button is GONE in XML and the card is always visible.
     */
    private fun setupUI() {
        adapter = CallLogAdapter(emptyList())
        binding.callLogList.adapter = adapter
        binding.callLogList.layoutManager = LinearLayoutManager(requireContext())

        // Filter toggle — only functional on phone portrait (GONE on tablet via XML)
        binding.btnToggleFilters.setOnClickListener {
            val card = binding.filterCard
            val expanding = !card.isVisible
            card.isVisible = expanding
            // Swap the button text to hint current state
            binding.btnToggleFilters.setText(
                if (expanding) R.string.filter_hide else R.string.filter_apply
            )
        }

        // Load call logs asynchronously
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val logs = withContext(Dispatchers.IO) {
                    callLogManager.getAll()
                }
                fullLogs = logs

                if (logs.isEmpty()) {
                    binding.emptyState.visibility = View.VISIBLE
                    binding.callLogList.visibility = View.GONE
                } else {
                    binding.emptyState.visibility = View.GONE
                    binding.callLogList.visibility = View.VISIBLE
                    adapter.updateLogs(fullLogs)
                }
            } catch (e: Exception) {
                Log.e("CallLogFragment", "Failed to load call logs", e)
                binding.emptyState.visibility = View.VISIBLE
                binding.callLogList.visibility = View.GONE
            }
        }

        setupFilters()
    }

    /**
     * Wires listeners for the filter inputs and action buttons.
     *
     * - Name field triggers instant search via [addTextChangedListener].
     * - Date fields open a [DatePickerDialog] on click (keyboard input disabled in XML).
     * - "Apply" button forces a filter pass.
     * - "Remove" button clears all inputs and resets the list.
     */
    private fun setupFilters() {
        // Name filter — instant search on text change
        binding.etFilterName.addTextChangedListener { text ->
            applyFilters(text.toString().trim())
        }

        // Date fields — open DatePickerDialog on click
        binding.etFilterFrom.setOnClickListener { showDatePicker(binding.etFilterFrom) }
        binding.etFilterTo.setOnClickListener { showDatePicker(binding.etFilterTo) }

        // Apply button
        binding.btnFilter.setOnClickListener {
            applyFilters(binding.etFilterName.text.toString().trim())
        }

        // Remove filter button
        binding.btnRemoveFilter.setOnClickListener {
            removeFilters()
        }
    }

    /**
     * Shows a MaterialDatePicker and sets the selected date in the provided EditText.
     * @param editText EditText to set the selected date into
     */
    private fun showDatePicker(editText: EditText) {
        val picker = MaterialDatePicker.Builder.datePicker()
            .setTitleText("")
            .build()
        picker.addOnPositiveButtonClickListener { selection ->
            val formatter = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
            editText.setText(formatter.format(Date(selection)))
            applyFilters(binding.etFilterName.text.toString().trim())
        }
        picker.show(parentFragmentManager, "date_picker")
    }

    /**
     * Applies filters to the fullLogs and updates the adapter.
     * @param nameQuery String to filter by name (alias or remoteAddress)
     */
    private fun applyFilters(nameQuery: String) {
        var filtered = fullLogs

        // Filter by name (case-insensitive contains on alias or remoteAddress)
        if (nameQuery.isNotEmpty()) {
            filtered = filtered.filter {
                it.alias?.contains(nameQuery, ignoreCase = true) == true ||
                        it.remoteAddress.contains(nameQuery, ignoreCase = true)
            }
        }

        // Parse and filter by date range
        val fromStr = binding.etFilterFrom.text.toString().trim()
        val toStr = binding.etFilterTo.text.toString().trim()
        val formatter = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())

        try {
            if (fromStr.isNotEmpty()) {
                val fromDate = formatter.parse(fromStr)
                if (fromDate != null) {
                    val fromTime = fromDate.time // Start of day
                    filtered = filtered.filter { it.startTime >= fromTime }
                }
            }
            if (toStr.isNotEmpty()) {
                val toDate = formatter.parse(toStr)
                if (toDate != null) {
                    // end of day = start of next day minus 1 ms
                    val toTime = toDate.time + 86_399_999L
                    filtered = filtered.filter { it.startTime <= toTime }
                }
            }
        } catch (e: ParseException) {
            ToastUtils.showError(requireContext(), "Invalid date format. Use dd/MM/yyyy")
            return
        }

        // Update UI
        if (filtered.isEmpty()) {
            binding.emptyState.visibility = View.VISIBLE
            binding.callLogList.visibility = View.GONE
        } else {
            binding.emptyState.visibility = View.GONE
            binding.callLogList.visibility = View.VISIBLE
            adapter.updateLogs(filtered)
        }
    }

    /**
     * Removes all filters and resets the adapter to display the full log list.
     */
    private fun removeFilters() {
        // Clear filter inputs
        binding.etFilterName.text?.clear()
        binding.etFilterFrom.text?.clear()
        binding.etFilterTo.text?.clear()

        // Reset to full logs
        if (fullLogs.isNotEmpty()) {
            binding.emptyState.visibility = View.GONE
            binding.callLogList.visibility = View.VISIBLE
            adapter.updateLogs(fullLogs)
        } else {
            binding.emptyState.visibility = View.VISIBLE
            binding.callLogList.visibility = View.GONE
        }
    }

    override fun onResume() {
        super.onResume()
        // Mark missed calls as seen
        requireContext().getSharedPreferences(AppConstants.MAIN_SETTINGS, Context.MODE_PRIVATE)
            .edit()
            .putLong(AppConstants.MISSED_CALLS_LAST_SEEN, System.currentTimeMillis())
            .apply()
        // Refresh the list when returning to the fragment
        setupUI()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

class CallLogAdapter(private var callLogs: List<CallLog>) :
    RecyclerView.Adapter<CallLogAdapter.ViewHolder>() {

    class ViewHolder(val binding: ItemCallLogBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemCallLogBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return ViewHolder(binding)
    }

    /**
     * Binds a [CallLog] item to the provided [ViewHolder] for display in a RecyclerView.
     *
     * This function is responsible for populating the views in the [holder] with the
     * data from the [CallLog] at the given [position]. It formats and displays:
     * - The alias or remote address of the call.
     * - Call duration in MM:SS format.
     * - Call start time as a formatted date/time string.
     * - Call direction icon and color based on call status and direction.
     *
     * @param holder The [ViewHolder] containing the views to bind data to.
     * @param position The position of the item in the adapter's dataset.
     *
     * Responsibilities:
     * 1. Display the caller's alias or remote address in `tvAlias`.
     * 2. Convert the call duration (in seconds) to MM:SS format and display in `tvDuration`.
     * 3. Format the start timestamp as "dd/MM/yyyy HH:mm" and display in `tvStartTime`.
     * 4. Select the appropriate icon for the call direction (`ivDirection`) based on
     *    call direction and status (incoming/outgoing, ended/missed/declined/cancelled).
     * 5. Apply a tint color to the direction icon based on call status:
     *    - Green for successful calls ("ended").
     *    - Red for failed calls ("declined", "missed", "cancelled").
     *    - Gray for ongoing or unknown status.
     * 6. Logs debug information about the binding for development purposes.
     */
    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val callLog = callLogs[position]
        with(holder.binding) {
            // Set alias (combining remote address and alias if available)
            tvAlias.text = if (callLog.alias.isNullOrEmpty()) callLog.remoteAddress else "${callLog.remoteAddress} (${callLog.alias})"

            // Format duration as MM:SS
            val minutes = callLog.duration / 60
            val seconds = callLog.duration % 60
            tvDuration?.text = String.format("%d:%02d", minutes, seconds)

            // Format timestamp
            tvStartTime.text = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(callLog.startTime))

            Log.d("CallLogAdapter", "binding id=${callLog.id} dir=${callLog.direction} status=${callLog.status}")

            val status = callLog.status.lowercase()
            val iconRes = when {
                callLog.direction == "outgoing" && status == "ended" -> R.drawable.ic_call_made
                callLog.direction == "outgoing" && (status == "declined" || status == "missed" || status == "cancelled") -> R.drawable.ic_call_made
                callLog.direction == "incoming" && status == "ended" -> R.drawable.ic_call_received
                callLog.direction == "incoming" && status == "declined" -> R.drawable.ic_call_received
                callLog.direction == "incoming" && status == "missed" -> R.drawable.ic_call_missed
                else -> R.drawable.video_call_24px
            }
            ivDirection.setImageResource(iconRes)

            // Circle background color per status, always white icon for contrast
            val circleColor = when (status) {
                "ended" -> ContextCompat.getColor(holder.itemView.context, R.color.fab_answer)
                "declined", "missed", "cancelled" -> ContextCompat.getColor(holder.itemView.context, R.color.fab_refuse)
                else -> ContextCompat.getColor(holder.itemView.context, R.color.fab_toggle_active)
            }
            val bg = DrawableCompat.wrap(ivDirection.background.mutate())
            DrawableCompat.setTint(bg, circleColor)
            ivDirection.background = bg
            ivDirection.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
        }
    }

    override fun getItemCount(): Int = callLogs.size

    /**
     * Updates the list of call logs and notifies the adapter.
     * @param newLogs The new list of call logs.
     */
    fun updateLogs(newLogs: List<CallLog>) {
        callLogs = newLogs
        notifyDataSetChanged()
    }
}