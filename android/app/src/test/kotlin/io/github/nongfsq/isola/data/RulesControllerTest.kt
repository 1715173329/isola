package io.github.nongfsq.isola.data

import io.github.nongfsq.isola.core.engine.EnginePending
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.core.sirm.BackendKind
import io.github.nongfsq.isola.ui.components.PillState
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
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The apply pipeline against [FakeRoot]: optimistic edit, commit, reload, Undo, conflicts, B11. */
class RulesControllerTest {
    private val original =
        """{"packages":[{"mount_dirs":{"flags":0},"package_name":"com.example.notes","enabled":false,"user_id":0},""" +
            """{"mount_dirs":{"flags":0},"package_name":"com.example.reader","enabled":true,"user_id":0}],""" +
            """"mount_dirs_templates":[]}""" + "\n"

    private fun isolate(
        name: String,
        on: Boolean = true,
    ) = Edits.setIsolated(name, on, "$name ${if (on) "isolated" else "sees all storage again"}")

    private class Harness(
        val root: FakeRoot,
        val scope: CoroutineScope,
        batchMillis: Long,
    ) {
        var now = 0L
        val rules = RulesController(root, scope, { now }, appliedHoldMillis = 60_000, batchMillis = batchMillis)
        val events = mutableListOf<RulesEvent>()

        init {
            scope.launch(start = CoroutineStart.UNDISPATCHED) { rules.events.collect { events += it } }
        }

        suspend fun settle() {
            repeat(SETTLE_YIELDS) { yield() }
            while (rules.applying) yield()
            repeat(SETTLE_YIELDS) { yield() }
        }

        suspend fun live() {
            rules.refresh()
            settle()
        }

        val state get() = rules.state.value
    }

