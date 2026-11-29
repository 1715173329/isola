package io.github.nongfsq.isola.ui.access

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nongfsq.isola.core.access.FilterNote
import io.github.nongfsq.isola.core.access.ProviderMode
import io.github.nongfsq.isola.core.access.ProvidersSupport
import io.github.nongfsq.isola.core.apps.StorageKind
import io.github.nongfsq.isola.core.sirm.BackendCondition
import io.github.nongfsq.isola.feature.app.AppPageActions
import io.github.nongfsq.isola.feature.app.AppPageContent
import io.github.nongfsq.isola.feature.app.AppPageUi
import io.github.nongfsq.isola.feature.app.LiveLine
import io.github.nongfsq.isola.feature.app.PageStatus
import io.github.nongfsq.isola.feature.app.PageWarning
import io.github.nongfsq.isola.ui.components.PillState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** S2 in each state of addendum G2, light and dark at 360 dp. Every app is fictional. */
@RunWith(AndroidJUnit4::class)
class AppPageScreenTest {
    @get:Rule val compose = createComposeRule()

    private val chat =
        AppPageUi(
            pkg = "com.example.chat",
            name = "Chat",
            ruleLabel = "Chat",
            installed = true,
            permission = StorageKind.READ_WRITE,
            targetSdk = 34,
        )

    private val on = chat.copy(isolated = true, sees = "Photos + Books", exports = listOf("Download/Chat"))

    @Test
    fun offShowsTheHeaderTheLabelAndNoAccessGroup() {
        compose.inBothThemes({ AppPageContent(chat, AppPageActions()) }) {
            compose.shows("Not isolated")
            compose.shows("Read & write · API 34")
            compose.shows("com.example.chat")
            compose.onNodeWithContentDescription("Isolate Chat").assertIsOff()
            compose.onNodeWithText("Access").assertDoesNotExist()
        }
    }

    @Test
    fun onShowsTheAccessRowsWithTheirValues() {
        var opened = 0
        compose.inBothThemes({ AppPageContent(on, AppPageActions(onOpenFolders = { opened++ })) }) {
            compose.shows("Isolated")
            compose.onNodeWithContentDescription("Isolate Chat").assertIsOn()
            compose.shows("Photos + Books")
            compose.shows("1 · Download/Chat")
            compose.shows("Default")
        }
        compose.onNodeWithText("Shared folders").performClick()
        assertEquals(1, opened)
        // S5 isn't wired on this branch: the row shows its value but opens nothing.
        compose.onNode(hasText("Exports")).assertHasNoClickAction()
    }

    @Test
    fun theStatusLineReadsEachMountCheckResult() {
        var ui by mutableStateOf(on.copy(live = LiveLine.Checking))
        compose.inBothThemes({ AppPageContent(ui, AppPageActions()) }) {
            val lines =
                listOf(
                    LiveLine.Checking to "Checking…",
                    LiveLine.Failed to "Couldn’t check",
                    LiveLine.NextStart to "Applies on next start",
                    LiveLine.Active(3) to "Active in 3 processes",
                    LiveLine.Active(1) to "Active in 1 process",
                    LiveLine.Unisolated to "Running unisolated · restart the app",
                )
            for ((line, text) in lines) {
                ui = on.copy(live = line)
                compose.waitForIdle()
                compose.onNodeWithText(text).assertIsDisplayed()
            }
        }
    }

    @Test
    fun warningsAndSharedUidMembers() {
        val ui =
            chat.copy(
                permission = StorageKind.NONE,
                warnings = listOf(PageWarning.NO_PERMISSION, PageWarning.CORE_SYSTEM_APP),
                members = listOf("Chat", "Chat Lite"),
            )
        compose.inBothThemes({ AppPageContent(ui, AppPageActions()) }) {
            compose.shows("Has no storage permission.")
            compose.shows("Core system app")
            compose.shows("Covers Chat and Chat Lite")
            compose.shows("No storage access · API 34")
        }
    }

    @Test
    fun atMostTwoBannersBackendFirst() {
        val ui =
            chat.copy(
                warnings = listOf(PageWarning.CORE_SYSTEM_APP),
                status =
                    PageStatus(
                        pill = PillState.Stopped,
                        engine = true,
                        changedElsewhere = true,
                        backend = BackendCondition.STOPPED,
                    ),
            )
        compose.inBothThemes({ AppPageContent(ui, AppPageActions()) }) {
            compose.shows("Rules changed elsewhere")
            compose.shows("Engine stopped")
            compose.onNodeWithText("Core system app").assertDoesNotExist()
            compose.onNodeWithContentDescription("Engine: Stopped").assertIsDisplayed()
        }
    }

    @Test
    fun notInstalledExplainsTheSwitchAndHidesAccess() {
        val ui =
            AppPageUi("com.example.gone", "com.example.gone", "com.example.gone", installed = false, isolated = true)
        compose.inBothThemes({ AppPageContent(ui, AppPageActions()) }) {
            compose.shows("This app isn't installed. Turn its switch off to remove the rule.")
            compose.onNodeWithText("Access").assertDoesNotExist()
        }
    }

    @Test
    fun theProvidersSheetPicksByFillAndApplies() {
        var picked: ProviderMode? = null
        val ui = on.copy(providers = ProviderMode.SHARED)
        compose.inBothThemes({ AppPageContent(ui, AppPageActions(onProviders = { picked = it })) }) {
            compose.shows("Shared")
        }
        compose.onNodeWithText("System providers").performClick()
        compose.shows("Media Storage and Downloads see the real files")
        compose.shows("Follow Storage Isolation")
        compose.onNode(hasText("Shared") and isSelected()).assertIsSelected()
        compose.onNodeWithText("They see this app’s private storage").performClick()
        assertEquals(ProviderMode.ISOLATED, picked)
    }

    @Test
    fun theEngineUsesItsWordingOrSaysNotAvailable() {
        var ui by mutableStateOf(on.copy(providersSupport = ProvidersSupport.NOT_AVAILABLE))
        compose.inBothThemes({ AppPageContent(ui, AppPageActions()) }) {
            compose.shows("Not available with Isola Engine yet")
        }
        compose.onNode(hasText("System providers")).assertHasNoClickAction()
        ui = on.copy(providersSupport = ProvidersSupport.ENGINE)
        compose.waitForIdle()
        compose.onNode(hasText("System providers")).assertHasClickAction()
        ui =
            on.copy(
                providersSupport = ProvidersSupport.ENGINE,
                providers = ProviderMode.ISOLATED,
                providersNote = FilterNote.NEXT_START,
            )
        compose.waitForIdle()
        compose.shows("Isolated · Applies after a reboot")
        compose.onNode(hasText("System providers")).performClick()
        compose.shows("They see only this app’s files and allowed folders")
        compose.shows("Follow Isola Engine")
    }
}
