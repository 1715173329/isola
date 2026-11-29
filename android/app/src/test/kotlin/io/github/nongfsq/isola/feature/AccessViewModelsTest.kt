package io.github.nongfsq.isola.feature

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nongfsq.isola.core.access.FolderConflict
import io.github.nongfsq.isola.core.access.PreviewEntry
import io.github.nongfsq.isola.core.access.PreviewTag
import io.github.nongfsq.isola.core.access.ProviderMode
import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.apps.StorageGrant
import io.github.nongfsq.isola.core.apps.StorageKind
import io.github.nongfsq.isola.core.root.DirEntry
import io.github.nongfsq.isola.core.root.DirListing
import io.github.nongfsq.isola.core.root.ManageMode
import io.github.nongfsq.isola.core.rules.FolderState
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.data.FakeRoot
import io.github.nongfsq.isola.data.PackageSource
import io.github.nongfsq.isola.data.RulesController
import io.github.nongfsq.isola.feature.app.AppPageViewModel
import io.github.nongfsq.isola.feature.app.LiveLine
import io.github.nongfsq.isola.feature.app.MountCheck
import io.github.nongfsq.isola.feature.app.ProcessCount
import io.github.nongfsq.isola.feature.folders.FoldersTab
import io.github.nongfsq.isola.feature.folders.FoldersViewModel
import io.github.nongfsq.isola.feature.folders.PreviewUi
import io.github.nongfsq.isola.feature.folders.TreeUi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * S2–S4's view models against [FakeRoot] on the main looper: what they read from the root
 * service, and that every edit goes through [RulesController] (N6: a conflict shows in the
 * frame of the edit, before its commit lands). Fictional apps and folders.
 */
