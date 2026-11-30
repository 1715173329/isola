package io.github.nongfsq.isola.core.engine

// Typed views of api=1 records (CONTROL-API §3). Each enum has UNKNOWN for values a
// later engine may add; callers treat UNKNOWN as "not active / not isolated" (§5).

private inline fun <reified E> wire(
    value: String?,
    unknown: E,
): E where E : Enum<E>, E : Wire = enumValues<E>().firstOrNull { it.wire == value } ?: unknown

/** An enum value as isolad writes it. */
public interface Wire {
    public val wire: String
}

public enum class EngineState(
    override val wire: String,
) : Wire {
    RUNNING("running"),
    STOPPED("stopped"),
    REFUSED("refused"),

    /**
     * Engine P8: isolad runs but stands aside because Storage Isolation's own server is up
     * (`reason=storage-isolation-running`), so SI applies the rules.
     */
    STANDBY("standby"),
    UNKNOWN(""),
}

/**
 * The running `engine` record's `pending` key (CONTROL-API §3, engine 0.2.0): the engine
 * module is turned off or removed and stops at the next reboot. **Until then it keeps
 * isolating apps**, so Isola stays on the engine and says "turns off at reboot".
 */
public enum class EnginePending(
    override val wire: String,
) : Wire {
    DISABLE("disable"),
    REMOVE("remove"),

    /** A value a later engine may add; still pending, as `sirm.sh` reads any value but `-`. */
    UNKNOWN(""),
}

public enum class RulesState(
    override val wire: String,
) : Wire {
    OK("ok"),
    MISSING("missing"),
    STALE("stale"),
    ERROR("error"),
    UNKNOWN(""),
}

public enum class RuleState(
    override val wire: String,
) : Wire {
    ACTIVE("active"),
    DISABLED("disabled"),
    UNSUPPORTED("unsupported"),
    NOT_INSTALLED("not-installed"),
    SHADOWED("shadowed"),
    INVALID("invalid"),
    UNKNOWN(""),
}

public enum class ObserverState(
    override val wire: String,
) : Wire {
    WATCHING("watching"),
    DISABLED("disabled"),
    UNSUPPORTED("unsupported"),
    INACTIVE("inactive"),
    INVALID("invalid"),
    ERROR("error"),
    UNKNOWN(""),
}

public enum class MountState(
    override val wire: String,
) : Wire {
    ISOLATED("isolated"),
    NORMAL("normal"),
    LOWER("lower"),
    OTHER("other"),
    NOT_RUNNING("not-running"),
    NOT_INSTALLED("not-installed"),
    UNKNOWN(""),
}

public enum class MediaStoreState(
    override val wire: String,
) : Wire {
    /** The filter is installed in the running MediaProvider. */
    ON("on"),

    /** It isn't: see [MediaStoreInfo.reason] (`not-enabled`, `pending`, `install-failed`). */
    OFF("off"),

    /** Kept out on purpose: `kill-switch`, `crash-loop` or `denylist`. */
    DISABLED("disabled"),
    UNKNOWN(""),
}

/** `mediastore` record (engine P7, CONTROL-API §3a): the MediaStore filter in MediaProvider. */
public data class MediaStoreInfo(
    val state: MediaStoreState,
    /** Null when `on`; else why it is off or disabled, as the engine words it. */
    val reason: String?,
    /** `enhanced_mode.app_interaction_fix`, the default for apps without an override. */
    val switch: Boolean?,
    /** Isolated apps (uids) the filter applies to now. */
    val apps: Int?,
    val pid: Int?,
    val since: Long?,
    val deaths: Int?,
    val errors: Int?,
) {
    public companion object {
        public const val NOT_ENABLED: String = "not-enabled"
        public const val PENDING: String = "pending"
        public const val INSTALL_FAILED: String = "install-failed"
        public const val KILL_SWITCH: String = "kill-switch"
        public const val CRASH_LOOP: String = "crash-loop"
        public const val DENYLIST: String = "denylist"

        public fun from(r: Record): MediaStoreInfo =
            MediaStoreInfo(
                wire(r["state"], MediaStoreState.UNKNOWN),
                r["reason"],
                r.flag("switch"),
                r.int("apps"),
                r.int("pid"),
                r.long("since"),
                r.int("deaths"),
                r.int("errors"),
            )
    }
}

/** `engine` record. */
public data class EngineInfo(
    val state: EngineState,
    val reason: String?,
    val detail: String?,
    val pid: Int?,
    val started: Long?,
    val reloaded: Long?,
    val generation: Long?,
    val exported: Long?,
    /**
     * `pending`: null when the key is absent (engines before 0.2.0) or `-`. Read it through
     * [EngineSnapshot.pending], which also checks the version.
     */
    val pending: EnginePending? = null,
) {
    public companion object {
        public fun from(r: Record): EngineInfo =
            EngineInfo(
                wire(r["state"], EngineState.UNKNOWN),
                r["reason"],
                r["detail"],
                r.int("pid"),
                r.long("started"),
                r.long("reloaded"),
                r.long("generation"),
                r.long("exported"),
                r["pending"]?.let { wire(it, EnginePending.UNKNOWN) },
            )
    }
}

