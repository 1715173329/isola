package io.github.nongfsq.isola.core.sirm

/** Which backend `sirm.sh` talks to (sirm-contract §3). */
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
}

/** `sirm.sh status`, typed (sirm-contract §5). Keys this app doesn't read are ignored. */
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
) {
    val running: Boolean get() = condition == BackendCondition.RUNNING

    public companion object {
        public fun from(reply: SirmReply): BackendStatus {
            val engine = reply["BACKEND"] == "engine"
            val pid = reply["SERVER_PID"]?.trim()?.toIntOrNull()
            val condition =
                if (engine) {
                    when (reply["ENGINE_STATE"]) {
                        "running" -> if (pid != null) BackendCondition.RUNNING else BackendCondition.NOT_RESPONDING
                        "stopped" -> BackendCondition.STOPPED
                        "refused" -> BackendCondition.REFUSED
                        "unsupported" -> BackendCondition.UNSUPPORTED
                        else -> BackendCondition.NOT_RESPONDING
                    }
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
            )
        }
    }
}
