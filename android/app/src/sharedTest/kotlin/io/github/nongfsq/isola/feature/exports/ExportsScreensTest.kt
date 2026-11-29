package io.github.nongfsq.isola.feature.exports

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nongfsq.isola.core.root.RootUnavailableException
import io.github.nongfsq.isola.core.rules.ExportRule
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.feature.inLightAndDark
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** S5 and S6 (addendum G5, G6), each state in light and dark at 360 dp. Fictional apps only. */
@RunWith(AndroidJUnit4::class)
class ExportsScreensTest {
    @get:Rule val compose = createComposeRule()

    private val on = ExportRule("e1", "com.example.reader", "Download/Reader", "Download/ReaderOut", true)
    private val off = ExportRule("e2", "com.example.reader", "Pictures/Reader", "Pictures", false)

    @Test
    fun noExportsYet() {
        var news = 0
        compose.inLightAndDark({ ExportsContent(ExportsUi(emptyList()), ExportsActions(onNew = { news++ })) }) {
            compose.onNodeWithText("Exports").assertExists()
            compose
                .onNodeWithText(
                    "Copies the app's new files from its private storage to real storage.",
                ).assertExists()
            compose.onNodeWithText("Private → real · 0").assertExists()
            compose.onNodeWithText("No exports yet.").assertExists()
        }
        compose.onNode(hasText("New export") and hasClickAction()).performClick()
        assertEquals(1, news)
    }

    @Test
    fun rulesWithSwitchesAndDelete() {
        val toggled = mutableListOf<Pair<String, Boolean>>()
        val deleted = mutableListOf<String>()
        compose.inLightAndDark(
            {
                ExportsContent(
                    ExportsUi(listOf(on, off)),
                    ExportsActions(onToggle = { r, v -> toggled += r.id to v }, onDelete = { deleted += it.id }),
                )
            },
        ) {
            compose.onNodeWithText("Private → real · 2").assertExists()
            compose.onNodeWithText("Download/Reader").assertExists()
            compose.onNodeWithText("Download/ReaderOut").assertExists()
            compose.onNodeWithContentDescription("Export Download/Reader").assertIsOn()
            compose.onNodeWithContentDescription("Export Pictures/Reader").assertIsOff()
        }
        compose.onNodeWithContentDescription("Export Pictures/Reader").performClick()
        compose.onNodeWithContentDescription("Delete export Download/Reader").performClick()
        assertEquals(listOf("e2" to true), toggled)
        assertEquals(listOf("e1"), deleted)
    }

    @Test
    fun engineStoppedSaysExportsArePaused() {
        var starts = 0
        compose.inLightAndDark({
            ExportsContent(
                ExportsUi(listOf(on), engine = true, exportsPaused = true),
                ExportsActions(onStart = { starts++ }),
            )
        }) {
            compose.onNodeWithText("Engine stopped").assertExists()
            compose.onNodeWithText("Isolation applies. Exports are paused.").assertExists()
        }
        compose.onNodeWithText("Start").performClick()
        assertEquals(1, starts)
    }

    private val file =
        RuleFile.parse(
            (
                "{\"observers\":[{\"id\":\"e1\",\"package_name\":\"com.example.reader\",\"user_id\":0," +
                    "\"enabled\":true," +
                    "\"source\":\"Download/Reader\",\"target\":\"Download/ReaderOut\"}]," +
                    "\"packages\":[{\"mount_dirs\":{\"flags\":1,\"template_ids\":[\"BUILT_IN_PHOTOS\"]}," +
                    "\"package_name\":\"com.example.reader\"," +
                    "\"enabled\":true,\"user_id\":0}]," +
                    "\"mount_dirs_templates\":[{\"id\":\"BUILT_IN_PHOTOS\",\"list\":[\"DCIM\"," +
                    "\"Pictures\"],\"title\":\"\"}]}"
            ).toByteArray(),
        )

    /** Private storage has Download and Download/Reader; real storage has Android, Music and Pictures. */
    private val folders =
        FolderSource { rel, _ ->
            when (rel) {
                PRIVATE_ROOT -> listOf("Android", "Download", "Download/Reader")
                "" -> listOf("Android", "Android/media", "Music", "Pictures")
                else -> null
            }
        }

    private fun editor(onSave: (String, String) -> Unit = { _, _ -> }) {
        compose.inLightAndDark(
            {
                ExportEditorContent(
                    EditorInput(file, "com.example.reader", "Reader", listOf(PRIVATE_ROOT), folders),
                    onCancel = {},
                    onSave = onSave,
                )
            },
        ) {
            compose.onNodeWithText("From (private)").assertExists()
            compose.onNodeWithText("To (real)").assertExists()
            compose.onNode(hasText("Cancel") and hasClickAction()).assertIsEnabled()
        }
    }

    @Test
    fun saveWaitsForBothFoldersAndRefusesADuplicate() {
        editor()
        compose.onNode(hasText("Save") and hasClickAction()).assertIsNotEnabled()
        compose.onNodeWithText("From (private)").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Android").assertDoesNotExist()
        compose.onNodeWithText("Download/Reader").performClick()
        compose.onNodeWithText("Download/Reader is already exported.").assertExists()
        compose.onNode(hasText("Save") and hasClickAction()).assertIsNotEnabled()
    }

    @Test
    fun aFolderTheAppSeesIsFlaggedButCanBeSaved() {
        var saved: Pair<String, String>? = null
        editor { f, t -> saved = f to t }
        compose.onNodeWithText("From (private)").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Download").performClick()
        compose.onNodeWithText("To (real)").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Pictures").performClick()
        compose.onNodeWithText("Reader already sees the real Pictures. Not needed.").assertExists()
        compose.onNode(hasText("Save") and hasClickAction()).assertIsEnabled().performClick()
        assertEquals("Download" to "Pictures", saved)
    }

    @Test
    fun aLostRootProcessShowsNoFolders() {
        val dead =
            FolderSource { _, _ ->
                throw RootUnavailableException(RootUnavailableException.Reason.FAILED, "the root service died")
            }
        compose.inLightAndDark(
            {
                ExportEditorContent(
                    EditorInput(file, "com.example.reader", "Reader", listOf(PRIVATE_ROOT), dead),
                    {},
                    { _, _ -> },
                )
            },
        ) { compose.onNodeWithText("To (real)").assertExists() }
        compose.onNodeWithText("To (real)").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("No folders.").assertExists()
    }

    private companion object {
        const val PRIVATE_ROOT = "Android/data/com.example.reader/sdcard"
    }
}
