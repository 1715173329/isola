package io.github.nongfsq.isola.data

import io.github.nongfsq.isola.core.rules.NewRuleFile
import io.github.nongfsq.isola.core.sirm.BackendKind
import io.github.nongfsq.isola.core.sirm.CommitOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [RulesController.write]: restoring a backup (S7) and creating the rule file (roadmap S4). */
class ExternalWriteTest {
    private val original =
        """{"packages":[{"mount_dirs":{"flags":0},"package_name":"com.example.reader","enabled":true,"user_id":0}],""" +
            """"mount_dirs_templates":[]}""" + "\n"
    private val backup =
        """{"packages":[{"mount_dirs":{"flags":0},"package_name":"com.example.reader","enabled":false,""" +
            """"user_id":0}],""" +
            """"mount_dirs_templates":[]}""" + "\n"

    private class Harness(
        val root: FakeRoot,
        val scope: CoroutineScope,
    ) {
        val rules = RulesController(root, scope, { 0L }, appliedHoldMillis = 60_000, batchMillis = 0)
        val events = mutableListOf<RulesEvent>()

        init {
            scope.launch(start = CoroutineStart.UNDISPATCHED) { rules.events.collect { events += it } }
        }

        suspend fun settle() {
            repeat(SETTLE) { yield() }
            while (rules.applying) yield()
            repeat(SETTLE) { yield() }
        }

        val state get() = rules.state.value
    }

    private fun run(
        initial: String?,
        body: suspend Harness.() -> Unit,
    ) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        try {
            Harness(FakeRoot(initial), scope)
                .also {
                    it.rules.refresh()
                    it.settle()
                }.body()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `a restore writes against the disk sha, re-reads, reloads and reports the new backup`() =
        run(original) {
            val sha = root.sha
            var saved: CommitOutcome.Saved? = null
            val job =
                rules.write(
                    { "fail $it" },
                    { saved = it },
                ) { expected -> root.commit(expected, backup.toByteArray()) }
            assertNotNull(job)
            settle()
            assertEquals(sha, root.commits.single().first)
            assertContentEquals(backup.toByteArray(), root.disk)
            assertEquals(root.sha, state.diskSha)
            assertEquals(false, state.file?.rule("com.example.reader")?.enabled)
            assertEquals(ApplyStatus.Applied, state.apply)
            assertEquals(1, root.reloads.size)
            assertNotNull(saved?.backup)
        }

    @Test
    fun `a conflicting restore overwrites nothing and raises changed elsewhere`() =
        run(original) {
            root.disk = backup.toByteArray()
            rules.write({ "fail $it" }) { expected -> root.commit(expected, "{}".toByteArray()) }
            settle()
            assertContentEquals(backup.toByteArray(), root.disk)
            assertTrue(state.changedElsewhere)
            assertTrue(events.any { it is RulesEvent.Conflict })
        }

    @Test
    fun `a failed write says why with the caller's text and keeps the file`() =
        run(original) {
            root.failNextCommit = "cannot read the backup"
            rules.write({ "Couldn't restore: $it" }) { expected -> root.commit(expected, backup.toByteArray()) }
            settle()
            assertIs<ApplyStatus.NotApplied>(state.apply)
            assertEquals("Couldn't restore: cannot read the backup", (events.last() as RulesEvent.Notice).text)
            assertTrue(root.reloads.isEmpty())
        }

    @Test
    fun `S4 - with the engine and no file, create writes the new file with sha none and goes live`() =
        run(null) {
            assertEquals(RulesPhase.NoFile, state.phase)
            assertEquals(BackendKind.ENGINE, state.backend?.kind)
            assertTrue(state.engineBackend)
            rules.write({ "fail $it" }) { expected -> root.commit(expected, NewRuleFile.bytes()) }
            settle()
            assertEquals("none", root.commits.single().first)
            assertContentEquals(NewRuleFile.bytes(), root.disk)
            assertEquals(RulesPhase.Live, state.phase)
            assertEquals(3, state.file?.templates?.size)
        }

    @Test
    fun `nothing is written while a change applies`() =
        run(original) {
            root.commitGate = CompletableDeferred()
            rules.edit(Edits.setIsolated("com.example.reader", false, "off"))
            repeat(SETTLE) { yield() }
            assertTrue(rules.applying)
            assertNull(rules.write({ it }) { expected -> root.commit(expected, backup.toByteArray()) })
            assertNull(rules.restartBackend())
            root.commitGate?.complete(Unit)
            settle()
            assertEquals(1, root.commits.size)
        }

    private companion object {
        const val SETTLE = 20
    }
}
