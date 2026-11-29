package io.github.nongfsq.isola.data

import io.github.nongfsq.isola.core.rules.RuleFile

/** One edit, kept as a function so it can be replayed on the live file. */
class RuleEdit(
    /** The rule names it touches; B11 compares only these between the snapshot and the live file. */
    val names: Set<String>,
    val message: String,
    val transform: (RuleFile) -> RuleFile,
)

/**
 * Edits made while the cached snapshot shows (addendum B11, owner Q5). The switch flips at
 * once; the edit commits after the live read, replayed on the live file, but only when the
 * rules it touches are the same live as in the snapshot. Otherwise it is dropped and the
 * *Rules changed elsewhere* banner shows, so nothing unseen is overwritten. The commit is
 * still checked against the live SHA.
 */
class CachedEdits {
    private val edits = ArrayList<RuleEdit>()

    val isEmpty: Boolean get() = edits.isEmpty()

    fun add(edit: RuleEdit) {
        edits += edit
    }

    /** Undo of the last cached edit. */
    fun dropLast() {
        if (edits.isNotEmpty()) edits.removeAt(edits.lastIndex)
    }

    fun clear() {
        edits.clear()
    }

    /**
     * Replays the edits on [live], unless a touched rule differs between [cached] and
     * [live]. Either way the list is cleared.
     */
    fun rebase(
        cached: RuleFile?,
        live: RuleFile,
    ): Rebase {
        val list = edits.toList()
        edits.clear()
        val unchanged = list.flatMap { it.names }.all { name -> sameRule(cached, live, name) }
        return when {
            list.isEmpty() -> {
                Rebase.Nothing
            }

            !unchanged -> {
                Rebase.Dropped
            }

            else -> {
                val beforeLast = list.dropLast(1).fold(live) { f, e -> e.transform(f) }
                Rebase.Replayed(beforeLast, list.last().transform(beforeLast), list.last().message)
            }
        }
    }

    sealed interface Rebase {
        /** There was nothing to replay. */
        data object Nothing : Rebase

        /** A touched rule changed elsewhere: the edits are gone, show the banner. */
        data object Dropped : Rebase

        /** [after] is the file to commit; [beforeLast] and [message] re-record Undo for the last edit. */
        data class Replayed(
            val beforeLast: RuleFile,
            val after: RuleFile,
            val message: String,
        ) : Rebase
    }

    private fun sameRule(
        cached: RuleFile?,
        live: RuleFile,
        name: String,
    ): Boolean = cached?.rule(name)?.copy(index = 0) == live.rule(name)?.copy(index = 0)
}
