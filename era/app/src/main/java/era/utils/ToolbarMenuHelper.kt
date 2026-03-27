package era.utils

import android.content.Context
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.core.content.ContextCompat
import era.EraApp
import era.R
import era.managers.DoNotDisturbManager

object ToolbarMenuHelper {

    data class PopupItem(
        val iconRes: Int,
        val tint: Int,
        val title: String,
        val action: () -> Unit
    )

    fun isSmallScreen(context: Context): Boolean {
        val widthDp = context.resources.displayMetrics.widthPixels / context.resources.displayMetrics.density
        return widthDp < 600
    }

    fun prepareOptionsMenu(
        context: Context,
        menu: Menu,
        app: EraApp,
        doNotDisturbManager: DoNotDisturbManager,
        isTechnicianActive: Boolean,
        isDarkMode: Boolean
    ): Boolean {
        val iconSizePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 32f, context.resources.displayMetrics
        ).toInt()
        val primaryColor = ContextCompat.getColor(context, R.color.text_primary)

        // On small screens, hide all toolbar items and show only the three-dots options button
        if (isSmallScreen(context)) {
            val allItemIds = listOf(
                R.id.action_technician, R.id.action_supervision_settings,
                R.id.action_dnd, R.id.action_auto_answer,
                R.id.action_dark_mode, R.id.action_connection
            )
            allItemIds.forEach { menu.findItem(it)?.isVisible = false }

            val optionsItem = menu.findItem(R.id.action_options)
            optionsItem?.isVisible = true
            val optionsIcon = ContextCompat.getDrawable(context, R.drawable.ic_options)
            optionsIcon?.setTint(primaryColor)
            optionsIcon?.setBounds(0, 0, iconSizePx, iconSizePx)
            optionsItem?.icon = optionsIcon
            return true
        }

        menu.findItem(R.id.action_options)?.isVisible = false

        // DND icon
        val dndItem = menu.findItem(R.id.action_dnd)
        val dndIcon = ContextCompat.getDrawable(
            context,
            if (doNotDisturbManager.isDoNotDisturbEnabled()) R.drawable.ic_notifications_off else R.drawable.ic_notifications
        )
        dndIcon?.setTint(primaryColor)
        dndIcon?.setBounds(0, 0, iconSizePx, iconSizePx)
        dndItem.icon = dndIcon

        // Auto-answer icon
        val autoItem = menu.findItem(R.id.action_auto_answer)
        val autoIcon = ContextCompat.getDrawable(
            context,
            if (app.isAutoAnswerEnabled()) R.drawable.ic_campaign else R.drawable.ic_campaign_off
        )
        autoIcon?.setTint(primaryColor)
        autoIcon?.setBounds(0, 0, iconSizePx, iconSizePx)
        autoItem.icon = autoIcon

        // Connection icon
        ConnectivityHelper.updateConnectivityIcon(context, app, menu.findItem(R.id.action_connection))

        // Technician mode icon
        val techItem = menu.findItem(R.id.action_technician)
        val supervisionSettingsItem = menu.findItem(R.id.action_supervision_settings)
        if (isTechnicianActive) {
            techItem.isVisible = true
            val techIcon = ContextCompat.getDrawable(context, R.drawable.ic_handyman)
            techIcon?.setTint(primaryColor)
            techIcon?.setBounds(0, 0, iconSizePx, iconSizePx)
            techItem.icon = techIcon

            supervisionSettingsItem?.isVisible = true
            val supervisionIcon = ContextCompat.getDrawable(context, R.drawable.settings_input_component_24px)
            supervisionIcon?.setTint(primaryColor)
            supervisionIcon?.setBounds(0, 0, iconSizePx, iconSizePx)
            supervisionSettingsItem?.icon = supervisionIcon
        } else {
            techItem.isVisible = false
            autoItem.isVisible = false
            supervisionSettingsItem?.isVisible = false
        }

        // Dark mode icon
        val darkModeItem = menu.findItem(R.id.action_dark_mode)
        val darkModeIcon = ContextCompat.getDrawable(
            context,
            if (isDarkMode) R.drawable.ic_light_mode else R.drawable.ic_dark_mode
        )
        darkModeIcon?.setTint(primaryColor)
        darkModeIcon?.setBounds(0, 0, iconSizePx, iconSizePx)
        darkModeItem.icon = darkModeIcon

        return true
    }

    fun showOptionsPopupMenu(
        context: Context,
        anchor: View,
        items: List<PopupItem>
    ) {
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(context, R.drawable.popup_menu_background)
        }

        val widthPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 240f, context.resources.displayMetrics
        ).toInt()
        var popup: PopupWindow? = null

        for (item in items) {
            val row = LayoutInflater.from(context).inflate(R.layout.item_popup_menu, container, false)
            row.findViewById<ImageView>(R.id.item_icon).setImageDrawable(
                ContextCompat.getDrawable(context, item.iconRes)?.also { it.setTint(item.tint) }
            )
            row.findViewById<TextView>(R.id.item_title).text = item.title
            row.setOnClickListener { popup?.dismiss(); item.action() }
            container.addView(row)
        }

        popup = PopupWindow(container, widthPx, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            elevation = 8f * context.resources.displayMetrics.density
            isOutsideTouchable = true
        }
        popup.showAsDropDown(anchor, anchor.width - widthPx, 0)
    }
}
