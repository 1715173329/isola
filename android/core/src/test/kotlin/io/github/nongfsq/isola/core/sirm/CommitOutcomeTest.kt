package io.github.nongfsq.isola.core.sirm

import kotlin.test.Test
import kotlin.test.assertEquals

/** How a `commit` reply is read (ADR-0002 "Consequences"; sirm-contract §2, §4). */
class CommitOutcomeTest {
    private fun outcome(
        exit: Int,
        text: String,
    ) = CommitOutcome.from(SirmReply.parse(exit, text))

    @Test
    fun saved() {
        val backup = "/data/adb/storage_isolation_rule_manager/backups/configuration-20261129-101500.json"
        assertEquals(CommitOutcome.Saved("ab12", backup), outcome(0, "BACKUP=$backup\nNEW_SHA=ab12\nOK=1\n"))
        assertEquals(CommitOutcome.Saved("ab12", null), outcome(0, "NEW_SHA=ab12\nOK=1\n"))
    }

    @Test
    fun `CONFLICT=1 is the only conflict signal`() {
        assertEquals(CommitOutcome.Conflict, outcome(1, "CONFLICT=1\nERROR=configuration.json changed on disk\n"))
        assertEquals(
            CommitOutcome.Failed("configuration.json changed on disk", written = false),
            outcome(1, "ERROR=configuration.json changed on disk\n"),
        )
    }

    @Test
    fun `other failures say whether the file changed`() {
        assertEquals(CommitOutcome.Failed("size mismatch", written = false), outcome(1, "ERROR=size mismatch\n"))
        assertEquals(CommitOutcome.Failed("late", written = true), outcome(1, "NEW_SHA=ab12\nERROR=late\n"))
        assertEquals(CommitOutcome.Failed("sirm.sh exited with 127", written = false), outcome(127, ""))
        assertEquals(CommitOutcome.Failed("sirm.sh exited with 0", written = false), outcome(0, "OK=1\n"))
    }
}
