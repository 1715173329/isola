package io.github.nongfsq.isola.core.root

import io.github.nongfsq.isola.core.engine.EngineReply
import io.github.nongfsq.isola.core.engine.EngineSnapshot
import io.github.nongfsq.isola.core.sirm.CommitOutcome

/**
 * The app's view of the root process (ADR-0001 "Root service interface", ADR-0002 and its
 * Amendment 1).
 *
 * `:root` implements it over the libsu RootService; tests use fakes. Every call is a
 * suspend call that never runs on the main thread. A call that cannot reach the root
 * process throws [RootUnavailableException]; anything the root side ran comes back as a
 * value, whatever its exit code.
 *
 * Reads never run `sirm.sh` (Amendment 1): [readState] is java.io plus `isolad`. Writes and
 * reloads still go through the bundled `sirm.sh`.
 */
public interface RootGateway {
    /** The rule file and the facts that decide the backend, in one root call. */
    public suspend fun readState(): RootRead

    /** `isolad <command>` for one read-only api=1 command (CONTROL-API §3). */
    public suspend fun engine(command: EngineCommand): ExecOutput

    /**
     * Writes [bytes] as the rule file if its sha256 is still [expectedSha] (`none` for no
     * file). The root side's `RuleWriter` does it; see its contract.
     */
    public suspend fun commit(
        expectedSha: String,
        bytes: ByteArray,
    ): CommitOutcome

    /** `sirm.sh restart <expectedRules>`: asks the backend to load the file. */
    public suspend fun reload(expectedRules: Int): ExecOutput

    /**
     * NA3.b. The folders under internal storage's [path] (`""` for the top), [depth] 1 or 2
     * levels down, with `sirm.sh dirs` semantics, read by java.io in the root process.
     */
    public suspend fun listDirs(
        path: String,
        depth: Int,
    ): DirListing

    /**
     * NA3.b. The `MANAGE_EXTERNAL_STORAGE` app-op of each package (`sirm.sh appinfo`). Package
     * names that aren't `[A-Za-z0-9._]+` are skipped, so they have no entry.
     */
    public suspend fun manageStorageOps(packages: List<String>): Map<String, ManageMode>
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

/** [RootGateway.readState]: the rule file, the backend facts, and the time the root side took. */
public class RootRead(
    public val rules: RulesRead,
    public val backend: BackendProbe,
    /** Wall time of the whole read in the root process. */
    public val micros: Long = 0,
)

/**
 * What the root side found out about the backends, unjudged. `BackendStatus.from` turns it
 * into the backend the app uses, with the same rules `sirm.sh status` has (`engine_installed`).
 */
public data class BackendProbe(
    /** `isolad` exists and is executable. */
    val isoladExecutable: Boolean = false,
    /** The engine module has a `disable` file. */
    val engineDisableFile: Boolean = false,
    /** The engine module has a `remove` file. */
    val engineRemoveFile: Boolean = false,
    /** `isolad status`; null when isolad is not executable. */
    val engineStatus: ExecOutput? = null,
    /** `isolad version`; only asked for when `status` gave no complete reply. */
    val engineVersion: ExecOutput? = null,
    /**
     * Rikka's server: looked up on both backends, so the engine path can warn when it runs too.
     * On the engine path a server that starts can take up to 10 s to show here: the root side
     * rescans /proc in the background (a full scan on every read cost about 36 ms on the
     * Pixel 7). The daemon and the version file are
     * only looked up when the engine is not the backend.
     */
    val serverPid: Int? = null,
    /** The server's `.server_version` file. */
    val serverVersion: String? = null,
    val daemonPid: Int? = null,
) {
    /** `isolad status` as an api=1 snapshot; null when it gave no complete supported reply. */
    val engineSnapshot: EngineSnapshot? by lazy {
        engineStatus?.let { out ->
            (EngineReply.parse(out.exit, out.stdoutText, out.stderrText) as? EngineReply.Ok)?.let(EngineSnapshot::from)
        }
    }

    /**
     * The engine is the backend: `sirm.sh`'s `engine_installed`. isolad is executable, and
     * either the module is not turned off, or it is but the running engine (0.2.0 or later)
     * reports `pending`, so it keeps isolating until the reboot (CONTROL-API §6).
     */
    val engineInstalled: Boolean
        get() = isoladExecutable && (!(engineDisableFile || engineRemoveFile) || engineSnapshot?.pending != null)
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
