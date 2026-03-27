package era.utils

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator

object AnimationUtils {

    private const val DEFAULT_DURATION = 550L
    private const val DEFAULT_TRANSLATE_DP = 40f

    /**
     * Fade-up animation: element slides up from below into its final position.
     */
    fun fadeUp(
        view: View,
        delay: Long = 0,
        duration: Long = DEFAULT_DURATION,
        translateDp: Float = DEFAULT_TRANSLATE_DP
    ) {
        val density = view.resources.displayMetrics.density
        view.alpha = 0f
        view.translationY = translateDp * density
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(duration)
            .setStartDelay(delay)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    /**
     * Fade-down animation: element slides down from above into its final position.
     */
    fun fadeDown(
        view: View,
        delay: Long = 0,
        duration: Long = DEFAULT_DURATION,
        translateDp: Float = DEFAULT_TRANSLATE_DP
    ) {
        val density = view.resources.displayMetrics.density
        view.alpha = 0f
        view.translationY = -translateDp * density
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(duration)
            .setStartDelay(delay)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    /**
     * Simple fade-in animation.
     */
    fun fadeIn(
        view: View,
        delay: Long = 0,
        duration: Long = 400L
    ) {
        view.alpha = 0f
        view.visibility = View.VISIBLE
        view.animate()
            .alpha(1f)
            .setDuration(duration)
            .setStartDelay(delay)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    /**
     * Gentle pulse animation for a ringing phone icon.
     * Scales up and down in a loop with a slight rotation wobble.
     * Returns the AnimatorSet so it can be cancelled when the state changes.
     */
    fun pulseRing(view: View): AnimatorSet {
        view.visibility = View.VISIBLE
        view.alpha = 1f

        val scaleX = ObjectAnimator.ofFloat(view, "scaleX", 1f, 1.18f, 1f).apply {
            duration = 1600
            repeatCount = ValueAnimator.INFINITE
            interpolator = DecelerateInterpolator()
        }
        val scaleY = ObjectAnimator.ofFloat(view, "scaleY", 1f, 1.18f, 1f).apply {
            duration = 1600
            repeatCount = ValueAnimator.INFINITE
            interpolator = DecelerateInterpolator()
        }
        val alpha = ObjectAnimator.ofFloat(view, "alpha", 1f, 0.5f, 1f).apply {
            duration = 1600
            repeatCount = ValueAnimator.INFINITE
            interpolator = DecelerateInterpolator()
        }

        return AnimatorSet().apply {
            playTogether(scaleX, scaleY, alpha)
            start()
        }
    }

    /**
     * Gentle breathing pulse for outgoing call state (no wobble).
     * Returns the AnimatorSet so it can be cancelled.
     */
    fun breathe(view: View): AnimatorSet {
        view.visibility = View.VISIBLE
        view.alpha = 1f

        val scaleX = ObjectAnimator.ofFloat(view, "scaleX", 1f, 1.1f, 1f).apply {
            duration = 1800
            repeatCount = ValueAnimator.INFINITE
            interpolator = DecelerateInterpolator()
        }
        val scaleY = ObjectAnimator.ofFloat(view, "scaleY", 1f, 1.1f, 1f).apply {
            duration = 1800
            repeatCount = ValueAnimator.INFINITE
            interpolator = DecelerateInterpolator()
        }
        val alpha = ObjectAnimator.ofFloat(view, "alpha", 1f, 0.6f, 1f).apply {
            duration = 1800
            repeatCount = ValueAnimator.INFINITE
            interpolator = DecelerateInterpolator()
        }

        return AnimatorSet().apply {
            playTogether(scaleX, scaleY, alpha)
            start()
        }
    }

    /**
     * Scale-in with overshoot — used for end-state icon entrance.
     */
    fun scaleIn(
        view: View,
        delay: Long = 0,
        duration: Long = 500L
    ) {
        view.scaleX = 0f
        view.scaleY = 0f
        view.alpha = 0f
        view.visibility = View.VISIBLE
        view.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(duration)
            .setStartDelay(delay)
            .setInterpolator(OvershootInterpolator(1.5f))
            .start()
    }
}
