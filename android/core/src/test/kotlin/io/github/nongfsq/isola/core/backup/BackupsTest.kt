package io.github.nongfsq.isola.core.backup

import io.github.nongfsq.isola.core.rules.RuleFile
import java.util.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** S7's backup rows: names, times and the 2.1 WebUI's change text. Fictional apps only. */
class BackupsTest {
    private fun file(json: String) = RuleFile.parse(json.toByteArray())

    private fun rule(
        name: String,
        on: Boolean,
        flags: Int = 0,
    ) = "{\"mount_dirs\":{\"flags\":$flags},\"package_name\":\"$name\",\"enabled\":$on,\"user_id\":0}"

    private fun rules(
        vararg r: String,
        observers: String = "",
        overrides: String? = null,
    ) = file(
        "{\"packages\":[${r.joinToString(",")}],\"mount_dirs_templates\":[]" +
            (if (observers.isNotEmpty()) ",\"observers\":[$observers]" else "") +
            (overrides?.let { ",\"enhanced_mode\":{\"package_override\":[$it]}" } ?: "") + "}",
    )

    private val label: (String) -> String = { it.substringAfterLast('.').replaceFirstChar(Char::uppercase) }

    @Test
    fun `backup names follow sirm's scheme`() {
        assertTrue(Backups.isBackupName("configuration-20261129-140501.json"))
        assertTrue(Backups.isBackupName("configuration-20261129-140501-2.json"))
        assertFalse(Backups.isBackupName("configuration-latest.json"))
        assertFalse(Backups.isBackupName("../configuration-20261129-140501.json"))
        val utc = TimeZone.getTimeZone("UTC")
        assertEquals(1_795_961_101_000L, Backups.timeOf("/b/configuration-20261129-140501.json", utc))
        assertNull(Backups.timeOf("/b/other.json", utc))
    }

    @Test
    fun `diff names isolated, turned off, removed and changed rules`() {
        val older =
            rules(rule("com.example.reader", false), rule("com.example.notes", true), rule("com.example.gone", true))
        val newer = rules(rule("com.example.reader", true), rule("com.example.notes", false))
        assertEquals("+ Reader · − Notes · +1", BackupDiff.describe(older, newer, label))
        assertEquals(
            "Reader: folders",
            BackupDiff.describe(
                rules(rule("com.example.reader", true)),
                rules(rule("com.example.reader", true, 1)),
                label,
            ),
        )
        assertEquals("Settings", BackupDiff.describe(older, older, label))
    }

    @Test
    fun `diff names export and provider changes`() {
        val o = "{\"id\":\"x\",\"package_name\":\"com.example.reader\",\"user_id\":0,\"enabled\":true}"
        val base = rules(rule("com.example.reader", true))
        assertEquals(
            "Reader: + export",
            BackupDiff.describe(base, rules(rule("com.example.reader", true), observers = o), label),
        )
        val ov = "{\"name\":\"com.example.reader\",\"app_interaction_fix\":true,\"user_id\":0}"
        assertEquals(
            "Reader: providers",
            BackupDiff.describe(base, rules(rule("com.example.reader", true), overrides = ov), label),
        )
    }

    @Test
    fun `rows are newest first, each diffed against the next newer file, unreadable ones say so`() {
        val current = rules(rule("com.example.reader", true))
        val list =
            BackupList(
                listOf(
                    BackupEntry("/b/configuration-20261129-100000.json", 1, 0, rules().toBytes()),
                    BackupEntry(
                        "/b/configuration-20261129-120000.json",
                        1,
                        0,
                        rules(rule("com.example.reader", false)).toBytes(),
                    ),
                    BackupEntry("/b/configuration-20261129-110000.json", 1, 0, "not json".toByteArray()),
                ),
                total = 3,
            )
        val rows = Backups.rows(list, current, label)
        assertEquals(
            listOf("120000", "110000", "100000"),
            rows.map { it.path.substringAfterLast('-').removeSuffix(".json") },
        )
        assertEquals("+ Reader", rows[0].change)
        assertNull(rows[1].change)
        // The oldest is compared with the newest readable file after it; a new rule reads "+" as in 2.1.
        assertEquals("+ Reader", rows[2].change)
    }
}