/** `rules` record: the rule file as the engine sees it. "N/N loaded" is [active] / [enabled]. */
public data class RulesInfo(
    val state: RulesState,
    val file: String?,
    val mtime: Long?,
    val size: Long?,
    val total: Int?,
    val enabled: Int?,
    val active: Int?,
    val observers: Int?,
    val watching: Int?,
    val ignored: List<String>,
    val warnings: Int?,
    val error: String?,
) {
    public companion object {
        public fun from(r: Record): RulesInfo =
            RulesInfo(
                wire(r["state"], RulesState.UNKNOWN),
                r["file"],
                r.long("mtime"),
                r.long("size"),
                r.int("total"),
                r.int("enabled"),
                r.int("active"),
                r.int("observers"),
                r.int("watching"),
                r.list("ignored"),
                r.int("warnings"),
                r["error"],
            )
    }
}

/** `host` record. */
public data class HostInfo(
    val root: String?,
    val zygisk: String?,
    val denylist: String?,
) {
    public companion object {
        public fun from(r: Record): HostInfo = HostInfo(r["root"], r["zygisk"], r["denylist"])
    }
}

/** `rule` record: one `packages[]` entry, as parsed and as applied. */
public data class RuleStatus(
    val pkg: String?,
    val user: Int?,
    val enabled: Boolean?,
    val state: RuleState,
    val reason: String?,
    val uid: Int?,
    val owner: String?,
    val privateRoot: String?,
    val real: List<String>,
    val flags: Int?,
    val templates: List<String>,
    val custom: List<String>,
    val target: String?,
) {
    public companion object {
        public fun from(r: Record): RuleStatus =
            RuleStatus(
                r["pkg"],
                r.int("user"),
                r.flag("enabled"),
                wire(r["state"], RuleState.UNKNOWN),
                r["reason"],
                r.int("uid"),
                r["owner"],
                r["private"],
                r.list("real"),
                r.int("flags"),
                r.list("templates"),
                r.list("custom"),
                r["target"],
            )
    }
}

/** `observer` record: one export rule. */
public data class ObserverStatus(
    val id: String?,
    val pkg: String?,
    val user: Int?,
    val enabled: Boolean?,
    val state: ObserverState,
    val reason: String?,
    val source: String?,
    val target: String?,
    val privateRoot: String?,
    val mask: String?,
) {
    public companion object {
        public fun from(r: Record): ObserverStatus =
            ObserverStatus(
                r["id"],
                r["pkg"],
                r.int("user"),
                r.flag("enabled"),
                wire(r["state"], ObserverState.UNKNOWN),
                r["reason"],
                r["source"],
                r["target"],
                r["private"],
                r["mask"],
            )
    }
}

/** `mount` record: one storage view of one process. */
public data class MountStatus(
    val pkg: String?,
    val pid: Int?,
    val process: String?,
    val uid: Int?,
    val view: String?,
    val primary: Boolean,
    val root: String?,
    val state: MountState,
    val wantIsolate: Boolean,
    val expected: String?,
) {
    /** A process that should be isolated but whose primary view is not: it needs a restart. */
    val needsRestart: Boolean get() = primary && wantIsolate && state != MountState.ISOLATED

    public companion object {
        public fun from(r: Record): MountStatus =
            MountStatus(
                r["pkg"],
                r.int("pid"),
                r["process"],
                r.int("uid"),
                r["view"],
                r.flag("primary") == true,
                r["root"],
                wire(r["state"], MountState.UNKNOWN),
                r["want"] == "isolate",
                r["expected"],
            )
    }
}

/** `plan` record: what the companion would do at the package's next start. */
public data class PlanDecision(
    val pkg: String?,
    val uid: Int?,
    val isolate: Boolean,
    val reason: String?,
    val rule: String?,
    val privateRoot: String?,
    val real: List<String>,
) {
    public companion object {
        public fun from(r: Record): PlanDecision =
            PlanDecision(
                r["pkg"],
                r.int("uid"),
                r["decision"] == "isolate",
                r["reason"],
                r["rule"],
                r["private"],
                r.list("real"),
            )
    }
}

/** The reply to `status`, `rules` or `reload`, typed. Absent records are null or empty. */
public data class EngineSnapshot(
    val version: String?,
    val engine: EngineInfo?,
    val rules: RulesInfo?,
    val host: HostInfo?,
    val ruleStatuses: List<RuleStatus>,
    val observers: List<ObserverStatus>,
    val warnings: List<String>,
    /**
     * The `mediastore` record (engine P7, CONTROL-API §3a): present once the engine can filter
     * what Media Storage shows an isolated app. Absent from engines before P7 (0.1.0, 0.2.0).
     */
    val mediastore: MediaStoreInfo? = null,
) {
    /**
     * The engine turns off at the next reboot ([EnginePending]); null when it doesn't, or
     * when the engine is older than 0.2.0, which never sends the key.
     */
    val pending: EnginePending?
        get() = engine?.pending?.takeIf { EngineVersion.atLeast(version, EngineVersion.PENDING_AND_START) }

    public companion object {
        public fun from(reply: EngineReply.Ok): EngineSnapshot =
            EngineSnapshot(
                reply.version,
                reply.first("engine")?.let(EngineInfo::from),
                reply.first("rules")?.let(RulesInfo::from),
                reply.first("host")?.let(HostInfo::from),
                reply.all("rule").map(RuleStatus::from),
                reply.all("observer").map(ObserverStatus::from),
                reply.all("warning").mapNotNull { it["message"] },
                reply.first("mediastore")?.let(MediaStoreInfo::from),
            )
    }
}
