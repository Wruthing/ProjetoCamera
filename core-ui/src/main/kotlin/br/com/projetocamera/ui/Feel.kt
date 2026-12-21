package br.com.projetocamera.ui

import android.content.Context
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf

/** true when the system asks for reduced motion (animator duration scale 0), P4.3. */
val LocalReduceMotion = staticCompositionLocalOf { false }

/** Haptic level chosen in Mais (P4.3/P4.5): 0 off, 1 light, 2 normal. */
val LocalHapticLevel = compositionLocalOf { 2 }

object Feel {
    /** Settings.Global.ANIMATOR_DURATION_SCALE == 0 (Developer options or Accessibility "Remove animations"). */
    fun reduceMotion(ctx: Context): Boolean =
        runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)

    /** One haptic tick respecting the owner's level. */
    fun tick(view: View, level: Int, strong: Boolean = false) {
        if (level <= 0) return
        val c = if (strong && level >= 2) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK
        view.performHapticFeedback(c)
    }
}

/** A spring, or an instant change when motion is reduced. */
@Composable
fun <T> motionSpec(): AnimationSpec<T> = if (LocalReduceMotion.current) snap() else spring()
