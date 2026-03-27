package era.ui.contacts

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import era.R
import era.managers.TechnicianManager

/**
 * BottomSheetDialogFragment for displaying contact options (edit and delete).
 * Shows edit to all users; delete only when technician mode is active.
 */
class ContactOptionsBottomSheet : BottomSheetDialogFragment() {

    companion object {
        const val TAG = "ContactOptionsBottomSheet"

        fun newInstance(position: Int): ContactOptionsBottomSheet {
            val fragment = ContactOptionsBottomSheet()
            val args = Bundle()
            args.putInt("position", position)
            fragment.arguments = args
            return fragment
        }
    }

    private var position: Int = -1
    private var onEditCallback: ((Int) -> Unit)? = null
    private var onDeleteCallback: ((Int) -> Unit)? = null
    private lateinit var technicianManager: TechnicianManager

    fun setCallbacks(onEdit: (Int) -> Unit, onDelete: (Int) -> Unit) {
        onEditCallback = onEdit
        onDeleteCallback = onDelete
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        technicianManager = TechnicianManager(requireContext())
        arguments?.let {
            position = it.getInt("position", -1)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(R.layout.contact_options_bottom_sheet, container, false)
        val isTechnician = technicianManager.isActive()

        view.findViewById<View>(R.id.tv_edit)?.setOnClickListener {
            onEditCallback?.invoke(position)
            dismiss()
        }

        if (isTechnician) {
            view.findViewById<View>(R.id.tv_delete)?.setOnClickListener {
                onDeleteCallback?.invoke(position)
                dismiss()
            }
        } else {
            view.findViewById<View>(R.id.tv_delete)?.visibility = View.GONE
        }

        view.findViewById<View>(R.id.divider)?.visibility =
            if (isTechnician) View.VISIBLE else View.GONE

        return view
    }

    override fun onStart() {
        super.onStart()
        val dialog = dialog as? BottomSheetDialog
        dialog?.let {
            val bottomSheet = it.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bottomSheet?.let { sheet ->
                val behavior = BottomSheetBehavior.from(sheet)
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
                behavior.maxWidth = resources.getDimensionPixelSize(R.dimen.bottom_sheet_max_width)
            }
        }
    }
}
