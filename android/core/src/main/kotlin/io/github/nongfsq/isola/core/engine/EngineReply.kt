package io.github.nongfsq.isola.core.engine

/** Why an isolad call failed, from its exit code (CONTROL-API §4). */
public enum class EngineError(
    public val exitCode: Int?,
) {
    /** 2: unknown command, wrong arguments, or an invalid package name. */
    USAGE(2),

    /** 3: isolad is not running. */
    NOT_RUNNING(3),

    /** 4: no complete reply in 10 s, a reply without `end`, or a socket error. */
    TIMEOUT_OR_PROTOCOL(4),

    /** 5: the daemon rejected the request. */
    REJECTED(5),

    /** 6: isolad refused to start next to Storage Isolation. */
    REFUSED(6),

    /** 7: not run as root. */
    PERMISSION(7),

    /** Any other exit code, including 1, which the CLI never uses. */
    UNKNOWN(null),
    ;

    public companion object {
        public fun fromExit(exit: Int): EngineError = entries.firstOrNull { it.exitCode == exit } ?: UNKNOWN
    }
}

/** One isolad CLI call, classified. Build it with [EngineReply.parse]. */
public sealed interface EngineReply {
    /**
     * Exit 0 with a complete api=1 reply. [records] run from the `isolad` record to
     * the last record before `end`; anything after `end` is ignored.
     */
    public data class Ok(
        val version: String?,
        val records: List<Record>,
    ) : EngineReply {
        public fun first(kind: String): Record? = records.firstOrNull { it.kind == kind }

        public fun all(kind: String): List<Record> = records.filter { it.kind == kind }
    }

    /** The reply names an api other than 1: show "unsupported version" and parse no further. */
    public data class UnsupportedApi(
        val api: String?,
        val version: String?,
    ) : EngineReply

    /** Exit 0, but stdout never reached `end` (CONTROL-API §2): treat as truncated. */
    public data class Truncated(
        val lines: Int,
    ) : EngineReply

    /** Exit 0, but the first record is not `isolad`. */
    public data class Malformed(
        val reason: String,
    ) : EngineReply

    /** A non-zero exit. [code] and [message] come from the stderr `error` record when there is one. */
    public data class Failed(
        val exit: Int,
        val error: EngineError,
        val code: String?,
        val message: String?,
    ) : EngineReply

    public companion object {
        public const val API: String = "1"
        private const val END = "end"

        public fun parse(
            exit: Int,
            stdout: String,
            stderr: String,
        ): EngineReply {
            if (exit != 0) {
                val err = stderr.lineSequence().mapNotNull(Record::parse).firstOrNull { it.kind == "error" }
                return Failed(exit, EngineError.fromExit(exit), err?.get("code"), err?.get("message"))
            }
            val lines = stdout.lineSequence().map { it.removeSuffix("\r") }.toList()
            val end = lines.indexOf(END)
            if (end < 0) return Truncated(lines.count { it.isNotEmpty() })
            val records = lines.subList(0, end).mapNotNull(Record::parse)
            val head = records.firstOrNull()
            return when {
                head?.kind != "isolad" -> Malformed("the first record is not isolad")
                head.raw("api") != API -> UnsupportedApi(head["api"], head["version"])
                else -> Ok(head["version"], records)
            }
        }
    }
}
