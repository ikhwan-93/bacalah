package app.bacalah.ui.theme

import android.provider.Settings
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

object Motion {
    val SpatialSpring: SpringSpec<Float> = spring(dampingRatio = 0.75f, stiffness = 380f)
    val PressSpring: SpringSpec<Float> = spring(dampingRatio = 0.85f, stiffness = 700f)
    val HandoffSpring: SpringSpec<Float> = spring(dampingRatio = 0.8f, stiffness = 220f)
    val EffectsTween: TweenSpec<Float> = tween(durationMillis = 150, easing = EaseOut)
    val EffectsOffsetTween: TweenSpec<IntOffset> = tween(durationMillis = 150, easing = EaseOut)
}

/**
 * Single reduced-motion switch shared by shell and screens. Provided by [app.bacalah.ui.BacalahApp]
 * from the OS animator duration scale; tests or previews can override [LocalReducedMotion] directly.
 */
val LocalReducedMotion = compositionLocalOf { false }

@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    }
}
