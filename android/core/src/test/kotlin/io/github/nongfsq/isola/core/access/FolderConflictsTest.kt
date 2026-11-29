package io.github.nongfsq.isola.core.access

import io.github.nongfsq.isola.core.rules.MountDirs
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.core.rules.Template
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** N6 (requirement E2): overlapping and contradictory folder rules are flagged before any commit. */
class FolderConflictsTest {
    private val photos = Template("BUILT_IN_PHOTOS", listOf("DCIM", "Pictures"), "")
    private val downloads = Template("BUILT_IN_DOWNLOADS", listOf("Download", "Documents"), "")
    private val templates = listOf(photos, downloads)

    @Test
    fun `a clean rule has no conflicts`() {
        val m = MountDirs(listOf("BUILT_IN_PHOTOS"), listOf("Books", "Movies/Kids"))
        assertEquals(
            emptyList(),
            FolderConflicts.of(templates, m, listOf(ExportPaths("Download/Chat", "Download/Chat"))),
        )
    }

    @Test
    fun `every kind of overlap in the listed folders, in file order`() {
        val m =
            MountDirs(
                listOf("BUILT_IN_PHOTOS"),
                listOf("Books", "books", "Books/Novels", "Pictures/WeiXin", "Android/obb", "a/../b", ""),
            )
        assertEquals(
            listOf(
                FolderConflict.Duplicate("books", "Books"),
                FolderConflict.Nested("Books/Novels", "Books"),
                FolderConflict.CoveredByTemplate("Pictures/WeiXin", photos),
                FolderConflict.AlwaysPrivate("Android/obb"),
                FolderConflict.InvalidPath("a/../b"),
                FolderConflict.InvalidPath(""),
            ),
            FolderConflicts.of(templates, m),
        )
    }

    @Test
    fun `an export from a folder the app sees copies nothing, and a repeated export is flagged`() {
        val m = MountDirs(listOf("BUILT_IN_DOWNLOADS"), listOf("Movies"))
        val exports =
            listOf(
                ExportPaths("Download/WeiXin", "Download/WeiXin"),
                ExportPaths("Movies/Clips", "Movies/Clips"),
                ExportPaths("Tencent/Files", "Download/Files"),
                ExportPaths("tencent/files", "download/files"),
                // A switched-off export copies nothing anyway.
                ExportPaths("Movies/Old", "Movies/Old", enabled = false),
            )
        assertEquals(
            listOf(
                FolderConflict.ExportFromVisible("Download/WeiXin", "Download"),
                FolderConflict.ExportFromVisible("Movies/Clips", "Movies"),
                FolderConflict.DuplicateExport("tencent/files", "download/files"),
            ),
            FolderConflicts.of(templates, m, exports),
        )
    }

    @Test
    fun `the checks read the rule file, exports included`() {
        val file =
            RuleFile.parse(
                (
                    """{"packages":[{"package_name":"com.example.chat","user_id":0,"enabled":true,""" +
                        """"mount_dirs":{"flags":2,"custom_dirs":["Download","Download/Chat"]}}],""" +
                        """"mount_dirs_templates":[],"observers":[{"id":"e1","package_name":"com.example.chat",""" +
                        """"user_id":0,"enabled":true,"source":"Download/Chat","target":"Download/Chat"}]}"""
                ).toByteArray(),
            )
        assertEquals(
            listOf(
                FolderConflict.Nested("Download/Chat", "Download"),
                FolderConflict.ExportFromVisible("Download/Chat", "Download"),
            ),
            FolderConflicts.of(file, "com.example.chat"),
        )
        assertEquals(emptyList(), FolderConflicts.of(file, "com.example.none"))
    }

    @Test
    fun `introduced lists only what an edit brought in`() {
        val before = FolderConflicts.of(templates, MountDirs(emptyList(), listOf("Books", "Books/A")))
        val after = FolderConflicts.of(templates, MountDirs(emptyList(), listOf("Books", "Books/A", "Books/B")))
        assertEquals(listOf(FolderConflict.Nested("Books/B", "Books")), FolderConflicts.introduced(before, after))
    }

    @Test
    fun `a typed path is cleaned up and checked as the user types`() {
        val m = MountDirs(listOf("BUILT_IN_PHOTOS"), listOf("Books", "Movies/Kids", "Movies/Docs"))

        fun check(input: String) = FolderConflicts.checkPath(templates, m, input)
        assertEquals(PathCheck.Ok("Music"), check("  /sdcard/Music/ "))
        assertEquals(PathCheck.Ok("Music"), check("/storage/emulated/0/Music"))
        assertEquals(PathCheck.Ok("Movies", listOf("Movies/Kids", "Movies/Docs")), check("Movies"))
        assertEquals(PathCheck.Refused("", null), check(" / "))
        assertEquals(PathCheck.Refused("books", FolderConflict.Duplicate("books", "Books")), check("books"))
        assertEquals(
            PathCheck.Refused("Books/Novels", FolderConflict.Nested("Books/Novels", "Books")),
            check("Books/Novels"),
        )
        assertEquals(
            PathCheck.Refused("DCIM/Camera", FolderConflict.CoveredByTemplate("DCIM/Camera", photos)),
            check("DCIM/Camera"),
        )
        assertEquals(
            PathCheck.Refused("android/data", FolderConflict.AlwaysPrivate("android/data")),
            check("android/data"),
        )
        assertEquals(PathCheck.Refused("a/../b", FolderConflict.InvalidPath("a/../b")), check("a/../b"))
        assertEquals(PathCheck.Refused("a\tb", FolderConflict.InvalidPath("a\tb")), check("a\tb"))
    }

    @Test
    fun `renaming checks against the other folders, and showing an export's source is flagged`() {
        val m = MountDirs(emptyList(), listOf("Books", "Movies"))
        assertEquals(PathCheck.Ok("books"), FolderConflicts.checkPath(templates, m, "books", replacing = "Books"))
        val exports = listOf(ExportPaths("Tencent/Files", "Download/Files"))
        assertEquals(
            PathCheck.Ok("Tencent", stopsExports = listOf("Tencent/Files")),
            FolderConflicts.checkPath(templates, m, "Tencent", exports = exports),
        )
    }

    @Test
    fun `tidy drops the redundant entries and keeps what the app sees`() {
        val m =
            MountDirs(
                listOf("BUILT_IN_PHOTOS"),
                listOf("Books", "Pictures/WeiXin", "books", "Books/Novels", "Movies", "Android", "Movies"),
            )
        val tidy = FolderConflicts.tidy(templates, m)
        assertEquals(MountDirs(listOf("BUILT_IN_PHOTOS"), listOf("Books", "Movies")), tidy)
        assertEquals(emptyList(), FolderConflicts.of(templates, tidy))
        val clean = MountDirs(emptyList(), listOf("Books"))
        assertTrue(FolderConflicts.tidy(templates, clean) === clean)
    }
}