@RunWith(AndroidJUnit4::class)
class AccessViewModelsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val scope = MainScope()

    private val file =
        """{"packages":[{"package_name":"com.example.chat","user_id":0,"enabled":true,""" +
            """"mount_dirs":{"flags":2,"custom_dirs":["Books","Books/Novels"]}}],""" +
            """"mount_dirs_templates":[{"id":"BUILT_IN_PHOTOS","list":["DCIM","Pictures"],"title":""}],""" +
            """"observers":[{"id":"e1","package_name":"com.example.chat","user_id":0,"enabled":true,""" +
            """"source":"Download/Chat","target":"Download/Chat"}]}""" + "\n"

    private val root = FakeRoot(file)
    private val rules = RulesController(root, scope, { 0L }, batchMillis = 0)
    private val packages =
        PackageSource(app.packageManager).apply {
            seed(
                listOf(
                    InstalledApp("com.example.chat", "Chat", 10_200, null, false, 34, setOf(StorageGrant.READ), 1, 2),
                ),
            )
        }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun live() {
        rules.refresh()
        idle()
    }

    private fun disk(): RuleFile = RuleFile.parse(requireNotNull(root.disk))

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun theTreeReadsListDirsAndShowsEachFolderState() {
        root.dirs[""] =
            DirListing.Ok(
                listOf(DirEntry("Android", true), DirEntry("Books", true), DirEntry("Pictures", false)),
            )
        live()
        val vm = FoldersViewModel(app, rules, packages, root, "com.example.chat")
        idle()
        val tree = vm.ui.value.tree as TreeUi.Rows
        assertEquals(
            listOf(FolderState.Locked, FolderState.Visible, FolderState.Hidden),
            tree.rows.map { it.state },
        )
        vm.onOpen("Books")
        idle()
        // Not in the fake: missing, which reads as an empty folder.
        assertEquals(TreeUi.Empty, vm.ui.value.tree)
        assertEquals(listOf("Books"), vm.ui.value.crumbs)
        assertTrue(vm.onUp())
        assertEquals("", vm.ui.value.dir)
    }

    @Test
    fun aConflictShowsBeforeTheCommitAndFixWritesTheTidyFile() {
        live()
        val vm = FoldersViewModel(app, rules, packages, root, "com.example.chat")
        idle()
        assertEquals(listOf(FolderConflict.Nested("Books/Novels", "Books")), vm.ui.value.conflicts)
        assertTrue(vm.ui.value.canTidy)
        // Hold the write: showing Download makes the export from Download/Chat copy nothing.
        root.commitGate = CompletableDeferred()
        vm.onToggleFolder("Download")
        idle()
        assertTrue(root.commits.isEmpty())
        assertTrue(FolderConflict.ExportFromVisible("Download/Chat", "Download") in vm.ui.value.conflicts)
        root.commitGate?.complete(Unit)
        idle()
        assertEquals(listOf("Books", "Books/Novels", "Download"), disk().rule("com.example.chat")?.mount?.customDirs)
        vm.onTidy()
        idle()
        assertEquals(listOf("Books", "Download"), disk().rule("com.example.chat")?.mount?.customDirs)
        assertEquals(
            listOf(FolderConflict.ExportFromVisible("Download/Chat", "Download")),
            vm.ui.value.conflicts,
        )
        assertTrue(!vm.ui.value.canTidy)
    }

    @Test
    fun aLockedFolderExplainsItselfAndChangesNothing() {
        live()
        val vm = FoldersViewModel(app, rules, packages, root, "com.example.chat")
        val notices = mutableListOf<String>()
        scope.launch { vm.notices.collect { notices += it } }
        idle()
        vm.onToggleFolder("Android/data")
        vm.onToggleFolder("Books/Novels/Old")
        idle()
        assertEquals(
            listOf(
                "Android stays private. It holds every app’s own data.",
                "Books/Novels/Old is visible because Books is. Hide Books first.",
            ),
            notices,
        )
        assertTrue(root.commits.isEmpty())
    }

    @Test
    fun addAndRenameGoThroughTheChecks() {
        live()
        val vm = FoldersViewModel(app, rules, packages, root, "com.example.chat")
        idle()
        assertTrue(!vm.onAdd("Books/Novels/Old"))
        assertTrue(vm.onAdd("/sdcard/Movies/"))
        idle()
        assertTrue(vm.onRename("Movies", "Films"))
        idle()
        assertEquals(listOf("Books", "Books/Novels", "Films"), disk().rule("com.example.chat")?.mount?.customDirs)
        vm.onRemove("Films")
        idle()
        assertEquals(listOf("Books", "Books/Novels"), disk().rule("com.example.chat")?.mount?.customDirs)
    }

    @Test
    fun thePreviewReadsRealAndPrivateStorage() {
        root.dirs[""] =
            DirListing.Ok(listOf(DirEntry("Android", true), DirEntry("Books", false), DirEntry("Music", false)))
        root.dirs["Android/data/com.example.chat/sdcard"] = DirListing.Ok(listOf(DirEntry("Download", false)))
        live()
        val vm = FoldersViewModel(app, rules, packages, root, "com.example.chat")
        idle()
        vm.onTab(FoldersTab.PREVIEW)
        idle()
        val preview = (vm.ui.value.preview as PreviewUi.Ready).preview
        assertEquals(
            listOf(PreviewEntry("Books", PreviewTag.REAL), PreviewEntry("Download", PreviewTag.PRIVATE)),
            preview.entries,
        )
        assertEquals(listOf("Music"), preview.hidden)
    }

    @Test
    fun theAppPageReadsTheAppOpAndTheMountsAndSetsProviders() {
        root.manageModes["com.example.chat"] = ManageMode.ALLOW
        live()
        val mounts = MountCheck { pkgs -> ProcessCount(pkgs.size + 1, pkgs.size + 1) }
        val vm = AppPageViewModel(app, rules, packages, root, "com.example.chat", mounts)
        idle()
        val ui = vm.ui.value
        assertEquals(StorageKind.ALL, ui.permission)
        assertEquals(LiveLine.Active(2), ui.live)
        assertEquals("2 folders", ui.sees)
        assertEquals(listOf("Download/Chat"), ui.exports)
        vm.onProviders(ProviderMode.ISOLATED)
        idle()
        assertEquals(
            "{\"name\":\"com.example.chat\",\"app_interaction_fix\":true,\"user_id\":0}",
            Regex("\\{\"name\"[^}]*\\}").find(requireNotNull(root.disk).decodeToString())?.value,
        )
        assertEquals(ProviderMode.ISOLATED, vm.ui.value.providers)
    }
}
