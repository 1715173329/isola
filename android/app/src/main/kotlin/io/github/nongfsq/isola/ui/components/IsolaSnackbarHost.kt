package io.github.nongfsq.isola.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.ui.theme.IsolaMotion
import io.github.nongfsq.isola.ui.theme.IsolaTheme
import kotlinx.coroutines.delay

/** One snackbar: a message and at most one action (**Undo** or **Retry**). */
data class SnackbarMessage(
    val text: String,
    val action: String? = null,
    val onAction: (() -> Unit)? = null,
    /** A new id for every show, so the same text shown twice restarts its timer. */
    val id: Long = nextId(),
) {
    private companion object {
        private var counter = 0L

        @Synchronized
        fun nextId(): Long = ++counter
    }
}

/** The one snackbar on screen. A new message replaces the current one (addendum F5). */
@Stable
class IsolaSnackbarState {
    var current: SnackbarMessage? by mutableStateOf(null)
        private set

    fun show(message: SnackbarMessage) {
        current = message
    }

    /** Hides [id] if it is still the one showing. */
    fun dismiss(id: Long) {
        if (current?.id == id) current = null
    }
}

/**
 * The app's one snackbar state, for a screen's own notices that aren't rule changes (a
 * locked folder's reason, NA3.b). [io.github.nongfsq.isola.ui.IsolaApp] provides it; null
 * outside it, as in a screen test, where the notice is simply not shown.
 */
val LocalIsolaSnackbar = staticCompositionLocalOf<IsolaSnackbarState?> { null }

/**
 * How long a snackbar stays before accessibility asks for more (addendum B6, F5). 10 s since
 * the Pixel 7 sitting (owner: "延长到约 10 秒"): 5 s was too short to reach Undo.
 */
const val SNACKBAR_MILLIS: Long = 10_000

/**
 * Isola's snackbar host (addendum B6, F5): an M3 [Snackbar] that stays 5 s, or longer when
 * accessibility services ask for it, and stays while a finger is on it. It rises 16 dp and
 * fades in, and fades out; under reduced motion it appears in place. The action runs once
 * and closes the snackbar.
 */
@Composable
fun IsolaSnackbarHost(
    state: IsolaSnackbarState,
    modifier: Modifier = Modifier,
) {
    val reduced = IsolaTheme.reducedMotion
    val accessibility = LocalAccessibilityManager.current
    val rise = with(LocalDensity.current) { 16.dp.roundToPx() }
    var held by remember { mutableStateOf(false) }
    val message = state.current
    LaunchedEffect(message?.id, held) {
        val shown = message ?: return@LaunchedEffect
        if (held) return@LaunchedEffect
        val timeout =
            accessibility?.calculateRecommendedTimeoutMillis(
                SNACKBAR_MILLIS,
                containsIcons = false,
                containsText = true,
                containsControls = shown.action != null,
            ) ?: SNACKBAR_MILLIS
        delay(timeout)
        state.dismiss(shown.id)
    }
    // Keeps the last message drawn while it fades out.
    var last by remember { mutableStateOf<SnackbarMessage?>(null) }
    if (message != null) last = message
    AnimatedVisibility(
        visible = message != null,
        // Under reduced motion it appears and goes in place (addendum I3).
        enter =
            if (reduced) {
                EnterTransition.None
            } else {
                fadeIn(IsolaMotion.enter()) +
                    slideInVertically(IsolaMotion.enter()) { rise }
            },
        exit = if (reduced) ExitTransition.None else fadeOut(IsolaMotion.exit()),
        modifier = modifier,
    ) {
        val shown = last ?: return@AnimatedVisibility
        Snackbar(
            modifier =
                Modifier
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .pointerInput(shown.id) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            held = true
                            waitForUpOrCancellation(PointerEventPass.Initial)
                            held = false
                        }
                    },
            action =
                shown.action?.let { label ->
                    {
                        TextButton(onClick = {
                            state.dismiss(shown.id)
                            shown.onAction?.invoke()
                        }) { Text(label, color = MaterialTheme.colorScheme.inversePrimary) }
                    }
                },
        ) { Text(shown.text, maxLines = 2) }
    }
}
