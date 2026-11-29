package io.github.nongfsq.isola.core.root

/**
 * The app's view of the root process (ADR-0001 "Root service interface", ADR-0002).
 *
 * `:root` implements it over the libsu RootService; tests use fakes. Every call is a
 * suspend call that never runs on the main thread. A call that cannot reach the root
 * process throws [RootUnavailableException]; anything the root side ran comes back as
 * an [ExecOutput], whatever its exit code.
 */
public interface RootGateway {
    /** The rule file read directly (java.io), with its sha256. No shell. */
    public suspend fun readRules(): RulesRead

    /** `sirm.sh status` from the bundled script (sirm-contract §5). */
    public suspend fun backend(): ExecOutput

    /** `isolad <command>` for one read-only api=1 command (CONTROL-API). */
    public suspend fun engine(command: EngineCommand): ExecOutput

    /**
     * `sirm.sh commit <expectedSha> <bytes.size>` with [bytes] on stdin (sirm-contract §4).
     * [expectedSha] is the sha256 of the file the edit was made on, or `none`.
     */
    public suspend fun commit(
        expectedSha: String,
        bytes: ByteArray,
    ): ExecOutput

    /** `sirm.sh restart <expectedRules>`: asks the backend to load the file. */
    public suspend fun reload(expectedRules: Int): ExecOutput
}

/** The read-only isolad commands the root service runs. Writes go through `sirm.sh` only. */
public enum class EngineCommand(
    public val wire: String,
) {
    STATUS("status"),
    RULES("rules"),
    VERSION("version"),
}

/** One process run as root. [stdout] and [stderr] are the raw bytes. */
public class ExecOutput(
    public val exit: Int,
    public val stdout: ByteArray,
    public val stderr: ByteArray,
    /** Time spent in the root process, for the diagnostics timing ring (N7). */
    public val micros: Long = 0,
) {
    public val stdoutText: String get() = stdout.toString(Charsets.UTF_8)
    public val stderrText: String get() = stderr.toString(Charsets.UTF_8)

    public companion object {
        public fun of(
            exit: Int,
            stdout: String,
            stderr: String = "",
        ): ExecOutput = ExecOutput(exit, stdout.toByteArray(), stderr.toByteArray())
    }
}

/** The rule file as read. [sha256] is `none` and [bytes] empty when the file is missing. */
public class RulesRead(
    public val exists: Boolean,
    public val bytes: ByteArray,
    public val sha256: String,
    /** Why the read failed, when the file exists but could not be read. */
    public val error: String? = null,
) {
    public companion object {
        public const val NO_FILE_SHA: String = "none"

        public val MISSING: RulesRead = RulesRead(false, ByteArray(0), NO_FILE_SHA)
    }
}

/** The root process is not there: root was denied, or the service could not start or died. */
public class RootUnavailableException(
    public val reason: Reason,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    public enum class Reason {
        /** The root manager said no, or no `su` exists. */
        DENIED,

        /** Root was granted, but the service did not start or did not answer. */
        FAILED,
    }
}
