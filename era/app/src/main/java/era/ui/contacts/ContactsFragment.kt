package era.ui.contacts

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Context.MODE_PRIVATE
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.addTextChangedListener
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.navigation.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import era.EraApp
import era.MainActivity
import era.R
import era.data.model.Contact
import era.databinding.FragmentContactsBinding
import era.managers.ContactManager
import era.managers.OnTechnicianModeStateChangeListener
import era.managers.TechnicianManager
import era.utils.AnimationUtils
import era.utils.AppConstants
import era.utils.ToastUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Fragment for displaying and managing contacts.
 * Delegates form logic to [ContactFormDialog], call logic to [ContactCallHelper],
 * list rendering to [ContactsAdapter], and options to [ContactOptionsBottomSheet].
 */
class ContactsFragment : Fragment(), OnTechnicianModeStateChangeListener {

    private var _binding: FragmentContactsBinding? = null
    private val binding get() = _binding!!

    private val contacts = mutableListOf<Contact>()
    private val displayedContacts = mutableListOf<Contact>()
    private lateinit var adapter: ContactsAdapter
    private lateinit var contactManager: ContactManager
    private lateinit var technicianManager: TechnicianManager
    private lateinit var callHelper: ContactCallHelper
    private var isP2PMode: Boolean = false
    private var currentQuery: String = ""
    private var isCallActive: Boolean = false

    // ── Lifecycle ────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        contactManager = ContactManager(requireContext())
        technicianManager = (requireActivity() as MainActivity).technicianManager

        val filter = IntentFilter(AppConstants.CALL_STATE_ACTION)
        LocalBroadcastManager.getInstance(requireContext()).registerReceiver(callStateReceiver, filter)
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentContactsBinding.inflate(inflater, container, false)
        isP2PMode = requireContext().getSharedPreferences(AppConstants.SIP_SETTINGS, MODE_PRIVATE)
            .getBoolean(AppConstants.CONNECTION_MODE_P2P, false)

        val app = requireActivity().application as EraApp
        callHelper = ContactCallHelper(requireContext(), app, isP2PMode)

        loadContacts()
        setupUI()
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        technicianManager.addStateChangeListener(this)

        val activity = requireActivity() as AppCompatActivity
        activity.supportActionBar?.apply {
            setDisplayHomeAsUpEnabled(true)
            setHomeAsUpIndicator(ContextCompat.getDrawable(requireContext(), R.drawable.ic_home))
        }

