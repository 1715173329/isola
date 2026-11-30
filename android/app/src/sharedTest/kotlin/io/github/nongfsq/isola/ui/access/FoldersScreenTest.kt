package io.github.nongfsq.isola.ui.access

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nongfsq.isola.core.access.FolderConflict
import io.github.nongfsq.isola.core.access.PathCheck
import io.github.nongfsq.isola.core.access.Preview
import io.github.nongfsq.isola.core.access.PreviewEntry
import io.github.nongfsq.isola.core.access.PreviewTag
import io.github.nongfsq.isola.core.rules.FolderState
import io.github.nongfsq.isola.core.rules.Template
import io.github.nongfsq.isola.feature.folders.CustomRowUi
import io.github.nongfsq.isola.feature.folders.FolderRowUi
import io.github.nongfsq.isola.feature.folders.FoldersActions
import io.github.nongfsq.isola.feature.folders.FoldersContent
import io.github.nongfsq.isola.feature.folders.FoldersTab
import io.github.nongfsq.isola.feature.folders.FoldersUi
import io.github.nongfsq.isola.feature.folders.PreviewUi
import io.github.nongfsq.isola.feature.folders.TileUi
import io.github.nongfsq.isola.feature.folders.TreeUi
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** S3 and S4 in each state of addendum G3, G4 and N6, light and dark at 360 dp. Fictional folders. */
@RunWith(AndroidJUnit4::class)
class FoldersScreenTest {
    @get:Rule val compose = createComposeRule()

    private val photos = Template("BUILT_IN_PHOTOS", listOf("DCIM", "Pictures"), "")

    private val tiles =
        listOf(
            TileUi("BUILT_IN_PHOTOS", "Photos", on = true),
            TileUi("BUILT_IN_MUSIC", "Music", on = false),
            TileUi("BUILT_IN_DOWNLOADS", "Downloads", on = false),
        )

    private val rows =
        TreeUi.Rows(
            listOf(
                FolderRowUi("Android", "Android", FolderState.Locked, hasChildren = true),
                FolderRowUi("Books", "Books", FolderState.Visible, hasChildren = true),
                FolderRowUi("Movies", "Movies", FolderState.Partial(listOf("Movies/Kids")), hasChildren = true),
                FolderRowUi("Music", "Music", FolderState.Hidden, hasChildren = false),
                FolderRowUi("Pictures", "Pictures", FolderState.ViaTemplate(photos), hasChildren = true),
            ),
        )

    private val choose = FoldersUi("Chat", tiles = tiles, tree = rows)

    @Test
    fun theTreeShowsEachStateWithItsReason() {
        val toggled = mutableListOf<String>()
        val opened = mutableListOf<String>()
        val actions = FoldersActions(onToggleFolder = { toggled += it }, onOpen = { opened += it })
        compose.inBothThemes({ FoldersContent(choose, actions) }) {
            compose.shows("Quick picks")
            compose.shows("Real storage")
            compose.shows("Always private")
            compose.shows("Kids inside is visible")
            compose.shows("Visible via Photos")
            compose.onNodeWithContentDescription("Open Books").assertIsDisplayed()
            // A locked folder has no chevron, and nor does one without subfolders.
            compose.onNodeWithContentDescription("Open Android").assertDoesNotExist()
            compose.onNodeWithContentDescription("Open Music").assertDoesNotExist()
        }
        compose.onNodeWithContentDescription("Music: Hidden").performClick()
        compose.onNodeWithContentDescription("Open Books").performClick()
        assertEquals(listOf("Music"), toggled)
        assertEquals(listOf("Books"), opened)
    }

    @Test
    fun aPickedTileIsOnAndTogglesItsTemplate() {
        var tile: String? = null
        compose.inBothThemes({ FoldersContent(choose, FoldersActions(onToggleTemplate = { tile = it })) }) {
            compose.onNode(hasText("Photos") and isToggleable()).assertIsOn()
        }
        compose.onNode(hasText("Music") and isToggleable()).performClick()
        assertEquals("BUILT_IN_MUSIC", tile)
    }

    @Test
    fun crumbsLeadBackUp() {
        var opened: String? = null
        val ui = choose.copy(dir = "Pictures/WeiXin", tree = TreeUi.Empty)
        compose.inBothThemes({ FoldersContent(ui, FoldersActions(onOpen = { opened = it })) }) {
            compose.shows("WeiXin")
            compose.shows("No folders here.")
        }
        compose.onNodeWithText("Pictures").performClick()
        assertEquals("Pictures", opened)
        compose.onNodeWithText("Real storage").performClick()
        assertEquals("", opened)
    }

