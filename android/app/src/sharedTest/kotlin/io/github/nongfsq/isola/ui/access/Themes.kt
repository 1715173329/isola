package io.github.nongfsq.isola.ui.access

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/**
 * Draws a screen at 360 dp in the teal scheme, light then dark (NA3 done-when: every state
 * renders in both themes at 360 dp), and runs [check] once in each.
 */
fun ComposeContentTestRule.inBothThemes(
    content: @Composable () -> Unit,
    check: (dark: Boolean) -> Unit,
) {
    var dark by mutableStateOf(false)
    setContent {
        IsolaTheme(dark = dark, dynamic = false) {
            Box(Modifier.requiredWidth(NARROW).fillMaxHeight()) { content() }
        }
    }
    check(false)
    dark = true
    waitForIdle()
    check(true)
}

/** The narrowest width the design supports (addendum E). */
val NARROW = 360.dp

/**
 * Asserts that the text [text] is on screen, scrolling the page to it first where it can (on
 * the AVD a long S3 is taller than the screen; on the host the screen is tall enough).
 */
fun ComposeContentTestRule.shows(text: String) {
    val node = onNodeWithText(text)
    try {
        node.performScrollTo()
    } catch (_: AssertionError) {
        // Not inside a scrolling container (the top bar, a sheet): it must show as it is.
    }
    node.assertIsDisplayed()
}