        AnimationUtils.fadeDown(binding.searchCard, delay = 80)
        AnimationUtils.fadeUp(binding.contactsHeader, delay = 150)
        AnimationUtils.fadeUp(binding.contactsList, delay = 250)
        AnimationUtils.fadeDown(binding.callLogFab, delay = 200, translateDp = 20f)
        AnimationUtils.fadeDown(binding.addContactFab, delay = 260, translateDp = 20f)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        LocalBroadcastManager.getInstance(requireContext()).unregisterReceiver(callStateReceiver)
        technicianManager.removeStateChangeListener(this)
        _binding = null
    }

    // ── Technician mode listener ─────────────────────────────────────────

    override fun onTechnicianModeStateChanged(isActive: Boolean) {
        Log.d("ContactsFragment", "Technician mode state changed: isActive=$isActive")
        updateAddFabVisibility()
    }

    private fun updateAddFabVisibility() {
        val isActive = technicianManager.isActive()
        binding.addContactFab.visibility = if (isActive) View.VISIBLE else View.GONE
    }

    // ── UI setup ─────────────────────────────────────────────────────────

    private fun setupUI() {
        adapter = ContactsAdapter(displayedContacts, isP2PMode, ::editContact, ::deleteContact, ::callContact, ::superviseContact)

        val prefs = context?.getSharedPreferences(AppConstants.MAIN_SETTINGS, MODE_PRIVATE)
        val callLogEnabled = prefs?.getBoolean(AppConstants.CONTACT_SECTION_ACTIVE, false)
        val showCallLog = technicianManager.isActive() || callLogEnabled == true

        binding.callLogFab.visibility = if (showCallLog) View.VISIBLE else View.GONE
        binding.callLogFab.setOnClickListener {
            view?.findNavController()?.navigate(R.id.action_nav_supervisions_to_nav_call_log)
        }

        binding.contactsList.adapter = adapter
        binding.contactsList.layoutManager = LinearLayoutManager(requireContext())
        binding.addContactFab.setOnClickListener { showForm(null) }
        binding.contactsHeader.visibility = View.VISIBLE
        binding.contactsList.visibility = View.VISIBLE
        binding.addContactFab.visibility =
            if (technicianManager.isActive()) View.VISIBLE else View.GONE
        binding.p2pMessage.visibility = View.GONE

        binding.searchEditText.addTextChangedListener { text ->
            currentQuery = text.toString().trim()
            filterContacts(currentQuery)
            binding.iconClear.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
        }

        binding.iconClear.setOnClickListener {
            binding.searchEditText.text?.clear()
        }

        displayedContacts.clear()
        displayedContacts.addAll(contacts)
        adapter.notifyDataSetChanged()
    }

    // ── Data loading & filtering ─────────────────────────────────────────

    private fun loadContacts() {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val mode = if (isP2PMode) AppConstants.P2P_MODE else AppConstants.SIP_MODE
                val loadedContacts = withContext(Dispatchers.IO) {
                    contactManager.getContactsByMode(mode)
                }
                contacts.clear()
                contacts.addAll(loadedContacts)
                displayedContacts.clear()
                displayedContacts.addAll(contacts)
                adapter.notifyDataSetChanged()
            } catch (e: Exception) {
                ToastUtils.showError(requireContext(), getString(R.string.error_loading_contacts))
            }
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun filterContacts(query: String) {
        displayedContacts.clear()
        if (query.isEmpty()) {
            displayedContacts.addAll(contacts)
        } else {
            val lowerQuery = query.lowercase()
            val filtered = contacts.filter { contact ->
                val aliasLower = contact.alias.lowercase()
                val endpointLower = if (isP2PMode) {
                    contact.ip?.lowercase() ?: ""
                } else {
                    contact.endpoint?.lowercase() ?: ""
                }
                aliasLower.contains(lowerQuery) || endpointLower.contains(lowerQuery)
            }
            displayedContacts.addAll(filtered)
        }
        adapter.notifyDataSetChanged()
    }

    // ── Contact actions ──────────────────────────────────────────────────

    private fun callContact(position: Int) {
        val contact = displayedContacts.getOrNull(position)
        if (contact == null) {
            ToastUtils.showError(requireContext(), getString(R.string.invalid_contact))
            return
        }
        callHelper.callContact(contact)
    }

    private fun superviseContact(position: Int) {
        val contact = displayedContacts.getOrNull(position)
        if (contact == null) {
            ToastUtils.showError(requireContext(), getString(R.string.invalid_contact))
            return
        }
        callHelper.superviseContact(contact, parentFragmentManager)
    }

    private fun editContact(position: Int) {
        val contactToEdit = displayedContacts[position]
        showForm(contactToEdit)
    }

    private fun deleteContact(position: Int) {
        if (position < 0 || position >= displayedContacts.size) {
            ToastUtils.showError(requireContext(), getString(R.string.error_deleting_contact))
            return
        }

        val contactToDelete = displayedContacts[position]

        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.delete_confirm)
            .setPositiveButton(R.string.yes) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            contactManager.delete(contactToDelete)
                        }
                        (requireActivity().application as era.EraApp).refreshContactsCache()
                        val removedFromMain = contacts.removeAll { it.id == contactToDelete.id }
                        if (removedFromMain) {
                            filterContacts(currentQuery)
                            Log.d("ContactsFragment", "Contact deleted: ${contactToDelete.id}")
                        }
                    } catch (e: Exception) {
                        Log.e("ContactsFragment", "Error deleting contact", e)
                        ToastUtils.showError(requireContext(), getString(R.string.error_deleting_contact))
                    }
                }
            }
            .setNegativeButton(R.string.no, null)
            .show()
    }

    // ── Form dialog ──────────────────────────────────────────────────────

    private fun showForm(contact: Contact?) {
        val formDialog = ContactFormDialog(
            context = requireContext(),
            inflater = layoutInflater,
            isP2PMode = isP2PMode,
            contactManager = contactManager,
            technicianManager = technicianManager,
            coroutineScope = viewLifecycleOwner.lifecycleScope,
            onContactSaved = { loadContacts() }
        )
        formDialog.show(contact)
    }

    // ── Call state broadcast receiver ────────────────────────────────────

    private val callStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent?.getStringExtra(AppConstants.CALL_STATE_KEY)?.let { state ->
                when (state) {
                    AppConstants.CALL_STATE_CONNECTED -> {
                        isCallActive = true
                        if (::adapter.isInitialized) adapter.updateCallState(true)
                    }
                    AppConstants.CALL_STATE_RELEASED -> {
                        isCallActive = false
                        if (::adapter.isInitialized) adapter.updateCallState(false)
                    }
                }
            }
        }
    }
}
