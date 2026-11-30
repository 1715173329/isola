package io.github.nongfsq.isola.core.sirm

import io.github.nongfsq.isola.core.engine.EngineError
import io.github.nongfsq.isola.core.engine.EnginePending
import io.github.nongfsq.isola.core.engine.EngineReply
import io.github.nongfsq.isola.core.engine.EngineState
import io.github.nongfsq.isola.core.engine.EngineVersion
import io.github.nongfsq.isola.core.root.BackendProbe
import io.github.nongfsq.isola.core.root.ExecOutput

/** Which backend the rule file is for (sirm-contract §3). */
public enum class BackendKind {
    /** Isola Engine (`isolad`, CONTROL-API api=1): `BACKEND=engine`. */
    ENGINE,

    /** Rikka's Storage Isolation server: no `BACKEND` key. */
    STORAGE_ISOLATION,
}

/**
 * Whether the backend can apply rules now. Everything but [RUNNING] shows the *Stopped*
 * pill; the banner names which (addendum F2, F3).
 */
public enum class BackendCondition {
    RUNNING,
    STOPPED,

    /** The engine refused to start next to Storage Isolation (`ENGINE_STATE=refused`). */
    REFUSED,

    /** The engine's api is not 1 (`ENGINE_STATE=unsupported`). */
    UNSUPPORTED,

    /** The engine answered with an error, or a state this app does not know. */
    NOT_RESPONDING,

    /**
     * Engine P8: isolad stepped aside because Storage Isolation's server is running
     * (`ENGINE_STATE=standby`); Storage Isolation applies the rules.
     */
    STANDBY,
}

/**
 * The backend, typed. The app builds it from a [BackendProbe] ([from]); `sirm.sh status`
 * (sirm-contract §5) maps to the same fields, and the two must agree.
 */
