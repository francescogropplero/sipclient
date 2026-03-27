package era.ui.contacts

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.RecyclerView
import era.R
import era.data.model.Contact
import era.databinding.ItemContactBinding
import era.utils.AppConstants

/**
 * Adapter for displaying contacts in a RecyclerView.
 * Handles binding contact data and click events for call, edit, delete, and supervise actions.
 *
 * @property contacts List<Contact> the list of contacts to display
 * @property isP2PMode Boolean indicating if P2P mode is active
 * @property onEdit (Int) -> Unit callback for edit action
 * @property onDelete (Int) -> Unit callback for delete action
 * @property onCall (Int) -> Unit callback for call action
 * @property onSupervise (Int) -> Unit callback for supervise action
 */
class ContactsAdapter(
    private val contacts: List<Contact>,
    private val isP2PMode: Boolean,
    private val onEdit: (Int) -> Unit,
    private val onDelete: (Int) -> Unit,
    private val onCall: (Int) -> Unit,
    private val onSupervise: (Int) -> Unit
) : RecyclerView.Adapter<ContactsAdapter.ViewHolder>() {

    private var isCallActive: Boolean = false

    class ViewHolder(val binding: ItemContactBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemContactBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val contact = contacts[position]
        with(holder.binding) {
            if (isP2PMode) {
                tvEndpoint.text = contact.ip ?: "-"
                tvAlias.text = contact.alias.ifEmpty { "-" }
            } else {
                tvEndpoint.text = contact.endpoint ?: "-"
                tvAlias.text = contact.alias.ifEmpty { "-" }
            }
            ivType.setImageResource(
                if (contact.type == AppConstants.SIP_MODE) R.drawable.dialer_sip_24px else R.drawable.video_call_24px
            )

            btnCall.isEnabled = !isCallActive
            btnCall.alpha = if (isCallActive) 0.5f else 1.0f
            btnCall.setOnClickListener {
                if (!isCallActive) {
                    onCall(holder.adapterPosition)
                }
            }

            // Supervision button: enabled only for Video-type contacts with RTSP URL
            val canSupervise = contact.type == AppConstants.VIDEO_MODE
                    && !contact.videoStream.isNullOrBlank()
            val supervisionEnabled = canSupervise && !isCallActive

            btnVideoCall.isEnabled = supervisionEnabled
            btnVideoCall.alpha = if (supervisionEnabled) 1.0f else 0.3f
            btnVideoCall.setOnClickListener {
                if (supervisionEnabled) {
                    onSupervise(holder.adapterPosition)
                }
            }

            btnOptions.setOnClickListener {
                val activity = holder.itemView.context as? FragmentActivity
                activity?.let {
                    val bottomSheet = ContactOptionsBottomSheet.newInstance(position)
                    bottomSheet.setCallbacks(onEdit, onDelete)
                    bottomSheet.show(it.supportFragmentManager, ContactOptionsBottomSheet.TAG)
                }
            }
        }
    }

    override fun getItemCount(): Int = contacts.size

    @SuppressLint("NotifyDataSetChanged")
    fun updateCallState(active: Boolean) {
        isCallActive = active
        notifyDataSetChanged()
    }
}
