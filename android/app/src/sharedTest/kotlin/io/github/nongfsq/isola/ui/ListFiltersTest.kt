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

/** S1's New group and filter menu (A5, N1), from a fixed [ListUi]. Every app is fictional. */
@RunWith(AndroidJUnit4::class)
class ListFiltersTest {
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
    fun newAppsHaveTheirOwnGroupWithDismiss() {
        var dismissed = 0
        compose.setContent {
            IsolaTheme(dynamic = false) {
                ListContentScreen(
                    ui(fresh = setOf("com.example.notes")),
                    ListActions(onDismissNew = { dismissed++ }),
                )
            }
        }
        compose.onNodeWithText("New · 1").assertExists()
        compose.onNodeWithText("Isolated · 1").assertExists()
        compose.onNodeWithText("Apps").assertDoesNotExist()
        compose.onNodeWithText("Dismiss").performClick()
        assertEquals(1, dismissed)
    }

    @Test
    fun theFilterIconOpensTheMenu() {
        compose.setContent { IsolaTheme(dynamic = false) { ListContentScreen(ui(), ListActions()) } }
        compose.onNodeWithText("Sort by").assertDoesNotExist()
        compose.onNodeWithContentDescription("Filter, sort and refresh").performClick()
        compose.onNodeWithText("Sort by").assertExists()
        compose.onNodeWithText("Scoped-storage apps").assertExists()
    }

    @Test
    fun filterSwitchesAndSortSelectionByFill() {
        var options: ListOptions? = null
        var sort: SortOrder? = null
        var refreshed = 0
        compose.setContent {
            IsolaTheme(dynamic = false) {
                // The menu scrolls on a short screen, as DropdownMenu does.
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    FilterItems(
                        ListOptions(sort = SortOrder.UPDATED),
                        onOptions = { options = it },
                        onSort = { sort = it },
                        onRefresh = { refreshed++ },
                    )
                }
            }
        }
        compose.onNodeWithText("System apps").assertIsOff()
        compose.onNodeWithText("User apps").assertIsOn()
        compose.onNodeWithText("System apps").performClick()
        assertEquals(true, options?.systemApps)
        compose.onNodeWithText("Recently updated").assertIsSelected()
        compose.onNodeWithText("Name").assertIsNotSelected()
        compose.onNodeWithText("Isolated first").performScrollTo().performClick()
        assertEquals(SortOrder.ISOLATED_FIRST, sort)
        compose.onNodeWithText("Refresh").performScrollTo().performClick()
        assertEquals(1, refreshed)
    }

    @Test
    fun filtersThatHideEverythingSayItInsteadOfTheFirstRunHint() {
        val none = ListOptions(isolated = false, notIsolated = false)
        compose.setContent { IsolaTheme(dynamic = false) { ListContentScreen(ui(options = none), ListActions()) } }
        compose.onNodeWithText("No app matches these filters.").assertExists()
        compose.onNodeWithText("Flip an app's switch to give it its own storage.").assertDoesNotExist()
    }
}