    private fun run(
        initial: String? = original,
        batchMillis: Long = 0,
        body: suspend Harness.() -> Unit,
    ) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        try {
            Harness(FakeRoot(initial), scope, batchMillis).body()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `a toggle commits the edited bytes against the read SHA, reloads, and shows Applied`() =
        run {
            live()
            val before = root.sha
            assertTrue(rules.edit(isolate("com.example.notes")))
            assertTrue(state.file?.rule("com.example.notes")?.enabled == true, "flips in the same frame")
            settle()
            val expected = RuleFile.parse(original.toByteArray()).withEnabled("com.example.notes", true).toBytes()
            assertEquals(before, root.commits.single().first)
            assertContentEquals(expected, root.commits.single().second)
            assertContentEquals(expected, root.disk)
            assertEquals(listOf(2), root.reloads)
            assertEquals(ApplyStatus.Applied, state.apply)
            assertEquals(PillState.Applied, state.pill)
            assertEquals(root.sha, state.diskSha)
            assertEquals(RulesEvent.Changed("com.example.notes isolated", savedOnly = null), events.single())
        }

    @Test
    fun `with the engine stopped the change is saved, not reloaded, and the text says so`() =
        run {
            root.engineRunning = false
            live()
            rules.edit(isolate("com.example.notes"))
            settle()
            assertEquals(1, root.commits.size)
            assertTrue(root.reloads.isEmpty())
            assertEquals(ApplyStatus.Saved, state.apply)
            assertEquals(PillState.Stopped, state.pill)
            assertEquals(BackendKind.ENGINE, (events.single() as RulesEvent.Changed).savedOnly)
        }

    @Test
    fun `Undo restores the previous file byte for byte`() =
        run {
            live()
            rules.edit(isolate("com.example.notes"))
            settle()
            now = 4_000
            rules.undo()
            settle()
            assertContentEquals(original.toByteArray(), root.disk)
            assertEquals(2, root.commits.size)
            assertEquals(RulesEvent.Undone, events.last())
            assertEquals(ApplyStatus.Applied, state.apply)
        }

    @Test
    fun `Undo is refused after its window`() =
        run {
            live()
            rules.edit(isolate("com.example.notes"))
            settle()
            now = 5_000
            rules.undo()
            settle()
            assertEquals(1, root.commits.size)
        }

    @Test
    fun `Undo while the change is still writing ends on the original file`() =
        run {
            live()
            root.commitGate = CompletableDeferred()
            rules.edit(isolate("com.example.notes"))
            yield()
            rules.undo()
            root.commitGate?.complete(Unit)
            settle()
            assertContentEquals(original.toByteArray(), root.disk)
            assertTrue(state.file == state.disk)
        }

    @Test
    fun `quick successive toggles are written in one commit`() =
        run(batchMillis = 100) {
            live()
            assertTrue(rules.edit(isolate("com.example.notes")))
            assertTrue(rules.edit(isolate("com.example.reader", on = false)))
            settle()
            val expected =
                RuleFile
                    .parse(original.toByteArray())
                    .withEnabled("com.example.notes", true)
                    .withEnabled("com.example.reader", false)
                    .toBytes()
            assertEquals(1, root.commits.size)
            assertContentEquals(expected, root.disk)
            assertEquals(1, root.reloads.size)
            assertEquals(ApplyStatus.Applied, state.apply)
            assertEquals(2, events.count { it is RulesEvent.Changed })
        }

    @Test
    fun `a change made while one writes joins the next commit, and is never refused`() =
        run {
            live()
            root.commitGate = CompletableDeferred()
            rules.edit(isolate("com.example.notes"))
            yield()
            assertTrue(rules.edit(isolate("com.example.reader", on = false)))
            root.commitGate?.complete(Unit)
            settle()
            assertEquals(2, root.commits.size)
            val after = RuleFile.parse(root.disk!!)
            assertEquals(true, after.rule("com.example.notes")?.enabled)
            assertEquals(false, after.rule("com.example.reader")?.enabled)
            assertTrue(state.file == state.disk)
            assertEquals(ApplyStatus.Applied, state.apply)
        }

    @Test
    fun `a conflict overwrites nothing, re-reads and raises the banner`() =
        run {
            live()
            val elsewhere =
                original.replace(
                    "\"com.example.reader\",\"enabled\":true",
                    "\"com.example.reader\",\"enabled\":false",
                )
            root.disk = elsewhere.toByteArray()
            rules.edit(isolate("com.example.notes"))
            settle()
            assertContentEquals(elsewhere.toByteArray(), root.disk)
            assertTrue(state.changedElsewhere)
            assertEquals(false, state.file?.rule("com.example.notes")?.enabled)
            assertEquals(root.sha, state.diskSha)
            assertTrue(RulesEvent.Conflict in events)
            assertNull(state.pill)
        }

    @Test
    fun `a failed write rolls back with the reason, and Retry writes it again`() =
        run {
            live()
            root.failNextCommit = "temp file write failed"
            rules.edit(isolate("com.example.notes"))
            settle()
            assertEquals(ApplyStatus.NotApplied("temp file write failed"), state.apply)
            assertEquals(false, state.file?.rule("com.example.notes")?.enabled, "rolled back")
            assertTrue(state.file == state.disk)
            assertContentEquals(original.toByteArray(), root.disk)
            assertEquals(RulesEvent.Failed("temp file write failed"), events.last())
            rules.retry()
            settle()
            assertEquals(ApplyStatus.Applied, state.apply)
            assertEquals(true, RuleFile.parse(root.disk!!).rule("com.example.notes")?.enabled)
            assertEquals(true, state.file?.rule("com.example.notes")?.enabled)
        }

    @Test
    fun `Retry after a rollback writes nothing when the file changed since`() =
        run {
            live()
            root.failNextCommit = "temp file write failed"
            rules.edit(isolate("com.example.notes"))
            settle()
            val elsewhere =
                original.replace(
                    "\"com.example.reader\",\"enabled\":true",
                    "\"com.example.reader\",\"enabled\":false",
                )
            root.disk = elsewhere.toByteArray()
            rules.refresh()
            settle()
            rules.retry()
            settle()
            assertEquals(1, root.commits.size)
            assertContentEquals(elsewhere.toByteArray(), root.disk)
            assertEquals(ApplyStatus.Idle, state.apply)
        }

    @Test
    fun `a write that may have landed is read again instead of trusted`() =
        run {
            live()
            root.failNextCommit = "late failure"
            root.failWritten = true
            rules.edit(isolate("com.example.notes"))
            settle()
            assertEquals(ApplyStatus.NotApplied("late failure"), state.apply)
            assertEquals(root.sha, state.diskSha)
            assertEquals(true, state.file?.rule("com.example.notes")?.enabled, "the file on disk has it")
            assertTrue(state.file == state.disk)
        }

    @Test
    fun `the root process dying mid-write rolls back and re-reads`() =
        run {
            live()
            root.dieInNextCommit = true
            rules.edit(isolate("com.example.notes"))
            settle()
            assertEquals(RulesEvent.Failed("the root service died"), events.last())
            assertEquals(root.sha, state.diskSha)
            assertTrue(state.file == state.disk)
        }

    @Test
    fun `a turned-off engine that still runs stays the backend and is pending`() =
        run {
            root.pending = "disable"
            live()
            assertEquals(BackendKind.ENGINE, state.backend?.kind)
            assertEquals(true, state.backend?.running)
            assertEquals(EnginePending.DISABLE, state.backend?.pending)
            assertNull(state.pill)
        }

    @Test
    fun `a rule the engine doesn't activate is Not applied, and Retry reloads only`() =
        run {
            live()
            root.notActive["com.example.notes"] = "shadowed"
            rules.edit(isolate("com.example.notes"))
            settle()
            // The engine gave no reason ("-"), so the state names the problem.
            assertEquals(ApplyStatus.NotApplied("Not active: com.example.notes (shadowed)"), state.apply)
            root.notActive.clear()
            rules.retry()
            settle()
            assertEquals(1, root.commits.size)
            assertEquals(2, root.reloads.size)
            assertEquals(ApplyStatus.Applied, state.apply)
        }

    @Test
    fun `B11 - a flip on the snapshot commits after the live read`() =
        run {
            rules.showCached(original.toByteArray(), FakeRoot.sha(original.toByteArray()), BackendKind.ENGINE)
            assertEquals(RulesPhase.Cached, state.phase)
            assertEquals(PillState.Loading, state.pill)
            assertTrue(rules.edit(isolate("com.example.notes")))
            assertTrue(root.commits.isEmpty())
            live()
            assertEquals(1, root.commits.size)
            assertEquals(true, RuleFile.parse(root.disk!!).rule("com.example.notes")?.enabled)
            assertEquals(ApplyStatus.Applied, state.apply)
        }

    @Test
    fun `B11 - a change to another rule since the snapshot is kept`() =
        run {
            rules.showCached(original.toByteArray(), FakeRoot.sha(original.toByteArray()), BackendKind.ENGINE)
            rules.edit(isolate("com.example.notes"))
            val elsewhere =
                original.replace(
                    "\"com.example.reader\",\"enabled\":true",
                    "\"com.example.reader\",\"enabled\":false",
                )
            root.disk = elsewhere.toByteArray()
            live()
            val after = RuleFile.parse(root.disk!!)
            assertEquals(true, after.rule("com.example.notes")?.enabled)
            assertEquals(false, after.rule("com.example.reader")?.enabled)
            assertFalse(state.changedElsewhere)
        }

    @Test
    fun `B11 - the flipped rule changed since the snapshot, so the flip reverts`() =
        run {
            rules.showCached(original.toByteArray(), FakeRoot.sha(original.toByteArray()), BackendKind.ENGINE)
            rules.edit(isolate("com.example.reader", on = false))
            // Someone gave the reader a shared folder since the snapshot.
            val elsewhere =
                original.replace(
                    "{\"flags\":0},\"package_name\":\"com.example.reader\"",
                    "{\"flags\":1,\"template_ids\":[\"BUILT_IN_PHOTOS\"]},\"package_name\":\"com.example.reader\"",
                )
            root.disk = elsewhere.toByteArray()
            live()
            assertTrue(root.commits.isEmpty())
            assertTrue(state.changedElsewhere)
            assertEquals(true, state.file?.rule("com.example.reader")?.enabled)
        }

    @Test
    fun `no root, no file and an invalid file each get their phase`() {
        run {
            root.rootDenied = true
            live()
            assertIs<RulesPhase.NoRoot>(state.phase)
        }
        run(initial = null) {
            live()
            assertEquals(RulesPhase.NoFile, state.phase)
        }
        run(initial = "{\"packages\":[") {
            live()
            assertIs<RulesPhase.Invalid>(state.phase)
        }
    }

    private companion object {
        const val SETTLE_YIELDS = 20
    }
}
