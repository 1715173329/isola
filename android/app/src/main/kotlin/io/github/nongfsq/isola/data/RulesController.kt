package io.github.nongfsq.isola.data

import io.github.nongfsq.isola.core.root.RootGateway
import io.github.nongfsq.isola.core.root.RootUnavailableException
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.core.sirm.BackendKind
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
 * - **Optimistic.** [edit] changes [RulesState.file] in the same frame, then a pump
 *   commits it through `sirm.sh commit`, checks the backend, reloads it and verifies the
 *   load: *Applying*, then *Applied*, *Stopped* (saved, backend not running) or
 *   *Not applied* (the edit is kept; [retry] runs it again).
 * - **One write in flight** (ADR-0002 decision 4). A new edit while one applies is refused
 *   with [RulesEvent.Busy]; [undo] is never refused, and the pump picks it up.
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
) {
    private val calls = RootCalls(gateway)
    private val mutableState = MutableStateFlow(RulesState())
    private val mutableEvents = MutableSharedFlow<RulesEvent>(extraBufferCapacity = EVENT_BUFFER)
    private val cached = CachedEdits()
    private var undoState = UndoState<RuleFile>()
    private var pump: Job? = null
    private var reading: Job? = null
    private var hold: Job? = null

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
     * Applies [edit] to the file the screens show. Returns false when nothing changed or the
     * edit was refused (a change is still applying, or there are no rules to edit).
     */
    fun edit(edit: RuleEdit): Boolean {
        val s = mutableState.value
        val before = s.file?.takeIf { s.phase == RulesPhase.Live || s.phase == RulesPhase.Cached } ?: return false
        val busy = applying
        if (busy) mutableEvents.tryEmit(RulesEvent.Busy)
        val after = if (busy) before else edit.transform(before)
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

    /** **Retry** after *Not applied*: writes the kept edit again, or reloads when the file is already saved. */
    fun retry() {
        val s = mutableState.value
        if (applying || !s.live) return
        if (s.file != s.disk) startPump() else restartBackend()
    }

    /** **Start** / **Reload rules**: asks the backend to load the file on disk. */
    fun restartBackend() {
        val s = mutableState.value
        val disk = s.disk ?: return
        if (applying || !s.live) return
        pump =
            scope.launch {
                setApply(ApplyStatus.Applying)
                val status = guarded { reloadStep(disk, startStopped = true) } ?: return@launch
                finish(status)
            }
    }

    private fun onRead(read: LiveRead) {
        val s = mutableState.value
        mutableState.value =
            when (read) {
                is LiveRead.NoRoot -> s.dropped(RulesPhase.NoRoot(read.reason))
                LiveRead.NoFile -> s.dropped(RulesPhase.NoFile)
                is LiveRead.Invalid -> s.dropped(RulesPhase.Invalid(read.reason))
                is LiveRead.Ok -> fromLive(s, read)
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

    /** Writes [RulesState.file] until it is the file on disk (Undo can change it mid-flight). */
    private suspend fun runPump() {
        setApply(ApplyStatus.Applying)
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
        val outcome = guarded { calls.commit(sha, target) } ?: return null
        val saved =
            when (outcome) {
                CommitOutcome.Conflict -> {
                    onConflict()
                    false
                }

                is CommitOutcome.Failed -> {
                    fail(outcome.reason)
                    false
                }

                is CommitOutcome.Saved -> {
                    mutableState.update { it.copy(disk = target, diskSha = outcome.newSha) }
                    true
                }
            }
        val status = if (saved) guarded { reloadStep(target, startStopped = false) } else null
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
        when (val read = calls.read()) {
            is LiveRead.Ok -> {
                mutableState.update {
                    it.copy(
                        file = read.file,
                        disk = read.file,
                        diskSha = read.sha,
                        backend = read.backend,
                        changedElsewhere = true,
                        apply = ApplyStatus.Idle,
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
    }
}
