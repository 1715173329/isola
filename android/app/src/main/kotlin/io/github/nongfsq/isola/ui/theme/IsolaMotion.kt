package io.github.nongfsq.isola.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The motion tokens (addendum I1), in one place so they can be checked against the
 * pinned Material 3 motion scheme and changed once. Every spec here can be interrupted
 * and retargets from where it is.
 *
 * Under reduced motion (I3) use the `*For(reduced)` forms, or no transition at all:
 * nothing moves through space, colours and opacity change at once, infinite animations stop.
 */
object IsolaMotion {
    private const val EFFECT_MILLIS = 150
    private const val ENTER_MILLIS = 220
    private const val EXIT_MILLIS = 90
    private const val SHIMMER_MILLIS = 1600

    val Standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    private val EaseInOut = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

    /** How long *Applied* stays before the pill hides (addendum F2). */
    const val APPLIED_HOLD_MILLIS: Long = 2_200

    /** Colour and opacity. */
    fun <T> effect(): FiniteAnimationSpec<T> = tween(EFFECT_MILLIS, easing = Standard)

    /** The switch knob's position and size: settles in about 200 ms with about 5 % overshoot. */
    fun <T> knob(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.7f, stiffness = 800f)

    /** Indicators, list placement, banner height, pill width. */
    fun <T> spatial(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.9f, stiffness = 700f)

    /** Screens and the snackbar coming in. */
    fun <T> enter(): FiniteAnimationSpec<T> = tween(ENTER_MILLIS, easing = EmphasizedDecelerate)

    /** Screens and the snackbar going out. */
    fun <T> exit(): FiniteAnimationSpec<T> = tween(EXIT_MILLIS, easing = EmphasizedAccelerate)

    /** The skeleton shimmer. */
    fun <T> shimmer(): InfiniteRepeatableSpec<T> =
        infiniteRepeatable(tween(SHIMMER_MILLIS, easing = EaseInOut), repeatMode = RepeatMode.Reverse)

    fun <T> effectFor(reduced: Boolean): FiniteAnimationSpec<T> = if (reduced) snap() else effect()

    fun <T> knobFor(reduced: Boolean): FiniteAnimationSpec<T> = if (reduced) snap() else knob()

    fun <T> spatialFor(reduced: Boolean): FiniteAnimationSpec<T> = if (reduced) snap() else spatial()
}

/**
 * True when the system's *Remove animations* is on (`ANIMATOR_DURATION_SCALE` = 0).
 * `MainActivity` reads it at start and on every resume (addendum I3).
 */
val LocalReducedMotion = staticCompositionLocalOf { false }
