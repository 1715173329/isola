package io.github.nongfsq.isola.feature.server

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nongfsq.isola.feature.inLightAndDark
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Roadmap S4: the engine runs without a rule file; light and dark at 360 dp. */
@RunWith(AndroidJUnit4::class)
class NoRuleFileTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun noRuleFileOffersToCreateOne() {
        var creates = 0
        compose.inLightAndDark({ NoRuleFileContent(creating = false, onCreate = { creates++ }) }) {
            compose.onNodeWithText("No rule file yet").assertExists()
            compose.onNodeWithText("Isola Engine is ready. Create a rule file to start isolating apps.").assertExists()
            compose.onNodeWithText("Storage Isolation not found").assertDoesNotExist()
        }
        compose.onNodeWithText("Create rule file").performClick()
        assertEquals(1, creates)
    }

    @Test
    fun creatingTheRuleFileDisablesTheButton() {
        compose.inLightAndDark({ NoRuleFileContent(creating = true, onCreate = {}) }) {
            compose.onNode(hasText("Create rule file") and hasClickAction()).assertIsNotEnabled()
        }
    }
}
