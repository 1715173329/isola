package io.github.nongfsq.isola.core.undo

/**
 * Undo for the last change (H2; design: every change shows Undo for 5 s).
 *
 * The state is immutable, so a view model can hold it in a `StateFlow`. Only the
 * latest change can be undone, and only while its window is open and nothing
 * has replaced its result: when the current value is no longer [Entry.after]
 * (a reload after a conflict, or a later change), Undo would overwrite work, so
 * it is refused. With [io.github.nongfsq.isola.core.rules.RuleFile] as [T],
 * restoring [Entry.before] restores the previous file byte for byte.
 *
 * Times are milliseconds from any monotonic clock the caller chooses.
 */
public data class UndoState<T : Any>(
    val entry: Entry<T>? = null,
    val windowMillis: Long = DEFAULT_WINDOW_MILLIS,
) {
    public data class Entry<T : Any>(
        val before: T,
        val after: T,
        val message: String,
        val recordedAt: Long,
    )

    /** Records a change. A change that is not one (`before == after`) leaves the state as it was. */
    public fun record(
        before: T,
        after: T,
        message: String,
        now: Long,
    ): UndoState<T> = if (before == after) this else copy(entry = Entry(before, after, message, now))

    /** The change that can be undone at [now], or null. */
    public fun available(now: Long): Entry<T>? = entry?.takeIf { now - it.recordedAt in 0..<windowMillis }

    /** Tries to undo the latest change, given the [current] value. The new state never offers it again. */
    public fun undo(
        current: T,
        now: Long,
    ): Pair<UndoState<T>, UndoResult<T>> {
        val e = entry ?: return this to UndoResult.NothingToUndo
        val cleared = copy(entry = null)
        return when {
            available(now) == null -> cleared to UndoResult.Expired
            current != e.after -> cleared to UndoResult.Superseded
            else -> cleared to UndoResult.Restored(e.before, e.message)
        }
    }

    public companion object {
        public const val DEFAULT_WINDOW_MILLIS: Long = 5_000
    }
}

public sealed interface UndoResult<out T> {
    /** Apply [value]; [message] is the undone change's message. */
    public data class Restored<T>(
        val value: T,
        val message: String,
    ) : UndoResult<T>

    public data object NothingToUndo : UndoResult<Nothing>

    public data object Expired : UndoResult<Nothing>

    /** The value changed since the recorded change; undoing would discard that. */
    public data object Superseded : UndoResult<Nothing>
}
