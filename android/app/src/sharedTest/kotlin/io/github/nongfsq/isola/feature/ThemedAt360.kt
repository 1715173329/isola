package io.github.nongfsq.isola.feature

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/**
 * Sets [content] at 360 dp (addendum E1) in the teal theme, runs [check] in light, then again
 * in dark (NA3 done-when: every design state renders in light and dark at 360 dp).
 */
fun ComposeContentTestRule.inLightAndDark(
    content: @Composable () -> Unit,
    check: () -> Unit,
) {
    val dark = mutableStateOf(false)
    setContent { IsolaTheme(dark = dark.value, dynamic = false) { Box(Modifier.width(360.dp)) { content() } } }
    check()
    dark.value = true
    waitForIdle()
    check()
}
