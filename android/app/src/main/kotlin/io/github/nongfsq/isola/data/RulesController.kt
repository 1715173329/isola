package io.github.nongfsq.isola.data

import io.github.nongfsq.isola.core.root.RootGateway
import io.github.nongfsq.isola.core.root.RootUnavailableException
import io.github.nongfsq.isola.core.root.RulesRead
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.core.sirm.BackendKind
import io.github.nongfsq.isola.core.sirm.BackendStatus
import io.github.nongfsq.isola.core.sirm.CommitOutcome
import io.github.nongfsq.isola.core.undo.UndoResult
import io.github.nongfsq.isola.core.undo.UndoState
import io.github.nongfsq.isola.ui.theme.IsolaMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The one place the rule file changes (ADR-0001 data flow 4; design "Feedback"). Every
 * screen edits through [edit] and reads [state]; NA3's screens use the same calls.
 *
 * - **Optimistic** (ADR-0002 Amendment 1). [edit] changes [RulesState.file] in the same
 *   frame, then a pump commits it (the root side's `RuleWriter`), checks the backend,
 *   reloads it and verifies the load: *Applying*, then *Applied*, *Stopped* (saved, backend
 *   not running) or *Not applied*.
 * - **Batched.** The pump waits [batchMillis] before its first commit, and every edit made
 *   while it runs joins its next commit, so quick successive toggles write once. Edits are
 *   never refused. One write is in flight at a time (ADR-0002 decision 4).
 * - **Rolled back.** A failed write puts the switches back to the file on disk and says why;
 *   [retry] writes the same change again if the file on disk is still the one it failed on.
 *   A failed load keeps the saved file, and [retry] reloads.
 * - **Conflicts** re-read the file, drop the edit and raise *Rules changed elsewhere*.
 * - **Undo** restores the previous file byte for byte, for 5 s ([UndoState]).
 * - **Cached first frame** (B11): edits on the snapshot wait in [CachedEdits].
 *
 * Confined: call it from the main thread, and give it a main-thread [scope]. The root
 * calls switch threads themselves.
 */
@Suppress("TooManyFunctions") // One state machine; splitting it would spread its single-thread invariants.
class RulesController(
    gateway: RootGateway,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val appliedHoldMillis: Long = IsolaMotion.APPLIED_HOLD_MILLIS,
    private val batchMillis: Long = BATCH_MILLIS,
    /** Told of every edit the pump saved (NA3.d: "Restart apps after a change"). */
    private val onApplied: AppliedHook = AppliedHook.None,
) {
    private val calls = RootCalls(gateway)
    private val mutableState = MutableStateFlow(RulesState())
    private val mutableEvents = MutableSharedFlow<RulesEvent>(extraBufferCapacity = EVENT_BUFFER)
    private val cached = CachedEdits()
    private var undoState = UndoState<RuleFile>()
    private var pump: Job? = null
    private var reading: Job? = null
    private var hold: Job? = null

    /** The change a failed write rolled back, and the disk file it was made on, for [retry]. */
    private var rolledBack: Pair<RuleFile, RuleFile>? = null

    val state: StateFlow<RulesState> = mutableState.asStateFlow()
    val events: SharedFlow<RulesEvent> = mutableEvents.asSharedFlow()

    val applying: Boolean get() = pump?.isActive == true

    /** Shows the last snapshot until the live read answers. Ignored once anything else showed. */
    fun showCached(
        bytes: ByteArray,
        sha: String,
        kind: BackendKind?,
    ) {
        if (mutableState.value.phase != RulesPhase.Starting) return
        val file = runCatching { RuleFile.parse(bytes) }.getOrNull() ?: return
        mutableState.value = RulesState(RulesPhase.Cached, file, file, sha, backendKind = kind)
    }

    /**
     * Reads the file and the backend. Skipped while a change applies or an unapplied edit
     * is kept, so nothing pending is lost (as in 2.1).
     */
    fun refresh(): Job? {
        val s = mutableState.value
        val busy = reading?.isActive == true || applying || (s.live && s.file != s.disk)
        if (busy) return null
        return scope.launch { onRead(calls.read()) }.also { reading = it }
    }

    /** **Reload** on the *Rules changed elsewhere* banner. */
    fun reloadFromDisk(): Job? {
        mutableState.update { it.copy(changedElsewhere = false) }
        return refresh()
    }

    /**
     * Applies [edit] to the file the screens show. Returns false when nothing changed or there
     * are no rules to edit yet.
     */
    fun edit(edit: RuleEdit): Boolean {
        val s = mutableState.value
        val before = s.file?.takeIf { s.phase == RulesPhase.Live || s.phase == RulesPhase.Cached } ?: return false
        val after = edit.transform(before)
        val changed = after != before
        if (changed) record(s, before, after, edit)
        return changed
    }

    private fun record(
        s: RulesState,
        before: RuleFile,
        after: RuleFile,
        edit: RuleEdit,
    ) {
        undoState = undoState.record(before, after, edit.message, clock())
        rolledBack = null
        if (s.phase == RulesPhase.Cached) cached.add(edit)
        mutableState.value = s.copy(file = after, changedElsewhere = false)
        val savedOnly = s.backend?.takeIf { !it.running }?.kind
        mutableEvents.tryEmit(RulesEvent.Changed(edit.message, savedOnly))
        if (s.live) startPump()
    }

    /** **Undo** in the snackbar: restores the file before the last change, if nothing replaced it. */
    fun undo() {
        val s = mutableState.value
        val current = s.file ?: return
        val (next, result) = undoState.undo(current, clock())
        undoState = next
        if (result !is UndoResult.Restored) return
        if (s.phase == RulesPhase.Cached) cached.dropLast()
        mutableState.value = s.copy(file = result.value)
        mutableEvents.tryEmit(RulesEvent.Undone)
        if (s.live) startPump()
    }

    /**
     * **Retry** after *Not applied*: writes the rolled-back change again (only on the disk file
     * it failed on, so nothing written elsewhere since is overwritten), or reloads when the file
     * is already saved.
     */
    fun retry() {
        val s = mutableState.value
        if (applying || !s.live) return
        val again = rolledBack
        rolledBack = null
        when {
            again != null && again.second == s.disk -> {
                mutableState.value = s.copy(file = again.first)
                startPump()
            }

            again != null -> {
                setApply(ApplyStatus.Idle)
            }

            s.file != s.disk -> {
                startPump()
            }

            else -> {
                restartBackend()
            }
        }
    }

    /** **Start** / **Reload rules**: asks the backend to load the file on disk. The job ends when it has answered. */
    fun restartBackend(): Job? {
        val s = mutableState.value
        val disk = s.disk
        if (disk == null || applying || !s.live) return null
        hold?.cancel()
        return scope
            .launch {
                setApply(ApplyStatus.Applying)
                val status = guarded { reloadStep(disk, startStopped = true) } ?: return@launch
                finish(status)
            }.also { pump = it }
    }

    /** Shows a screen's own message in the snackbar (through [events]). */
    fun notice(
        text: String,
        action: String? = null,
        onAction: (() -> Unit)? = null,
    ) {
        mutableEvents.tryEmit(RulesEvent.Notice(text, action, onAction))
    }

    /**
     * A write that is not an edit of [RulesState.file]: restoring a backup (S7), or creating the
     * rule file when there is none (roadmap S4). [write] gets the SHA of the file on disk (`none`
     * without one) and writes through the root side's `RuleWriter`. Then the file is read again
     * and the backend loads it, as after an edit: *Applying*, then *Applied*, *Saved* or *Not
     * applied*. A conflict re-reads and raises *Rules changed elsewhere*. Undo of the last edit
     * no longer applies; [onSaved] gets the outcome, for the caller's own Undo. A failure shows
     * [failText] of its reason.
     *
     * Returns null, and writes nothing, while a change applies or an edit isn't saved yet.
     */
    fun write(
        failText: (String) -> String,
        onSaved: (CommitOutcome.Saved) -> Unit = {},
        write: suspend (expectedSha: String) -> CommitOutcome,
    ): Job? {
        val s = mutableState.value
        val ready = (s.live && s.diskSha != null && s.file == s.disk) || s.phase == RulesPhase.NoFile
        if (applying || !ready) return null
        hold?.cancel()
        val sha = s.diskSha ?: RulesRead.NO_FILE_SHA
        return scope.launch { externalWrite(sha, failText, onSaved, write) }.also { pump = it }
    }

    private suspend fun externalWrite(
        sha: String,
        failText: (String) -> String,
        onSaved: (CommitOutcome.Saved) -> Unit,
        write: suspend (expectedSha: String) -> CommitOutcome,
    ) {
        setApply(ApplyStatus.Applying)
        val outcome =
            try {
                write(sha)
            } catch (e: RootUnavailableException) {
                // The root process went away mid-write: the file may or may not have changed.
                CommitOutcome.Failed(e.message.orEmpty(), written = true)
            }
        undoState = UndoState()
        rolledBack = null
        when (outcome) {
            CommitOutcome.Conflict -> {
                onConflict()
            }

            is CommitOutcome.Failed -> {
                setApply(ApplyStatus.NotApplied(outcome.reason))
                mutableEvents.tryEmit(RulesEvent.Notice(failText(outcome.reason)))
                if (outcome.written) reread(changedElsewhere = false, ApplyStatus.NotApplied(outcome.reason))
            }

            is CommitOutcome.Saved -> {
                afterExternalWrite(outcome, onSaved)
            }
        }
    }

    private suspend fun afterExternalWrite(
        saved: CommitOutcome.Saved,
        onSaved: (CommitOutcome.Saved) -> Unit,
    ) {
        val read = calls.read()
        if (read !is LiveRead.Ok) {
            onRead(read)
            return
        }
        mutableState.update {
            it.copy(
                phase = RulesPhase.Live,
                file = read.file,
                disk = read.file,
                diskSha = read.sha,
                backend = read.backend,
                backendKind = read.backend.kind,
                engine = read.engine ?: it.engine,
                changedElsewhere = false,
            )
        }
        onSaved(saved)
        val status = guarded { reloadStep(read.file, startStopped = false) } ?: return
        finish(status)
    }

    private fun onRead(read: LiveRead) {
        val s = mutableState.value
        mutableState.value =
            when (read) {
                is LiveRead.NoRoot -> {
                    s.dropped(RulesPhase.NoRoot(read.reason))
                }

                is LiveRead.NoFile -> {
                    s
                        .dropped(
                            RulesPhase.NoFile,
                        ).copy(backend = read.backend, backendKind = read.backend.kind)
                }

                is LiveRead.Invalid -> {
                    s.dropped(RulesPhase.Invalid(read.reason))
                }

                is LiveRead.Ok -> {
                    fromLive(s, read)
                }
            }
        if (mutableState.value.let { it.live && it.file != it.disk }) startPump()
    }

    private fun RulesState.dropped(phase: RulesPhase): RulesState {
        cached.clear()
        undoState = UndoState()
        return copy(phase = phase, file = null, disk = null, diskSha = null, apply = ApplyStatus.Idle)
    }

    private fun fromLive(
        s: RulesState,
        read: LiveRead.Ok,
    ): RulesState {
        val live =
            s.copy(
                phase = RulesPhase.Live,
                file = read.file,
                disk = read.file,
                diskSha = read.sha,
                backend = read.backend,
                backendKind = read.backend.kind,
                engine = read.engine ?: s.engine,
            )
        val rebase = if (s.phase == RulesPhase.Cached) cached.rebase(s.disk, read.file) else CachedEdits.Rebase.Nothing
        return when (rebase) {
            CachedEdits.Rebase.Nothing -> {
                live
            }

            CachedEdits.Rebase.Dropped -> {
                // B11: a touched rule changed since the snapshot. Revert the flip; overwrite nothing.
                undoState = UndoState()
                live.copy(changedElsewhere = true)
            }

            is CachedEdits.Rebase.Replayed -> {
                undoState = UndoState<RuleFile>().record(rebase.beforeLast, rebase.after, rebase.message, clock())
                live.copy(file = rebase.after)
            }
        }
    }

    private fun startPump() {
        if (applying) return
        hold?.cancel()
        pump = scope.launch { runPump() }
    }

    /** Writes [RulesState.file] until it is the file on disk (edits and Undo can change it mid-flight). */
    private suspend fun runPump() {
        setApply(ApplyStatus.Applying)
        if (batchMillis > 0) delay(batchMillis)
        var status: ApplyStatus = ApplyStatus.Idle
        var target = pendingTarget()
        while (target != null) {
            // Null: a conflict or failure ended the pump and already set the state.
            status = writeOnce(target) ?: break
            target = pendingTarget()
        }
        if (target == null) finish(status)
    }

    private fun pendingTarget(): RuleFile? {
        val s = mutableState.value
        return s.file?.takeIf { it != s.disk && s.diskSha != null }
    }

    /** One commit, then the reload. Returns the status, or null when the pump must stop. */
    private suspend fun writeOnce(target: RuleFile): ApplyStatus? {
        val sha = mutableState.value.diskSha ?: return null
        val before = mutableState.value.disk
        val outcome =
            try {
                calls.commit(sha, target)
            } catch (e: RootUnavailableException) {
                // The root process went away mid-write: the file may or may not have changed.
                CommitOutcome.Failed(e.message.orEmpty(), written = true)
            }
        val saved =
            when (outcome) {
                CommitOutcome.Conflict -> {
                    onConflict()
                    false
                }

                is CommitOutcome.Failed -> {
                    rollBack(target, outcome)
                    false
                }

                is CommitOutcome.Saved -> {
                    mutableState.update { it.copy(disk = target, diskSha = outcome.newSha) }
                    true
                }
            }
        val status = if (saved) guarded { reloadStep(target, startStopped = false) } else null
        if (before != null && status != null && status !is ApplyStatus.NotApplied) {
            onApplied.applied(before, target, loaded = status == ApplyStatus.Applied, mutableState.value.backend)
        }
        return status?.takeIf { it !is ApplyStatus.NotApplied }
    }

    /**
     * Checks the backend, then reloads [file] and verifies the load. A stopped backend is
     * left alone after a write (the file applies when it starts), as in 2.1.
     */
    private suspend fun reloadStep(
        file: RuleFile,
        startStopped: Boolean,
    ): ApplyStatus {
        val backend = calls.backend()
        mutableState.update { it.copy(backend = backend, backendKind = backend.kind) }
        if (!backend.running && !startStopped) return ApplyStatus.Saved
        val result = calls.reload(file, backend.kind)
        if (startStopped) {
            val after = calls.backend()
            mutableState.update { it.copy(backend = after) }
        }
        return when (result) {
            is ReloadResult.Applied -> {
                mutableState.update { it.copy(engine = result.engine ?: it.engine) }
                ApplyStatus.Applied
            }

            is ReloadResult.NotApplied -> {
                mutableState.update { it.copy(engine = result.engine ?: it.engine) }
                fail(result.reason)
                ApplyStatus.NotApplied(result.reason)
            }
        }
    }

    private suspend fun onConflict() {
        mutableEvents.tryEmit(RulesEvent.Conflict)
        undoState = UndoState()
        reread(changedElsewhere = true, ApplyStatus.Idle)
    }

    /**
     * A failed write: the switches go back to the file on disk, the reason shows with
     * **Retry**, and Undo has nothing left to undo. When the file may have changed anyway
     * ([CommitOutcome.Failed.written]), it is read again before anything else trusts it.
     */
    private suspend fun rollBack(
        target: RuleFile,
        failed: CommitOutcome.Failed,
    ) {
        undoState = UndoState()
        val disk = mutableState.value.disk
        mutableState.update { it.copy(file = it.disk) }
        fail(failed.reason)
        if (failed.written) {
            reread(changedElsewhere = false, ApplyStatus.NotApplied(failed.reason))
        } else if (disk != null) {
            rolledBack = target to disk
        }
    }

    private suspend fun reread(
        changedElsewhere: Boolean,
        apply: ApplyStatus,
    ) {
        when (val read = calls.read()) {
            is LiveRead.Ok -> {
                mutableState.update {
                    it.copy(
                        file = read.file,
                        disk = read.file,
                        diskSha = read.sha,
                        backend = read.backend,
                        changedElsewhere = changedElsewhere || it.changedElsewhere,
                        apply = apply,
                    )
                }
            }

            else -> {
                onRead(read)
            }
        }
    }

    private fun fail(reason: String) {
        setApply(ApplyStatus.NotApplied(reason))
        mutableEvents.tryEmit(RulesEvent.Failed(reason))
    }

    private fun finish(status: ApplyStatus) {
        setApply(status)
        if (status == ApplyStatus.Applied) {
            hold =
                scope.launch {
                    delay(appliedHoldMillis)
                    if (mutableState.value.apply == ApplyStatus.Applied) setApply(ApplyStatus.Idle)
                }
        }
    }

    /** Runs a root call; a lost root process turns into *Not applied* and null. */
    private suspend fun <T> guarded(block: suspend () -> T): T? =
        try {
            block()
        } catch (e: RootUnavailableException) {
            fail(e.message.orEmpty())
            null
        }

    private fun setApply(status: ApplyStatus) {
        mutableState.update { it.copy(apply = status) }
    }

    private companion object {
        const val EVENT_BUFFER = 16

        /** Long enough for a second quick tap to join the first commit; short against the Undo window. */
        const val BATCH_MILLIS = 150L
    }
}

/**
 * Told when the pump saved an edit (or an Undo): [before] was on disk, [after] is now. [loaded]
 * says the backend loaded it; otherwise it was only saved, and [backend] says why.
 * Called on the controller's thread; it must not block.
 */
fun interface AppliedHook {
    fun applied(
        before: RuleFile,
        after: RuleFile,
        loaded: Boolean,
        backend: BackendStatus?,
    )

    companion object {
        val None: AppliedHook = AppliedHook { _, _, _, _ -> }
    }
}
