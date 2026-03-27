package era.utils

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.LayoutInflater
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import era.R

/**
 * Utility class for displaying centralized custom toasts.
 * Supports error (red background) and success (green background) variants using a shared layout.
 * All toasts are positioned at the top-center with a fixed offset.
 *
 * Responsibilities:
 * - Inflates and configures custom toast layout dynamically.
 * - Applies theme-appropriate colors and gravity.
 * - Ensures short duration and main-thread safety (call from UI thread).
 */
object ToastUtils {

    /**
     * Shows a custom error toast with red background and white text.
     *
     * @param context Context the application context for inflation and display
     * @param message String the error message to display
     * @return Unit (void, displays the toast immediately)
     */
    fun showError(context: Context, message: String) {
        showCustomToast(context, message, isError = true)
    }

    /**
     * Shows a custom success toast with green background and black text.
     *
     * @param context Context the application context for inflation and display
     * @param message String the success message to display
     * @return Unit (void, displays the toast immediately)
     */
    fun showSuccess(context: Context, message: String) {
        showCustomToast(context, message, isError = false)
    }

    /**
     * Internal method to inflate and show the custom toast.
     * Handles layout inflation, text setting, background color, and positioning.
     *
     * @param context Context the application context
     * @param message String the message to display
     * @param isError Boolean true for error styling (red bg, white text), false for success (green bg, black text)
     * @return Unit (void)
     */
    private fun showCustomToast(context: Context, message: String, isError: Boolean) {
        val inflater = LayoutInflater.from(context)
        val layout = inflater.inflate(R.layout.custom_toast, null)
        val textView = layout.findViewById<TextView>(R.id.custom_toast_message)
        textView.text = message

        // Apply background color based on type
        val colorResId = if (isError) R.color.red else R.color.side_menu
        val resolvedColor = ContextCompat.getColor(context, colorResId)
        layout.setBackgroundColor(resolvedColor)

        // Set text color for contrast
        textView.setTextColor(Color.WHITE)

        val toast = Toast(context)
        toast.duration = Toast.LENGTH_SHORT
        toast.view = layout

        // Position
        toast.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, 30)

        toast.show()
    }
}