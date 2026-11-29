package io.github.nongfsq.isola.data

import io.github.nongfsq.isola.core.engine.EngineSnapshot
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.core.sirm.BackendKind
import io.github.nongfsq.isola.core.sirm.BackendStatus
import io.github.nongfsq.isola.ui.components.PillState

/** Where the rule data comes from. Screens pick their whole-screen state from it. */
sealed interface RulesPhase {
    /** Nothing to show yet: no snapshot, no live read. Skeleton rows. */
    data object Starting : RulesPhase

    /** The cached snapshot is showing; the live read hasn't answered (addendum B11). */
    data object Cached : RulesPhase

    data object Live : RulesPhase

    /**
     * No rule file: S8 "Storage Isolation not found", or, when the engine is the backend, the
     * offer to create one ([RulesState.backend] is set; roadmap S4).
     */
    data object NoFile : RulesPhase

    /** The rule file isn't valid JSON: S8 with the reason. */
    data class Invalid(
        val reason: String,
    ) : RulesPhase

    /** Root was denied or the root service didn't start: S8b. */
    data class NoRoot(
        val reason: String,
    ) : RulesPhase
}

/** The apply pipeline (design "Feedback"). */
sealed interface ApplyStatus {
    data object Idle : ApplyStatus

    data object Applying : ApplyStatus

    /** Every rule loaded; shown for a moment, then [Idle]. */
    data object Applied : ApplyStatus

    /** Saved, but the backend isn't running, so nothing was loaded. */
    data object Saved : ApplyStatus

    /**
     * The write or the load failed. A failed write is rolled back (the switches show the file
     * on disk again); a failed load keeps the saved file. **Retry** runs either again.
     */
    data class NotApplied(
        val reason: String,
    ) : ApplyStatus
}

/**
 * The rules as every screen sees them. [file] is what the screens draw: the file on disk
 * with the user's edit on top while it applies. [disk] is the file as last read or written.
 */
data class RulesState(
    val phase: RulesPhase = RulesPhase.Starting,
    val file: RuleFile? = null,
    val disk: RuleFile? = null,
    val diskSha: String? = null,
    val backend: BackendStatus? = null,
    /** The cached backend kind, so the first frame names "Server" or "Engine" correctly. */
    val backendKind: BackendKind? = null,
    val engine: EngineSnapshot? = null,
    val apply: ApplyStatus = ApplyStatus.Idle,
    /** The *Rules changed elsewhere* banner [H3]. */
    val changedElsewhere: Boolean = false,
) {
    val live: Boolean get() = phase == RulesPhase.Live

    /** The pill for this state, or null when it hides (design "Status pill"). */
    val pill: PillState?
        get() =
            when {
                phase == RulesPhase.Starting || phase == RulesPhase.Cached -> PillState.Loading
                apply == ApplyStatus.Applying -> PillState.Applying
                apply == ApplyStatus.Applied -> PillState.Applied
                apply is ApplyStatus.NotApplied -> PillState.NotApplied
                backend != null && !backend.running -> PillState.Stopped
                else -> null
            }

    val engineBackend: Boolean get() = (backend?.kind ?: backendKind) == BackendKind.ENGINE
}

/** One-off feedback for the snackbar (design "Feedback", addendum F5). The UI words them. */
sealed interface RulesEvent {
    /**
     * A change was made. [savedOnly] is set when the backend isn't running, so the text
     * adds ". Saved; applies when the server starts." (or the engine form).
     */
    data class Changed(
        val message: String,
        val savedOnly: BackendKind?,
    ) : RulesEvent

    data object Undone : RulesEvent

    /** The commit found the file changed on disk; nothing was overwritten. */
    data object Conflict : RulesEvent

    /** A message from a screen, with at most one action (S7: "Diagnostics copied", "Backup restored…"). */
    data class Notice(
        val text: String,
        val action: String? = null,
        val onAction: (() -> Unit)? = null,
    ) : RulesEvent

    /** "Couldn't apply: <reason>", with **Retry**. A failed write was rolled back first. */
    data class Failed(
        val reason: String,
    ) : RulesEvent
}
