package io.github.nongfsq.isola.feature.settings

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nongfsq.isola.feature.backup.BackupsUi
import io.github.nongfsq.isola.feature.inLightAndDark
import io.github.nongfsq.isola.feature.server.ServerActions
import io.github.nongfsq.isola.feature.server.ServerSheetContent
import io.github.nongfsq.isola.feature.server.ServerUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** S7's Settings rows and Licences row (addendum G7 items 3 and 6), light and dark at 360 dp. */
@RunWith(AndroidJUnit4::class)
class SettingsScreensTest {
    @get:Rule val compose = createComposeRule()

    private fun row(title: String) = compose.onNode(isToggleable() and hasText(title))

    @Test
    fun everySwitchOn() {
        val ui = SettingsUi(notify = true, showSystemApps = true, restartApps = true)
        compose.inLightAndDark({ SettingsSection(ui, SettingsActions()) }) {
            compose.onNodeWithText("Settings").assertExists()
            row("Ask about new apps").assertIsOn().assertIsEnabled()
            row("Show system apps").assertIsOn()
            row("Restart apps after a change").assertIsOn()
            compose.onNodeWithText("Notifications are off for Isola").assertDoesNotExist()
        }
    }

    @Test
    fun everySwitchOffAndEachRowTogglesAsAWhole() {
        val calls = mutableListOf<String>()
        val ui = SettingsUi(notify = false, showSystemApps = false, restartApps = false)
        val actions =
            SettingsActions(
                onNotify = { calls += "notify $it" },
                onShowSystemApps = { calls += "system $it" },
                onRestartApps = { calls += "restart $it" },
            )
        compose.inLightAndDark({ SettingsSection(ui, actions) }) {
            row("Ask about new apps").assertIsOff()
            row("Show system apps").assertIsOff()
            row("Restart apps after a change").assertIsOff()
        }
        row("Ask about new apps").performClick()
        row("Show system apps").performClick()
        row("Restart apps after a change").performClick()
        assertEquals(listOf("notify true", "system true", "restart true"), calls)
    }

    @Test
    fun notificationsBlockedShowsTheLineAndSettings() {
        var opened = 0
        val ui = SettingsUi(notify = true, notificationsBlocked = true, showSystemApps = false, restartApps = true)
        compose.inLightAndDark({ SettingsSection(ui, SettingsActions(onNotificationSettings = { opened++ })) }) {
            compose.onNodeWithText("Notifications are off for Isola").assertExists()
            compose.onNode(hasText("Settings") and hasClickAction()).assertExists()
        }
        compose.onNode(hasText("Settings") and hasClickAction()).performClick()
        assertEquals(1, opened)
    }

    @Test
    fun blockedNotificationsSayNothingWhileTheSettingIsOff() {
        val ui = SettingsUi(notify = false, notificationsBlocked = true, showSystemApps = false, restartApps = true)
        compose.inLightAndDark({ SettingsSection(ui, SettingsActions()) }) {
            compose.onNodeWithText("Notifications are off for Isola").assertDoesNotExist()
        }
    }

    @Test
    fun notYetReadOrBusySwitchesWait() {
        compose.inLightAndDark({ SettingsSection(SettingsUi(notify = null), SettingsActions()) }) {
            row("Ask about new apps").assertIsNotEnabled()
            row("Show system apps").assertIsNotEnabled()
            row("Restart apps after a change").assertIsNotEnabled()
        }
    }

    @Test
    fun aRunningNotifyCallDisablesItsSwitch() {
        val ui = SettingsUi(notify = true, notifyBusy = true, showSystemApps = false, restartApps = false)
        compose.inLightAndDark({ SettingsSection(ui, SettingsActions()) }) {
            row("Ask about new apps").assertIsOn().assertIsNotEnabled()
            row("Show system apps").assertIsEnabled()
        }
    }

    @Test
    fun theSheetPutsSettingsBeforeBackupsAndLicencesLast() {
        var licences = 0
        val ui = ServerUi(false, null, null, false, BackupsUi.Rows(emptyList()))
        val settings = SettingsUi(notify = false, showSystemApps = false, restartApps = true)
        compose.inLightAndDark(
            {
                ServerSheetContent(
                    ui,
                    ServerActions(onOpenLicences = { licences++ }),
                    settings = { SettingsSection(settings, SettingsActions()) },
                )
            },
        ) {
            val top = { text: String ->
                compose
                    .onNodeWithText(text)
                    .fetchSemanticsNode()
                    .boundsInRoot.top
            }
            assertTrue(top("Settings") < top("Backups"))
            assertTrue(top("Copy diagnostics") < top("Licences"))
        }
        compose.onNode(hasText("Licences") and hasClickAction()).performClick()
        assertEquals(1, licences)
    }

    @Test
    fun withoutALicencesActionTheRowIsLeftOut() {
        val ui = ServerUi(false, null, null, false, BackupsUi.Rows(emptyList()))
        compose.inLightAndDark({ ServerSheetContent(ui, ServerActions()) }) {
            compose.onNodeWithText("Licences").assertDoesNotExist()
        }
    }
}
