package io.github.nongfsq.isola.core.sirm

import io.github.nongfsq.isola.core.engine.EngineSnapshot
import io.github.nongfsq.isola.core.engine.HostInfo
import io.github.nongfsq.isola.core.rules.RuleFile

/** The *Rules* row of S7 (the 2.1 WebUI's `rulesText`). */
public sealed interface RulesLine {
    /** The backend isn't running: "Not loaded". */
    public data object NotLoaded : RulesLine

    /** Not asked yet, or the check failed: "Not checked". */
    public data object NotChecked : RulesLine

    /** Storage Isolation's log lines rotated out and nothing is cached: "Unknown · restart to check". */
    public data object Unknown : RulesLine

    /** "[loaded]/[total] loaded", plus " · [absent] not installed" on the engine. */
    public data class Loaded(
        val loaded: Int,
        val total: Int,
        val absent: Int,
    ) : RulesLine

    public fun text(): String =
        when (this) {
            NotLoaded -> "Not loaded"
            NotChecked -> "Not checked"
            Unknown -> "Unknown · restart to check"
            is Loaded -> "$loaded/$total loaded" + if (absent > 0) " · $absent not installed" else ""
        }
}

/** What S7's status card shows: key/value rows, one amber hint line, and the button. */
public data class ServerFacts(
    /** Key and value, in order: Mode, Core service, Rules; or Engine, Host, Rules. */
    val rows: List<Pair<String, String>>,
    val hint: String?,
    val action: ServerAction,
    /** The button can't be used: the engine's api is not supported. */
    val actionBlocked: Boolean,
    /** The protections line under "Always on" [F6]. */
    val protections: String,
)

/** The status card's button. */
public enum class ServerAction(
    public val label: String,
) {
    RESTART_SERVER("Restart server"),
    START_SERVER("Start server"),
    RELOAD_RULES("Reload rules"),
    START_ENGINE("Start engine"),
}

public object ServerFactsBuilder {
    private const val SI_PROTECTIONS = "Early start · Remount block · Preemption"
    private const val ENGINE_PROTECTIONS = "Isolated at launch · Remount repair · Locked until unlock"

    /** The engine isolates and Storage Isolation's own server runs too (owner: "加警告"). */
    public const val BOTH_RUNNING_HINT: String =
        "Storage Isolation is also running. Both apply rules when an app starts; use one."

    /**
     * Engine P8 standby, in S7 (the details view, so it says how to get the engine back). Standby
     * lasts until the next reboot, even if Storage Isolation's server stops.
     */
    public const val STANDBY_HINT: String =
        "Isola Engine has stepped aside until the next reboot. To use it, turn off Storage " +
            "Isolation's root in your root manager or uninstall it, then reboot."

    private val ROOTS = mapOf("magisk" to "Magisk", "kernelsu" to "KernelSU", "apatch" to "APatch")
    private val ZYGISKS =
        mapOf(
            "magisk" to "built-in Zygisk",
            "neozygisk" to "NeoZygisk",
            "zygisk-next" to "Zygisk Next",
            "zygisksu" to "ZygiskSU",
            "none" to "no Zygisk",
        )

    /**
     * Storage Isolation, from the backend and [legacy] (`ServerGateway.legacy`, null until it
     * answers). [failure] is the last apply failure, shown as the hint.
     */
    public fun storageIsolation(
        backend: BackendStatus,
        legacy: SirmReply?,
        file: RuleFile?,
        failure: String?,
    ): ServerFacts {
        val enhanced = legacy?.get("ZYGISK_MODULE") == "1"
        val zv = legacy?.get("ZYGISK_VERSION")?.takeIf { it.isNotEmpty() }
        val mode =
            when {
                legacy == null -> "?"
                enhanced -> "Enhanced" + (zv?.let { " · $it" } ?: "")
                else -> "Limited"
            }
        val ver = backend.version?.let { "v$it" } ?: "?"
        val service = "$ver · " + (backend.pid?.let { "PID $it" } ?: "not running")
        return ServerFacts(
            rows = listOf("Mode" to mode, "Core service" to service, "Rules" to siRules(backend, legacy, file).text()),
            hint = failure,
            action = if (backend.running) ServerAction.RESTART_SERVER else ServerAction.START_SERVER,
            actionBlocked = false,
            protections = SI_PROTECTIONS,
        )
    }

