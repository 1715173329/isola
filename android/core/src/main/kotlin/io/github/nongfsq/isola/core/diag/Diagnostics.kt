package io.github.nongfsq.isola.core.diag

import io.github.nongfsq.isola.core.sirm.BackendCondition
import io.github.nongfsq.isola.core.sirm.BackendKind
import io.github.nongfsq.isola.core.sirm.BackendStatus

/**
 * The engine health check (Isola roadmap S7; engine `docs/architecture/LOG-EVENTS.md`). The
 * texts are stable on the engine side, kept byte for byte; their absence reads as healthy.
 */
public object EngineHealth {
    /** Exactly the roadmap's grep. A test pins it; never narrow it. */
    public const val PATTERN: String = "gives up|not isolated|could not isolate|starting unisolated|timed out"

    /** The engine's logcat tag. */
    public const val TAG: String = "IsolaEngine"

    private val regex = Regex(PATTERN)

    /** The last [max] lines of [log] that match [PATTERN], oldest first. */
    public fun matching(
        log: String,
        max: Int = MAX_LINES,
    ): List<String> =
        log
            .lineSequence()
            .map {
                it.trimEnd('\r')
            }.filter { regex.containsMatchIn(it) }
            .toList()
            .takeLast(max)

    public const val MAX_LINES: Int = 20
}

/** Storage Isolation's own log (tag `StorageRedirect`): its error lines, as `sirm.sh` reports them. */
public object ServerLog {
    public const val TAG: String = "StorageRedirect"

    /** sirm.sh `report_server_log`: noise that is not the server's own failure. */
    private val noise = Regex("""DenyList|magisk|SQLite|:\s+at |Caused by|[.][.][.] [0-9]+ more""")

    /**
     * The last [max] `E/` lines of a `logcat -v brief` [log], for the server [pid] when it is
     * known, without stack frames and known noise.
     */
    public fun errors(
        log: String,
        pid: Int?,
        max: Int = MAX_LINES,
    ): List<String> {
        val ofPid = pid?.let { Regex("""^E/[^(]*\( *$it\): """) }
        return log
            .lineSequence()
            .map { it.trimEnd('\r') }
            .filter {
                it.startsWith(
                    "E/",
                ) && (ofPid == null || ofPid.containsMatchIn(it)) && !noise.containsMatchIn(it)
            }.toList()
            .takeLast(max)
    }

    public const val MAX_LINES: Int = 10
}

/** The rule file as diagnostics show it: never its content. */
public data class RuleFileFacts(
    val exists: Boolean,
    val sha256: String,
    val size: Long?,
    val uid: Int?,
    val gid: Int?,
    /** Permission bits, for example `600`. */
    val mode: String?,
    /** The `security.selinux` label. */
    val label: String?,
)

/**
 * What N7's "Copy diagnostics" reports (requirement G4), collected in the root process.
 * Nothing here holds a package list or rule content.
 */
public data class DiagnosticsFacts(
    val backend: BackendStatus,
    val rules: RuleFileFacts,
    /** `isolad status`: its exit code and stdout, when isolad is executable. */
    val engineStatusExit: Int? = null,
    val engineStatus: String? = null,
    /** `isolad version`, when isolad is executable. */
    val engineVersion: String? = null,
    /** Lines from `logcat -d -s IsolaEngine` that match [EngineHealth.PATTERN]. */
    val engineHealth: List<String>? = null,
    /** Storage Isolation: its daemon's PID and the Zygisk module's version (`-` when absent). */
    val daemonPid: Int? = null,
    val zygiskModule: String? = null,
    /** Storage Isolation: [ServerLog.errors]. */
    val serverErrors: List<String>? = null,
    /** Root process time spent collecting, in milliseconds. */
    val millis: Long = 0,
)

/** Builds N7's plain-text report. The app puts its own header (app and Android version) on top. */
public object DiagnosticsReport {
    /** Records of `isolad status` that could name packages are dropped, should a later api add them. */
    private val PACKAGE_RECORDS = setOf("rule", "observer", "mount")

    public fun build(f: DiagnosticsFacts): String =
        buildString {
            backend(f)
            f.engineVersion?.let { appendLine("isolad version: ${it.lineSequence().firstOrNull().orEmpty().trim()}") }
            f.engineStatus?.let { status(f.engineStatusExit, it) }
            appendLine(ruleFile(f.rules))
            f.engineHealth?.let { section("Engine health (logcat ${EngineHealth.TAG}: ${EngineHealth.PATTERN})", it) }
            f.serverErrors?.let { section("Server errors (logcat ${ServerLog.TAG})", it) }
            append("Collected in ${f.millis} ms")
        }

    private fun StringBuilder.backend(f: DiagnosticsFacts) {
        val b = f.backend
        val engine = b.kind == BackendKind.ENGINE
        appendLine("Backend: ${if (engine) "Isola Engine" else "Storage Isolation"} (${condition(b.condition)})")
        val version = b.version?.let { "v$it" } ?: "?"
        val pid = b.pid?.let { "PID $it" } ?: "not running"
        if (engine) {
            val pending = b.pending?.let { " · turns off at reboot (pending=${it.wire})" }.orEmpty()
            appendLine("Engine: $version · $pid$pending")
            b.detail?.let { appendLine("Detail: $it") }
            b.siServerPid?.let { appendLine("Storage Isolation server: also running, PID $it") }
        } else {
            appendLine("Server: $version · $pid · daemon ${f.daemonPid?.let { "PID $it" } ?: "not running"}")
            appendLine("Zygisk module: ${f.zygiskModule ?: "not installed"}")
        }
    }

    private fun StringBuilder.status(
        exit: Int?,
        text: String,
    ) {
        appendLine("isolad status (exit ${exit ?: "?"}):")
        text
            .lineSequence()
            .map { it.trimEnd('\r') }
            .filter { it.isNotEmpty() && it.substringBefore(' ') !in PACKAGE_RECORDS }
            .forEach { appendLine("  $it") }
    }

    private fun StringBuilder.section(
        title: String,
        lines: List<String>,
    ) {
        appendLine("$title:")
        if (lines.isEmpty()) appendLine("  none") else lines.forEach { appendLine("  $it") }
    }

    private fun ruleFile(r: RuleFileFacts): String =
        if (!r.exists) {
            "Rule file: missing"
        } else {
            "Rule file: sha256 ${r.sha256} · ${r.size ?: "?"} bytes · owner ${r.uid ?: "?"}:${r.gid ?: "?"} · " +
                "mode ${r.mode ?: "?"} · label ${r.label ?: "?"}"
        }

    private fun condition(c: BackendCondition): String =
        when (c) {
            BackendCondition.RUNNING -> "running"
            BackendCondition.STOPPED -> "stopped"
            BackendCondition.REFUSED -> "refused"
            BackendCondition.UNSUPPORTED -> "unsupported"
            BackendCondition.NOT_RESPONDING -> "not responding"
            BackendCondition.STANDBY -> "standby"
        }
}