    @Test
    fun loadingAndFailedFolders() {
        var retries = 0
        compose.inBothThemes(
            { FoldersContent(choose.copy(tree = TreeUi.Failed), FoldersActions(onRetry = { retries++ })) },
        ) {
            compose.shows("Couldn’t read this folder.")
        }
        compose.onNodeWithText("Retry").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun loadingShowsSkeletonRows() {
        compose.inBothThemes({ FoldersContent(choose.copy(tree = TreeUi.Loading), FoldersActions()) }) {
            compose.shows("Real storage")
            compose.onNodeWithText("No folders here.").assertDoesNotExist()
        }
    }

    @Test
    fun conflictsShowInlineWithFixAndOnTheirRows() {
        var tidied = 0
        var removed: String? = null
        val nested = FolderConflict.Nested("Books/Novels", "Books")
        val ui =
            choose.copy(
                custom = listOf(CustomRowUi("Books", null), CustomRowUi("Books/Novels", nested)),
                conflicts = listOf(nested, FolderConflict.ExportFromVisible("Download/Chat", "Download")),
                canTidy = true,
            )
        compose.inBothThemes(
            { FoldersContent(ui, FoldersActions(onTidy = { tidied++ }, onRemove = { removed = it })) },
        ) {
            compose.shows("2 folder rules overlap")
            compose.shows("Custom folders")
        }
        // The banner's line and the row's subtitle say the same thing.
        assertEquals(2, compose.onAllNodesWithTextCount("Books/Novels is inside Books."))
        // On a phone the custom rows sit below the fold: scroll each target into view first.
        compose.onNodeWithText("Fix").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Remove Books/Novels").performScrollTo().performClick()
        assertEquals(1, tidied)
        assertEquals("Books/Novels", removed)
    }

    @Test
    fun theAddSheetChecksThePathAsItIsTyped() {
        val added = mutableListOf<String>()
        val check: (String, String?) -> PathCheck = { input, _ ->
            if (input.startsWith("Books/")) {
                PathCheck.Refused(input, FolderConflict.Nested(input, "Books"))
            } else {
                PathCheck.Ok(input, replaces = listOf("$input/Kids").filter { input == "Movies" })
            }
        }
        val actions =
            FoldersActions(onCheck = check, onAdd = {
                added += it
                true
            })
        compose.inBothThemes({ FoldersContent(choose, actions) }) {
            compose.shows("Add folder")
        }
        compose.onNodeWithText("Add folder").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Books/Novels")
        compose.shows("Inside Books, which is already visible.")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("Movies")
        compose.shows("Replaces Movies/Kids.")
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        assertEquals(listOf("Movies"), added)
        compose.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test
    fun thePreviewTagsWhatTheAppSeesAndListsWhatIsHidden() {
        val preview =
            Preview(
                listOf(
                    PreviewEntry("Download", PreviewTag.PRIVATE),
                    PreviewEntry("Movies", PreviewTag.MIXED, listOf("Kids")),
                    PreviewEntry("Pictures", PreviewTag.REAL),
                ),
                hidden = listOf("DCIM", "Music"),
            )
        val ui = choose.copy(tab = FoldersTab.PREVIEW, preview = PreviewUi.Ready(preview))
        compose.inBothThemes({ FoldersContent(ui, FoldersActions()) }) {
            compose.shows("Chat sees")
            compose.shows("Private")
            compose.shows("Mixed")
            compose.shows("Real")
            compose.shows("Real: Kids")
            compose.shows("Hidden · 2 real folders")
            compose.shows("DCIM, Music")
            compose.onNodeWithText("Quick picks").assertDoesNotExist()
        }
    }

    @Test
    fun previewLoadingFailedAndEmpty() {
        var tab: FoldersTab? = null
        val loading = choose.copy(tab = FoldersTab.PREVIEW, preview = PreviewUi.Loading)
        compose.inBothThemes({ FoldersContent(loading, FoldersActions(onTab = { tab = it })) }) {
            compose.shows("Chat sees")
        }
        compose.onNodeWithText("Choose").performClick()
        assertEquals(FoldersTab.CHOOSE, tab)
    }

    @Test
    fun previewFailedAndNothingYet() {
        var ui by mutableStateOf(choose.copy(tab = FoldersTab.PREVIEW, preview = PreviewUi.Failed))
        compose.inBothThemes({ FoldersContent(ui, FoldersActions()) }) {
            ui = ui.copy(preview = PreviewUi.Failed)
            compose.waitForIdle()
            compose.shows("Couldn’t read this folder.")
            ui = ui.copy(preview = PreviewUi.Ready(Preview(emptyList(), emptyList())))
            compose.waitForIdle()
            compose.shows("Nothing yet.")
            compose.onNodeWithText("Hidden", substring = true).assertDoesNotExist()
        }
    }
}

private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String): Int =
    onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().size
