package io.github.nongfsq.isola.feature.licences

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nongfsq.isola.feature.inLightAndDark
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** S9 Licences (addendum G9) in each state, light and dark at 360 dp. Fictional libraries. */
@RunWith(AndroidJUnit4::class)
class LicencesScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun licencesLoading() {
        compose.inLightAndDark({ LicencesContent(LicencesUi.Loading, onBack = {}) }) {
            compose.onNodeWithText("Licences").assertExists()
            compose.onNodeWithText("Loading…").assertExists()
        }
    }

    @Test
    fun licencesListEachDependencyThenEachTextOnce() {
        var back = 0
        val ui =
            LicencesUi.Ready(
                listOf(
                    LicenceGroup("androidx.example", "Apache-2.0", listOf("widgets 1.2.0", "widgets-ktx 1.2.0")),
                    LicenceGroup("com.example.lib", "Apache-2.0", listOf("core 6.0.0")),
                ),
                mapOf("Apache-2.0" to "Example licence terms."),
            )
        compose.inLightAndDark({ LicencesContent(ui, onBack = { back++ }) }) {
            compose.onNodeWithText("androidx.example").assertExists()
            compose.onNodeWithText("widgets 1.2.0\nwidgets-ktx 1.2.0").assertExists()
            compose.onNodeWithText("com.example.lib").assertExists()
            compose.onNodeWithText("Licence texts").assertExists()
            compose.onNodeWithText("Example licence terms.").assertExists()
            // Two groups name the licence, and its text has it as a title once.
            compose
                .onAllNodesWithText("Apache License 2.0")
                .fetchSemanticsNodes()
                .size
                .let { assertEquals(3, it) }
        }
        compose.onNode(hasClickAction() and hasContentDescription("Back")).performClick()
        assertEquals(1, back)
    }
}
