package io.github.nongfsq.isola.core.sirm

import io.github.nongfsq.isola.core.engine.EngineSnapshot
import io.github.nongfsq.isola.core.engine.RuleState
import io.github.nongfsq.isola.core.engine.RulesState
import io.github.nongfsq.isola.core.rules.RuleFile

/**
 * Whether the backend loaded the rule file it was given: the gate for the *Applied* pill
 * (design acceptance A2). The same rules as the 2.1 WebUI's `verify` and `verifyEngine`.
 */
public data class LoadResult(
    /** Rules confirmed loaded: every rule (Storage Isolation), or active enabled rules (engine). */
    val loaded: Int,
    /** All rules (Storage Isolation), or enabled rules (engine): "[loaded] of [total]". */
    val total: Int,
    /** Rule names, or `name (reason)`, that did not load as written. */
    val missing: List<String>,
    /** Enabled rules for apps that are not installed (engine only). They don't block *Applied*. */
    val absent: Int,
    /** False when the engine reports the file itself as not loaded. */
    val fileLoaded: Boolean,
) {
    val applied: Boolean get() = fileLoaded && missing.isEmpty()

    /** A one-line reason for *Not applied*, or null when [applied]. */
    public fun reason(): String? =
        when {
            !fileLoaded -> "Rule file not loaded"
            missing.isEmpty() -> null
            else -> "Not active: " + missing.take(SHOWN).joinToString(", ") + if (missing.size > SHOWN) "…" else ""
        }

    public companion object {
        private const val SHOWN = 3
    }
}

public object LoadCheck {
    /**
     * Storage Isolation: the server logged `Added package <user>:<pkg> <enabled>` for
     * every rule, with the enabled flag the file has. [reply] is from `restart` or `loaded`.
     */
    public fun storageIsolation(
        reply: SirmReply,
        file: RuleFile,
    ): LoadResult {
        val added =
            reply.all("ADDED").associate { line ->
                val parts = line.split(' ')
                parts[0] to (parts.getOrNull(1) == "true")
            }
        val rules = file.allRules
        val missing = rules.filter { added[it.key] != it.enabled }.map { it.name }
        return LoadResult(rules.size - missing.size, rules.size, missing, absent = 0, fileLoaded = true)
    }

    /**
     * Isola Engine: from `isolad rules`, the file is loaded (`rules state=ok`), every rule
     * is reported with the file's enabled flag, and every enabled rule is `active`. An
     * enabled rule for an app that isn't installed is fine. Any other state is missing,
     * with its reason; an unknown state counts as not active (CONTROL-API §5).
     */
    public fun engine(
        snapshot: EngineSnapshot,
        file: RuleFile,
    ): LoadResult {
        val fileLoaded = snapshot.rules?.state == RulesState.OK
        val byKey = snapshot.ruleStatuses.associateBy { "${it.user}:${it.pkg}" }
        var active = 0
        var absent = 0
        val missing = mutableListOf<String>()
        val rules = file.allRules
        for (rule in rules) {
            val status = byKey[rule.key]
            when {
                status == null || status.enabled != rule.enabled -> missing += rule.name
                !rule.enabled -> Unit
                status.state == RuleState.ACTIVE -> active++
                status.state == RuleState.NOT_INSTALLED -> absent++
                else -> missing += "${rule.name} (${status.reason ?: status.state.wire.ifEmpty { "unknown" }})"
            }
        }
        val enabled = rules.count { it.enabled }
        return LoadResult(active, enabled, if (fileLoaded) missing else rules.map { it.name }, absent, fileLoaded)
    }
}
