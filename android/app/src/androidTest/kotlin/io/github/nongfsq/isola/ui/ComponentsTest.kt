package io.github.nongfsq.isola.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nongfsq.isola.ui.components.IsolationSwitch
import io.github.nongfsq.isola.ui.components.IsolationSwitchSize
import io.github.nongfsq.isola.ui.components.PillState
import io.github.nongfsq.isola.ui.components.StatusPill
import io.github.nongfsq.isola.ui.theme.IsolaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The shared components NA3 builds on (addendum F1, F2, C1). Runs on a device or the AVD. */
@RunWith(AndroidJUnit4::class)
class ComponentsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun isolationSwitchIsASwitchNamedForTheAppAndFlipsOnTap() {
        compose.setContent {
            IsolaTheme(dynamic = false) {
                var on by remember { mutableStateOf(false) }
                IsolationSwitch(checked = on, onCheckedChange = { on = it }, label = "Isolate Reader")
            }
        }
        compose
            .onNodeWithContentDescription("Isolate Reader")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertIsOff()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
            .assertIsOn()
    }

    @Test
    fun pageSizeSwitchKeepsA48dpTarget() {
        compose.setContent {
            IsolaTheme(dynamic = false) {
                IsolationSwitch(true, {}, "Isolate Reader", size = IsolationSwitchSize.Page)
            }
        }
        compose.onNodeWithContentDescription("Isolate Reader").assertIsOn().assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun pillShowsItsStateAndNamesTheBackendForTalkBack() {
        compose.setContent { IsolaTheme(dynamic = false) { StatusPill(PillState.Applying, "Engine", onClick = null) } }
        compose.onNodeWithText("Applying").assertExists()
        compose.onNodeWithContentDescription("Engine: Applying").assertExists()
    }

    @Test
    fun tealFallbackAppliesWithoutDynamicColour() {
        var primary = Color.Unspecified
        var page = Color.Unspecified
        compose.setContent {
            IsolaTheme(dark = false, dynamic = false) {
                primary = MaterialTheme.colorScheme.primary
                page = IsolaTheme.colors.page
            }
        }
        compose.waitForIdle()
        assertEquals(Color(0xFF00696B), primary)
        assertEquals(Color(0xFFF0F4F3), page)
    }
}