    /** The *Rules* line on Storage Isolation from `loaded` (`LOADED_SOURCE`, roadmap S5). */
    public fun siRules(
        backend: BackendStatus,
        legacy: SirmReply?,
        file: RuleFile?,
    ): RulesLine =
        when {
            !backend.running -> RulesLine.NotLoaded
            legacy == null || file == null || !legacy.succeeded -> RulesLine.NotChecked
            legacy["SERVER_PID"].isNullOrEmpty() -> RulesLine.NotLoaded
            legacy["CONFIG_LOADED"] == "unknown" || legacy["LOADED_SOURCE"] == "none" -> RulesLine.Unknown
            else -> LoadCheck.storageIsolation(legacy, file).let { RulesLine.Loaded(it.loaded, it.total, 0) }
        }

    /**
     * Isola Engine, from the backend and the engine's own replies ([view]). The hint follows
     * the 2.1 order: the last failure ([failure]), *turns off at reboot*, refused, an error
     * detail, no Zygisk, DenyList on.
     */
    public fun engine(
        backend: BackendStatus,
        view: EngineView,
        file: RuleFile?,
        failure: String?,
    ): ServerFacts {
        val host = view.status?.host
        val version = backend.version?.let { "v$it" } ?: "?"
        val rows = mutableListOf("Engine" to "$version · ${engineState(backend, view.api)}")
        hostRow(host)?.let { rows += it }
        rows += "Rules" to engineRules(backend, view.rules, file).text()
        return ServerFacts(
            rows = rows,
            hint = failure ?: engineHint(backend, host?.zygisk, host?.denylist),
            action = if (backend.pid != null) ServerAction.RELOAD_RULES else ServerAction.START_ENGINE,
            // Reload works in standby too (it re-reads rules and packages; standby stays).
            actionBlocked = backend.condition == BackendCondition.UNSUPPORTED,
            protections = ENGINE_PROTECTIONS,
        )
    }

    private fun engineRules(
        backend: BackendStatus,
        rules: EngineSnapshot?,
        file: RuleFile?,
    ): RulesLine =
        when {
            !backend.running -> RulesLine.NotLoaded
            rules == null || file == null -> RulesLine.NotChecked
            else -> LoadCheck.engine(rules, file).let { RulesLine.Loaded(it.loaded, it.total, it.absent) }
        }

    private fun hostRow(host: HostInfo?): Pair<String, String>? {
        val root = host?.root?.takeIf { it.isNotEmpty() && it != "-" } ?: return null
        val zygisk = host.zygisk?.takeIf { it.isNotEmpty() && it != "-" }
        return "Host" to "${ROOTS[root] ?: root} · ${zygisk?.let { ZYGISKS[it] ?: it } ?: "?"}"
    }

    private fun engineState(
        backend: BackendStatus,
        api: String?,
    ): String =
        when (backend.condition) {
            BackendCondition.RUNNING -> "PID ${backend.pid}"
            BackendCondition.STOPPED -> "not running"
            BackendCondition.REFUSED -> "refused"
            BackendCondition.UNSUPPORTED -> "unsupported" + (api?.let { " API $it" } ?: "")
            BackendCondition.NOT_RESPONDING -> "not responding"
            BackendCondition.STANDBY -> "standing by"
        }

    private fun engineHint(
        backend: BackendStatus,
        zygisk: String?,
        denylist: String?,
    ): String? =
        when {
            backend.pending != null -> {
                "Engine turns off at reboot."
            }

            backend.bothRunning -> {
                BOTH_RUNNING_HINT
            }

            backend.condition == BackendCondition.STANDBY -> {
                STANDBY_HINT
            }

            backend.condition == BackendCondition.REFUSED -> {
                "Storage Isolation is active" +
                    (backend.detail?.let { ": $it" } ?: "")
            }

            backend.condition == BackendCondition.NOT_RESPONDING && backend.detail != null -> {
                backend.detail
            }

            zygisk == "none" -> {
                "No Zygisk: nothing is isolated."
            }

            denylist == "enforced" -> {
                "DenyList is on: listed apps aren’t isolated."
            }

            else -> {
                null
            }
        }
}

/**
 * The engine's own replies for S7: `status` (for the host), `rules` (null until asked), and
 * the api an unsupported engine reported.
 */
public data class EngineView(
    val status: EngineSnapshot? = null,
    val rules: EngineSnapshot? = null,
    val api: String? = null,
)
