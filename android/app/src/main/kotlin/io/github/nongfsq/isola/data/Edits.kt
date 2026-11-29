package io.github.nongfsq.isola.data

/** The edits the slice makes. NA3 adds its own next to these (folders, exports, providers). */
object Edits {
    /** Turns isolation on or off for [ruleName], creating the rule as 2.1 does when it is missing. */
    fun setIsolated(
        ruleName: String,
        on: Boolean,
        message: String,
    ): RuleEdit = RuleEdit(setOf(ruleName), message) { it.withEnabled(ruleName, on) }

    /** The switch of a rule whose app isn't installed: removes the rule and its exports. */
    fun removeRule(
        ruleName: String,
        message: String,
    ): RuleEdit = RuleEdit(setOf(ruleName), message) { it.withoutRule(ruleName) }
}
