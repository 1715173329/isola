package io.github.nongfsq.isola.core.undo

import io.github.nongfsq.isola.core.Fixtures
import io.github.nongfsq.isola.core.rules.FolderChange
import io.github.nongfsq.isola.core.rules.FolderRules
import io.github.nongfsq.isola.core.rules.RuleFile
import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame

/** Requirement H2 and design A5: Undo restores the previous file byte for byte (SHA). */
class UndoStateTest {
    private fun sha(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private val original = File(Fixtures.devDir, "sample-configuration.json").readBytes()

    @Test
    fun `undo restores the previous file byte for byte`() {
        for (bytes in listOf(
            original,
            original + "\n".toByteArray(),
            Fixtures.resource("rulefiles/pretty-crlf-tabs.json"),
        )) {
            val before = RuleFile.parse(bytes)
            val rule = before.rules.first()
            val picked = FolderRules.toggleFolder(before.templates, rule.mount, "Books") as FolderChange.Changed
            val after = before.withMount(rule.name, picked.mount).withEnabled(rule.name, !rule.enabled)
            val (state, result) =
                UndoState<RuleFile>()
                    .record(
                        before,
                        after,
                        "changed",
                        now = 1_000,
                    ).undo(after, now = 2_000)
            val restored = assertIs<UndoResult.Restored<RuleFile>>(result).value
            assertEquals(sha(bytes), sha(restored.toBytes()))
            assertNull(state.entry)
        }
    }

    @Test
    fun `undo is refused when the value moved on or the window closed`() {
        val a = RuleFile.parse(original)
        val b = a.withEnabled("com.example.new", true)
        val c = b.withEnabled("com.example.reader", false)
        val undo = UndoState<RuleFile>().record(a, b, "isolated", now = 0)
        assertEquals(UndoResult.Superseded, undo.undo(c, now = 10).second)
        assertEquals(UndoResult.Expired, undo.undo(b, now = UndoState.DEFAULT_WINDOW_MILLIS).second)
        assertEquals(
            UndoResult.NothingToUndo,
            undo
                .undo(b, now = 10)
                .first
                .undo(b, now = 10)
                .second,
        )
        assertNull(undo.available(-1))
    }

    @Test
    fun `only the latest change is offered, and a no-op change records nothing`() {
        val a = RuleFile.parse(original)
        val b = a.withEnabled("com.example.new", true)
        val c = b.withEnabled("com.example.new", false)
        val undo = UndoState<RuleFile>().record(a, b, "first", 0).record(b, c, "second", 100)
        assertEquals("second", undo.available(200)?.message)
        assertEquals(b, assertIs<UndoResult.Restored<RuleFile>>(undo.undo(c, 200).second).value)
        assertSame(undo, undo.record(c, RuleFile.parse(c.toBytes()), "nothing", 300))
    }
}
