package io.github.nongfsq.isola.root

import io.github.nongfsq.isola.core.root.DirEntry
import io.github.nongfsq.isola.core.root.DirListing
import io.github.nongfsq.isola.core.root.ManageMode
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * `listDirs` and `manageStorageOps` (NA3.b) against a temp tree laid out like internal
 * storage: what `sirm.sh dirs` would print, and what `sirm.sh appinfo` would read.
 */
class StorageOpsTest {
    private val dir: File = Files.createTempDirectory("isola-storage-test").toFile()
    private val media = File(dir, "media").apply { mkdirs() }
    private val paths =
        RootPaths(File(dir, "configuration.json"), File(dir, "engine"), dir, File(dir, "proc"), media = media)

    private fun ops(appOps: AppOpsReader = AppOpsReader { "default" }) =
        RootOps({ "/nonexistent/sirm.sh" }, paths, sh = "/bin/sh", appOps = appOps)

    private fun mk(vararg rel: String) = rel.forEach { File(media, it).mkdirs() }

    private fun list(
        rel: String,
        depth: Int = 1,
    ): DirListing = ops().listDirs(rel, depth).toListing()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `the top level lists folders with their subfolder flag, hidden ones and files left out`() {
        mk("DCIM/Camera", "Download", "Pictures/.thumbnails", ".hidden/x", "Android/data")
        File(media, "notes.txt").writeText("not a folder")
        val expected =
            listOf(
                DirEntry("Android", true),
                DirEntry("DCIM", true),
                DirEntry("Download", false),
                // Only a hidden subfolder, so nothing to open.
                DirEntry("Pictures", false),
            )
        assertEquals(DirListing.Ok(expected), list(""))
    }

    @Test
    fun `depth 2 adds the second level, relative to the listed folder, in byte order`() {
        mk("Pictures/WeiXin/sub", "Pictures/Screenshots", "Pictures/a b", "Pictures/.trash/x", "Pictures-old")
        val expected =
            listOf(
                DirEntry("Screenshots", false),
                DirEntry("WeiXin", true),
                DirEntry("WeiXin/sub", false),
                DirEntry("a b", false),
            )
        assertEquals(DirListing.Ok(expected), list("Pictures", depth = 2))
        // The tab after each name sorts first, so a folder comes before its children.
        assertTrue(DirLister.compareBytes("Pictures", "Pictures-old") < 0)
        assertTrue(DirLister.compareBytes("Pictures", "Pictures/x") < 0)
    }

    @Test
    fun `a missing folder is MISSING, and the script's path and depth checks refuse`() {
        mk("Music")
        assertEquals(DirListing.Missing, list("Books"))
        assertEquals(DirListing.Ok(emptyList()), list("Music"))
        for (bad in listOf("/Music", "Music/", "a//b", "..", "Music/../..", "./Music")) {
            assertEquals(DirListing.Refused("invalid path"), list(bad), bad)
        }
        assertEquals(DirListing.Refused("invalid depth"), list("", depth = 3))
        assertEquals(DirListing.Refused("invalid depth"), list("", depth = 0))
    }

    @Test
    fun `links are not followed, and a path through a link to outside storage is missing`() {
        val outside = File(dir, "outside/secret").apply { mkdirs() }
        mk("Download")
        Files.createSymbolicLink(File(media, "Link").toPath(), File(dir, "outside").toPath())
        Files.createSymbolicLink(File(media, "Download/Inner").toPath(), outside.toPath())
        assertEquals(DirListing.Ok(listOf(DirEntry("Download", false))), list(""))
        assertEquals(DirListing.Missing, list("Link"))
    }

    @Test
    fun `manage storage modes per valid package, in order, without duplicates`() {
        val asked = mutableListOf<String>()
        val modes = mapOf("com.example.files" to "allow", "com.example.chat" to "ignore")
        val result =
            ops(AppOpsReader { pkg -> modes[pkg].orEmpty().ifEmpty { "default" }.also { asked += pkg } })
                .manageStorageOps(arrayOf("com.example.files", "bad name;rm", "com.example.chat", "com.example.files"))
        assertEquals(listOf("com.example.files", "com.example.chat"), asked)
        assertEquals(
            mapOf("com.example.files" to ManageMode.ALLOW, "com.example.chat" to ManageMode.IGNORE),
            result.toModes(),
        )
    }

    @Test
    fun `the appops CLI reply is read as sirm appinfo reads it`() {
        assertEquals("allow", CliAppOps.parse("MANAGE_EXTERNAL_STORAGE: allow; time=+1d2h ago\n"))
        // The uid line doesn't start with the op name, as in the script's sed.
        assertEquals(
            "deny",
            CliAppOps.parse("Uid mode: MANAGE_EXTERNAL_STORAGE: ignore\nMANAGE_EXTERNAL_STORAGE: deny\n"),
        )
        assertEquals("default", CliAppOps.parse("No operations.\n"))
        assertEquals("default", CliAppOps.parse(""))
        assertEquals(ManageMode.UNKNOWN, ManageMode.of("mode:9"))
        assertEquals(ManageMode.FOREGROUND, ManageMode.of("foreground"))
    }
}
