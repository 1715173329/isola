package io.github.nongfsq.isola.data

import io.github.nongfsq.isola.core.access.AccessFile
import io.github.nongfsq.isola.core.access.ProviderMode
import io.github.nongfsq.isola.core.rules.MountDirs
import io.github.nongfsq.isola.core.rules.Template

/**
 * The edits of S2–S4 (NA3.b), next to [Edits]: what an isolated app may see, and how system
 * providers treat it. Each touches only [ruleName], for B11.
 */
object AccessEdits {
    /**
     * Changes the rule's `mount_dirs` (a folder, a template, a tidy, an add or a rename).
     * [change] runs on the file the edit lands on, so a replay after the cached first frame
     * (B11) works from the live rule, not the one the screen drew.
     */
    fun changeMount(
        ruleName: String,
        message: String,
        change: (templates: List<Template>, mount: MountDirs) -> MountDirs,
    ): RuleEdit =
        RuleEdit(setOf(ruleName), message) { file ->
            val rule = file.rule(ruleName)
            if (rule == null) file else file.withMount(ruleName, change(file.templates, rule.mount))
        }

    /** The per-app system-providers override [F1]. */
    fun setProviders(
        ruleName: String,
        mode: ProviderMode,
        message: String,
    ): RuleEdit = RuleEdit(setOf(ruleName), message) { AccessFile.withProviders(it, ruleName, mode) }
}
