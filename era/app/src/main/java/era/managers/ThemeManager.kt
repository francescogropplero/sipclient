package era.managers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import era.utils.AppConstants

object ThemeManager {

    private var transitionScreenshot: Bitmap? = null

    fun isDarkModeEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(AppConstants.MAIN_SETTINGS, Context.MODE_PRIVATE)
        return prefs.getBoolean(AppConstants.DARK_MODE_ENABLED, false)
    }

    /**
     * Toggles dark/light mode, captures a screenshot for crossfade, and recreates via AppCompatDelegate.
     */
    fun toggleDarkMode(context: Context, rootView: View) {
        val prefs = context.getSharedPreferences(AppConstants.MAIN_SETTINGS, Context.MODE_PRIVATE)
        val newValue = !isDarkModeEnabled(context)
        prefs.edit { putBoolean(AppConstants.DARK_MODE_ENABLED, newValue) }

        // Capture current screen for smooth crossfade
        try {
            val bitmap = Bitmap.createBitmap(rootView.width, rootView.height, Bitmap.Config.ARGB_8888)
            rootView.draw(Canvas(bitmap))
            transitionScreenshot = bitmap
        } catch (e: Exception) {
            Log.w("ThemeManager", "Could not capture screenshot for theme transition", e)
        }

        AppCompatDelegate.setDefaultNightMode(
            if (newValue) AppCompatDelegate.MODE_NIGHT_YES
            else AppCompatDelegate.MODE_NIGHT_NO
        )
    }

    /**
     * If a screenshot was captured before theme switch, overlays it and fades out for smooth crossfade.
     * Call this in onCreate after setContentView.
     */
    fun applyTransitionOverlay(decorView: ViewGroup, context: Context) {
        val screenshot = transitionScreenshot ?: return
        val overlay = ImageView(context).apply {
            setImageBitmap(screenshot)
            scaleType = ImageView.ScaleType.FIT_XY
        }
        decorView.addView(overlay, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        overlay.animate()
            .alpha(0f)
            .setDuration(400)
            .withEndAction {
                decorView.removeView(overlay)
                transitionScreenshot?.recycle()
                transitionScreenshot = null
            }
            .start()
    }
}
