package io.github.nongfsq.isola.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nongfsq.isola.core.apps.AppList
import io.github.nongfsq.isola.core.apps.AppRow
import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.apps.StorageGrant
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.core.sirm.BackendCondition
import io.github.nongfsq.isola.feature.list.FilterItems
import io.github.nongfsq.isola.feature.list.ListActions
import io.github.nongfsq.isola.feature.list.ListContent
import io.github.nongfsq.isola.feature.list.ListContentScreen
import io.github.nongfsq.isola.feature.list.ListModels
import io.github.nongfsq.isola.feature.list.ListOptions
import io.github.nongfsq.isola.feature.list.ListUi
import io.github.nongfsq.isola.feature.list.SortOrder
import io.github.nongfsq.isola.ui.components.PillState
import io.github.nongfsq.isola.ui.theme.IsolaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** S1 from a fixed [ListUi] (addendum G1). Every app is fictional. */
@RunWith(AndroidJUnit4::class)
class ListScreenTest {
    @get:Rule val compose = createComposeRule()

    private val apps =
        listOf(
            InstalledApp(
                "com.example.reader",
                "Reader",
                10_100,
                null,
                false,
                34,
                setOf(StorageGrant.READ, StorageGrant.WRITE),
                1,
                2,
            ),
            InstalledApp("com.example.notes", "Notes", 10_101, null, false, 34, emptySet(), 1, 2),
        )

    private val file =
        RuleFile.parse(
            (
                "{\"packages\":[{\"mount_dirs\":{\"flags\":0},\"package_name\":\"com.example.reader\"," +
                    "\"enabled\":true,\"user_id\":0}],\"mount_dirs_templates\":[]}"
            ).toByteArray(),
        )

    private fun ui(
        query: String = "",
        rulesFile: RuleFile = file,
        options: ListOptions = ListOptions(),
        fresh: Set<String> = emptySet(),
    ): ListUi {
        val rows = AppList.rows(apps, rulesFile, showSystem = true)
        val settled = ListModels.settle(rows, fresh)
        return ListUi(
            ListContent.Rows(ListModels.build(rows, settled, query, options), settled),
            pill = null,
            query = query,
            options = options,
        )
    }

    @Test
    fun pendingEngineShowsTheRebootBanner() {
        compose.setContent {
            IsolaTheme(
                dynamic = false,
            ) { ListContentScreen(ui().copy(engine = true, enginePending = true), ListActions()) }
        }
        compose.onNodeWithText("Engine turns off at reboot").assertExists()
        compose.onNodeWithText("Isolation applies until then.").assertExists()
    }

    @Test
    fun storageIsolationNextToTheEngineShowsTheUseOneBanner() {
        var opened = 0
        compose.setContent {
            IsolaTheme(dynamic = false) {
                ListContentScreen(
                    ui().copy(engine = true, bothRunning = true),
                    ListActions(onOpenServer = { opened++ }),
                )
            }
        }
        compose.onNodeWithText("Storage Isolation is also running").assertExists()
        compose.onNodeWithText("Both apply rules when an app starts. Use one.").assertExists()
        compose.onNodeWithText("Details").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun engineStandbyShowsTheSteppedAsideBanner() {
        compose.setContent {
            IsolaTheme(dynamic = false) {
                ListContentScreen(ui().copy(engine = true, backend = BackendCondition.STANDBY), ListActions())
            }
        }
        compose.onNodeWithText("Storage Isolation is running").assertExists()
        compose
            .onNodeWithText("Isola Engine has stepped aside until the next reboot. New apps start with normal storage.")
            .assertExists()
        compose.onNodeWithText("Storage Isolation is also running").assertDoesNotExist()
    }

    @Test
    fun groupsRowsAndSubtitles() {
        compose.setContent { IsolaTheme(dynamic = false) { ListContentScreen(ui(), ListActions()) } }
        compose.onNodeWithText("Isolated · 1").assertExists()
        compose.onNodeWithText("Apps").assertExists()
        compose.onNodeWithText("Own storage only").assertExists()
        compose.onNodeWithText("No storage permission").assertExists()
        compose.onNodeWithContentDescription("Isolate Reader").assertIsOn()
        compose.onNodeWithContentDescription("Isolate Notes").assertIsOff()
    }

    @Test
    fun theSwitchReportsItsRowAndTheNewState() {
        var toggled: Pair<AppRow, Boolean>? = null
        compose.setContent {
            IsolaTheme(dynamic = false) {
                ListContentScreen(
                    ui(),
                    ListActions(onToggle = { row, on ->
                        toggled =
                            row to on
                    }),
                )
            }
        }
        compose.onNodeWithContentDescription("Isolate Notes").performClick()
        assertEquals("com.example.notes", toggled?.first?.key)
        assertEquals(true, toggled?.second)
    }

    @Test
    fun aSearchIsOneFlatListWithACount() {
        compose.setContent { IsolaTheme(dynamic = false) { ListContentScreen(ui(query = "note"), ListActions()) } }
        compose.onNodeWithText("1 app").assertExists()
        compose.onNodeWithText("Apps").assertDoesNotExist()
    }

    @Test
    fun noRulesShowsTheFirstRunHint() {
        val empty = RuleFile.parse("{\"packages\":[],\"mount_dirs_templates\":[]}".toByteArray())
        compose.setContent { IsolaTheme(dynamic = false) { ListContentScreen(ui(rulesFile = empty), ListActions()) } }
        compose.onNodeWithText("Flip an app's switch to give it its own storage.").assertExists()
    }

    @Test
    fun bannersAndThePill() {
        var reloads = 0
        compose.setContent {
            IsolaTheme(dynamic = false) {
                ListContentScreen(
                    ui().copy(
                        changedElsewhere = true,
                        backend = BackendCondition.STOPPED,
                        engine = true,
                        pill = PillState.Stopped,
                    ),
                    ListActions(onReload = { reloads++ }),
                )
            }
        }
        compose.onNodeWithText("Rules changed elsewhere").assertExists()
        compose.onNodeWithText("Engine stopped").assertExists()
        compose.onNodeWithContentDescription("Engine: Stopped").assertExists()
        compose.onNodeWithText("Reload").performClick()
        assertEquals(1, reloads)
    }

    @Test
    fun skeletonBeforeAnyData() {
        compose.setContent { IsolaTheme(dynamic = false) { ListContentScreen(ListUi(), ListActions()) } }
        compose.onNodeWithText("Isolated").assertExists()
        compose.onNodeWithContentDescription("Server: Loading").assertExists()
    }
}