public data class BackendStatus(
    val kind: BackendKind,
    val condition: BackendCondition,
    val configExists: Boolean,
    /** `CONFIG_SHA`: the rule file's sha256, or `none`. */
    val configSha: String?,
    /** The server's or isolad's PID; null when it is not running. */
    val pid: Int?,
    /** `SERVER_VERSION` or `ENGINE_VERSION`. */
    val version: String?,
    /** `ENGINE_DETAIL`, for *refused* and *error*. */
    val detail: String?,
    /**
     * The engine turns off at the next reboot but still isolates until then (engine 0.2.0
     * or later only): "turns off at reboot". Null otherwise.
     */
    val pending: EnginePending? = null,
    /**
     * Rikka's own `storage_isolation` server, found running while the engine is the backend
     * (`SI_SERVER_PID`). Both apply rules at app start (the Pixel 7 sitting, 2026-11-30).
     */
    val siServerPid: Int? = null,
) {
    val running: Boolean get() = condition == BackendCondition.RUNNING

    /** The engine isolates and Storage Isolation's server runs too: the "use one" warning. */
    val bothRunning: Boolean get() = kind == BackendKind.ENGINE && running && siServerPid != null

    public companion object {
        public fun from(reply: SirmReply): BackendStatus {
            val engine = reply["BACKEND"] == "engine"
            val pid = reply["SERVER_PID"]?.trim()?.toIntOrNull()
            val condition =
                if (engine) {
                    engineCondition(reply["ENGINE_STATE"], pid)
                } else {
                    if (pid != null) BackendCondition.RUNNING else BackendCondition.STOPPED
                }
            return BackendStatus(
                kind = if (engine) BackendKind.ENGINE else BackendKind.STORAGE_ISOLATION,
                condition = condition,
                configExists = reply["CONFIG_EXISTS"] == "1",
                configSha = reply["CONFIG_SHA"]?.takeIf { it.isNotEmpty() },
                pid = pid,
                version =
                    (if (engine) reply["ENGINE_VERSION"] else reply["SERVER_VERSION"])?.takeIf {
                        it.isNotEmpty()
                    },
                detail = reply["ENGINE_DETAIL"]?.takeIf { it.isNotEmpty() },
                pending =
                    reply["ENGINE_PENDING"]
                        ?.takeIf { it.isNotEmpty() && it != "-" }
                        ?.takeIf { EngineVersion.atLeast(reply["ENGINE_VERSION"], EngineVersion.PENDING_AND_START) }
                        ?.let { value ->
                            EnginePending.entries.firstOrNull { it.wire == value } ?: EnginePending.UNKNOWN
                        },
                siServerPid = if (engine) reply["SI_SERVER_PID"]?.trim()?.toIntOrNull() else null,
            )
        }

        /**
         * The backend from what the root side found, by `sirm.sh status`'s rules: the engine
         * when [BackendProbe.engineInstalled], else Storage Isolation.
         */
        public fun from(
            probe: BackendProbe,
            configExists: Boolean,
            configSha: String?,
        ): BackendStatus =
            if (probe.engineInstalled) {
                engine(probe, configExists, configSha).copy(siServerPid = probe.serverPid)
            } else {
                BackendStatus(
                    BackendKind.STORAGE_ISOLATION,
                    if (probe.serverPid != null) BackendCondition.RUNNING else BackendCondition.STOPPED,
                    configExists,
                    configSha,
                    probe.serverPid,
                    probe.serverVersion?.trim()?.takeIf { it.isNotEmpty() },
                    detail = null,
                )
            }

        private fun engine(
            probe: BackendProbe,
            configExists: Boolean,
            configSha: String?,
        ): BackendStatus {
            val base =
                BackendStatus(
                    BackendKind.ENGINE,
                    BackendCondition.NOT_RESPONDING,
                    configExists,
                    configSha,
                    null,
                    null,
                    null,
                )
            val snapshot = probe.engineSnapshot
            val status = probe.engineStatus?.let(::parse)
            // As sirm.sh: without a complete `status`, `isolad version` decides whether the api is supported.
            val version = probe.engineVersion?.let(::parse) as? EngineReply.Ok
            return when {
                snapshot != null -> {
                    val pid = snapshot.engine?.pid
                    base.copy(
                        condition =
                            when {
                                snapshot.engine?.state == EngineState.STANDBY -> BackendCondition.STANDBY
                                pid != null -> BackendCondition.RUNNING
                                else -> BackendCondition.NOT_RESPONDING
                            },
                        pid = pid,
                        version = snapshot.version,
                        pending = snapshot.pending,
                        detail = snapshot.engine?.detail?.takeIf { snapshot.engine.state == EngineState.STANDBY },
                    )
                }

                status is EngineReply.UnsupportedApi -> {
                    base.copy(condition = BackendCondition.UNSUPPORTED, version = status.version)
                }

                version == null -> {
                    base.copy(condition = BackendCondition.UNSUPPORTED)
                }

                else -> {
                    down(base.copy(version = version.version), status as? EngineReply.Failed)
                }
            }
        }

        /** isolad answered `version` but not `status`: stopped, refused, or not responding. */
        private fun down(
            base: BackendStatus,
            failed: EngineReply.Failed?,
        ): BackendStatus =
            when (failed?.error) {
                null -> {
                    base.copy(detail = "truncated")
                }

                EngineError.NOT_RUNNING -> {
                    base.copy(condition = BackendCondition.STOPPED)
                }

                EngineError.REFUSED -> {
                    base.copy(condition = BackendCondition.REFUSED, detail = failed.message)
                }

                else -> {
                    val code = failed.code ?: "exit ${failed.exit}"
                    base.copy(detail = code + failed.message?.let { ": $it" }.orEmpty())
                }
            }

        /** `ENGINE_STATE` as a condition; "running" with no PID is not believable. */
        private fun engineCondition(
            state: String?,
            pid: Int?,
        ): BackendCondition =
            when (state) {
                "running" -> if (pid != null) BackendCondition.RUNNING else BackendCondition.NOT_RESPONDING
                "stopped" -> BackendCondition.STOPPED
                "refused" -> BackendCondition.REFUSED
                "standby" -> BackendCondition.STANDBY
                "unsupported" -> BackendCondition.UNSUPPORTED
                else -> BackendCondition.NOT_RESPONDING
            }

        private fun parse(out: ExecOutput): EngineReply = EngineReply.parse(out.exit, out.stdoutText, out.stderrText)
    }
}
