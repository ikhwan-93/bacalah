package app.bacalah.ui.theme

import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

object Motion {
    val SpatialSpring: SpringSpec<Float> = spring(dampingRatio = 0.75f, stiffness = 380f)
    val PressSpring: SpringSpec<Float> = spring(dampingRatio = 0.85f, stiffness = 700f)
    val HandoffSpring: SpringSpec<Float> = spring(dampingRatio = 0.8f, stiffness = 220f)
    val EffectsTween: TweenSpec<Float> = tween(durationMillis = 150, easing = EaseOut)
}
