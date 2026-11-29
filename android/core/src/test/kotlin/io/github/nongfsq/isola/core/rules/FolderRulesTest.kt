package io.github.nongfsq.isola.core.rules

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Design A3 and requirements B2/B4: invalid picks can't be made; never both `a` and `a/b`. */
class FolderRulesTest {
    private val photos = Template("BUILT_IN_PHOTOS", listOf("DCIM", "Pictures"), "")
    private val music = Template("BUILT_IN_MUSIC", listOf("Music"), "")
    private val downloads = Template("BUILT_IN_DOWNLOADS", listOf("Download", "Documents"), "")
    private val templates = listOf(photos, music, downloads)

    private fun state(
        mount: MountDirs,
        path: String,
    ) = FolderRules.state(templates, mount, path)

    @Test
    fun `Android is always private, in any case`() {
        for (p in listOf("Android", "Android/obb", "android/data/x", "ANDROID")) {
            assertEquals(FolderState.Locked, state(MountDirs(), p))
            assertEquals(FolderChange.Refused(FolderState.Locked), FolderRules.toggleFolder(templates, MountDirs(), p))
        }
        assertEquals(FolderState.Hidden, state(MountDirs(), "AndroidStudio"))
    }

    @Test
    fun `states explain themselves`() {
        val m = MountDirs(listOf("BUILT_IN_PHOTOS"), listOf("Books", "Movies/Kids", "Movies/Docs"))
        assertEquals(FolderState.ViaTemplate(photos), state(m, "Pictures/WeiXin"))
        assertEquals(FolderState.ViaTemplate(photos), state(m, "DCIM"))
        assertEquals(FolderState.Inherited("Books"), state(m, "Books/Novels"))
        assertEquals(FolderState.Visible, state(m, "Books"))
        assertEquals(FolderState.Visible, state(m, "books"))
        assertEquals(FolderState.Partial(listOf("Movies/Kids", "Movies/Docs")), state(m, "Movies"))
        assertEquals(FolderState.Hidden, state(m, "Music"))
        assertEquals(FolderState.Hidden, state(m, "Book"))
    }

    @Test
    fun `covered folders refuse a pick`() {
        val m = MountDirs(listOf("BUILT_IN_PHOTOS"), listOf("Books"))
        assertEquals(
            FolderChange.Refused(FolderState.ViaTemplate(photos)),
            FolderRules.toggleFolder(templates, m, "Pictures/A"),
        )
        assertEquals(
            FolderChange.Refused(FolderState.Inherited("Books")),
            FolderRules.toggleFolder(templates, m, "Books/A"),
        )
    }

    @Test
    fun `picking a parent replaces its children`() {
        val m = MountDirs(customDirs = listOf("Movies/Kids", "Books", "Movies/Docs"))
        val change = FolderRules.toggleFolder(templates, m, "Movies") as FolderChange.Changed
        assertEquals(listOf("Books", "Movies"), change.mount.customDirs)
        assertEquals(listOf("Movies/Kids", "Movies/Docs"), change.replaced)
        assertTrue(change.visible)
        assertEquals(2, change.mount.flags)
    }

    @Test
    fun `hiding a visible folder removes only it`() {
        val m = MountDirs(listOf("BUILT_IN_MUSIC"), listOf("Books", "Movies"))
        val change = FolderRules.toggleFolder(templates, m, "Books") as FolderChange.Changed
        assertEquals(MountDirs(listOf("BUILT_IN_MUSIC"), listOf("Movies")), change.mount)
        assertFalse(change.visible)
        val last =
            FolderRules.toggleFolder(
                templates,
                MountDirs(customDirs = listOf("Books")),
                "Books",
            ) as FolderChange.Changed
        assertEquals(0, last.mount.flags)
    }

    @Test
    fun `turning a template on absorbs the folders it covers and keeps template order`() {
        val m = MountDirs(listOf("BUILT_IN_DOWNLOADS", "NO_SUCH"), listOf("Pictures/WeiXin", "Books", "dcim"))
        val change = FolderRules.toggleTemplate(templates, m, "BUILT_IN_PHOTOS")
        assertEquals(listOf("BUILT_IN_PHOTOS", "BUILT_IN_DOWNLOADS", "NO_SUCH"), change?.mount?.templateIds)
        assertEquals(listOf("Books"), change?.mount?.customDirs)
        assertEquals(listOf("Pictures/WeiXin", "dcim"), change?.replaced)
        val off = FolderRules.toggleTemplate(templates, change!!.mount, "BUILT_IN_PHOTOS")
        assertEquals(listOf("BUILT_IN_DOWNLOADS", "NO_SUCH"), off?.mount?.templateIds)
        assertNull(FolderRules.toggleTemplate(templates, m, "NO_SUCH"))
    }

    @Test
    fun `no sequence of picks writes both a folder and one inside it`() {
        val paths = listOf("Books", "Books/A", "Books/A/1", "books/b", "Pictures", "Pictures/X", "Movies", "DCIM/C")
        var mount = MountDirs()
        val ids = listOf("BUILT_IN_PHOTOS", "BUILT_IN_MUSIC")
        repeat(400) { step ->
            mount =
                if (step % 7 == 3) {
                    FolderRules.toggleTemplate(templates, mount, ids[step % 2])!!.mount
                } else {
                    when (
                        val c =
                            FolderRules.toggleFolder(
                                templates,
                                mount,
                                paths[(step * 5 + step / 3) % paths.size],
                            )
                    ) {
                        is FolderChange.Changed -> c.mount
                        is FolderChange.Refused -> mount
                    }
                }
            mount.customDirs.forEachIndexed { i, a ->
                mount.customDirs.forEachIndexed { j, b ->
                    if (i != j) assertFalse(FolderRules.within(b, a), "both $a and $b at step $step")
                }
                assertFalse(
                    templates.filter { it.id in mount.templateIds }.any { t ->
                        t.folders.any { FolderRules.within(a, it) }
                    },
                )
            }
        }
    }

    @Test
    fun `visible folders dedupe with the parent winning`() {
        val m =
            MountDirs(
                listOf("BUILT_IN_PHOTOS", "NO_SUCH"),
                listOf("Books/My Novels", "Android/obb", "../bad", "Pictures/Sub", "Books"),
            )
        assertEquals(listOf("DCIM", "Pictures", "Books"), FolderRules.visibleFolders(templates, m))
    }

    @Test
    fun `paths are validated`() {
        for (p in listOf("", "/Books", "Books/", "a//b", "../x", "a/./b")) assertFalse(FolderRules.isValidPath(p), p)
        assertTrue(FolderRules.isValidPath("Books/My Novels"))
        assertFailsWith<IllegalArgumentException> { FolderRules.toggleFolder(templates, MountDirs(), "../x") }
    }
}
