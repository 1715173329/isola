package io.github.nongfsq.isola.core.rules

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** S5 and S6's edits on the order-preserving file: only the touched entry changes. */
class ExportsTest {
    private val text =
        "{\"default_target\":\"Android/data/%s/sdcard\",\n  \"observers\":[" +
            "{\"id\":\"e1\",\"package_name\":\"com.example.reader\",\"user_id\":0,\"enabled\":true," +
            "\"source\":\"Download/Reader\"," +
            "\"target\":\"Download/ReaderOut\",\"mask\":\"\"}," +
            "{\"id\":\"e2\",\"package_name\":\"com.example.notes\",\"user_id\":0,\"enabled\":false," +
            "\"source\":\"Pictures\",\"target\":\"Pictures/Notes\"}]," +
            "\"packages\":[{\"mount_dirs\":{\"flags\":1,\"template_ids\":[\"BUILT_IN_PHOTOS\"]}," +
            "\"package_name\":\"com.example.reader\"," +
            "\"enabled\":true,\"user_id\":0,\"redirect_target\":\"Android/data/%s/cache/sdcard\"}]," +
            "\"mount_dirs_templates\":[{\"id\":\"BUILT_IN_PHOTOS\",\"list\":[\"DCIM\",\"Pictures\"],\"title\":\"\"}]}\n"
    private val file = RuleFile.parse(text.toByteArray())

    @Test
    fun `lists one rule's exports`() {
        assertEquals(
            listOf(ExportRule("e1", "com.example.reader", "Download/Reader", "Download/ReaderOut", true)),
            Exports.of(file, "com.example.reader"),
        )
        assertEquals(1, Exports.of(file, "com.example.notes").size)
    }

    @Test
    fun `toggling and deleting change only that entry, and undo restores the bytes`() {
        val off = Exports.withEnabled(file, "e1", false)
        assertEquals(
            text.replaceFirst(
                "\"enabled\":true,\"source\":\"Download/Reader\"",
                "\"enabled\":false,\"source\":\"Download/Reader\"",
            ),
            off.toBytes().decodeToString(),
        )
        assertEquals(file, Exports.withEnabled(off, "e1", true))
        val gone = Exports.without(file, "e2")
        assertTrue(Exports.of(gone, "com.example.notes").isEmpty())
        assertEquals(1, Exports.of(gone, "com.example.reader").size)
        assertTrue(gone.toBytes().decodeToString().endsWith("}\n"))
        assertEquals(file, Exports.without(file, "nope"))
    }

    @Test
    fun `a new export has the 2_1 fields, and observers is created when missing`() {
        val bare = RuleFile.parse("{\"packages\":[],\"mount_dirs_templates\":[]}".toByteArray())
        val added = Exports.withNew(bare, "com.example.reader", "Download/A", "Download/B", "id-1")
        assertEquals(
            "{\"packages\":[],\"mount_dirs_templates\":[],\"observers\":[{\"id\":\"id-1\"," +
                "\"package_name\":\"com.example.reader\"," +
                "\"user_id\":0,\"enabled\":true,\"title\":\"\",\"source\":\"Download/A\"," +
                "\"target\":\"Download/B\",\"mask\":\"\"," +
                "\"allow_child\":true,\"allow_temp\":false,\"call_media_scan\":true,\"add_to_downloads\":false}]}",
            added.toBytes().decodeToString(),
        )
    }

    @Test
    fun `private roots follow redirect_target, then default_target`() {
        assertEquals(
            listOf("Android/data/com.example.reader/cache/sdcard"),
            ExportEditor.privateRoots(file, "com.example.reader", listOf("com.example.reader")),
        )
        assertEquals(
            listOf("Android/data/com.example.notes/sdcard"),
            ExportEditor.privateRoots(file, "com.example.notes", listOf("com.example.notes")),
        )
    }

    @Test
    fun `the editor hint and Save follow 2_1`() {
        val name = "com.example.reader"
        assertIs<ExportEditor.Hint.Duplicate>(ExportEditor.hint(file, name, "Download/Reader", null))
        assertFalse(ExportEditor.canSave(file, name, "Download/Reader", "Download/X"))
        assertIs<ExportEditor.Hint.AlreadyVisible>(ExportEditor.hint(file, name, "Download/New", "Pictures/Saved"))
        assertTrue(ExportEditor.canSave(file, name, "Download/New", "Pictures/Saved"))
        assertNull(ExportEditor.hint(file, name, "Download/New", "Music"))
        assertFalse(ExportEditor.canSave(file, name, null, "Music"))
        assertEquals(listOf("Download"), ExportEditor.pickable(listOf("Android", "Android/media", "Download")))
    }

    @Test
    fun `the S4 rule file passes the writer's shape and parses`() {
        val t = NewRuleFile.TEXT
        assertTrue(t.startsWith("{") && t.trimEnd().endsWith("}") && t.endsWith("\n"))
        assertTrue("\"packages\"" in t && "\"mount_dirs_templates\"" in t)
        val f = RuleFile.parse(NewRuleFile.bytes())
        assertTrue(f.rules.isEmpty())
        assertEquals(listOf("BUILT_IN_PHOTOS", "BUILT_IN_MUSIC", "BUILT_IN_DOWNLOADS"), f.templates.map { it.id })
    }
}
