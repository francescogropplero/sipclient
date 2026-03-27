package era.managers

import android.app.Activity
import android.content.Context
import java.time.LocalTime

object BrightnessManager {

    fun setScreenBrightness(activity: Activity, brightness: Float) {
        val lp = activity.window.attributes
        lp.screenBrightness = brightness.coerceIn(0.2f, 1.0f)
        activity.window.attributes = lp
    }

    fun restoreBrightness(activity: Activity) {
        val checkPrefs = activity.getSharedPreferences("checkbox_prefs", Context.MODE_PRIVATE)
        val sliderPrefs = activity.getSharedPreferences("slider_prefs", Context.MODE_PRIVATE)

        val brightness = if (checkPrefs.getBoolean("check_auto", false)) {
            val now = LocalTime.now()
            val isDaytime = now.isAfter(LocalTime.of(7, 0))
                    && now.isBefore(LocalTime.of(19, 0))
            if (isDaytime) {
                sliderPrefs.getFloat("day_brightness_slider", 80f)
            } else {
                sliderPrefs.getFloat("night_brightness_slider", 30f)
            }
        } else {
            sliderPrefs.getFloat("slider_position", 50f)
        }

        setScreenBrightness(activity, brightness / 100f)
    }
}
