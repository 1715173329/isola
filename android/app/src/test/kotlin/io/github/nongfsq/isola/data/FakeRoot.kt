package io.github.nongfsq.isola.data

import io.github.nongfsq.isola.core.root.BackendProbe
import io.github.nongfsq.isola.core.root.DirListing
import io.github.nongfsq.isola.core.root.EngineCommand
import io.github.nongfsq.isola.core.root.ExecOutput
import io.github.nongfsq.isola.core.root.ManageMode
import io.github.nongfsq.isola.core.root.RootGateway
import io.github.nongfsq.isola.core.root.RootRead
import io.github.nongfsq.isola.core.root.RootUnavailableException
import io.github.nongfsq.isola.core.root.RulesRead
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.core.sirm.CommitOutcome
import kotlinx.coroutines.CompletableDeferred
import java.security.MessageDigest

/**
 * A root process in memory that behaves like the RuleWriter and an api=1 engine: `commit`
 * checks the SHA and installs the bytes as sent, `restart` loads them, and `isolad rules`
 * reports every enabled rule active unless told otherwise.
 */
class FakeRoot(
    initial: String?,
) : RootGateway {
    var disk: ByteArray? = initial?.toByteArray()
    var engineRunning = true
    var rootDenied = false

    /** Fails the next commit with this reason; [failWritten] says whether the file changed anyway. */
    var failNextCommit: String? = null
    var failWritten = false

    /** The running engine's `pending` value (`-` for none). */
    var pending = "-"

    /** Throws [RootUnavailableException] from the next commit, after writing when set. */
    var dieInNextCommit: Boolean = false

    /** Rules `isolad rules` reports in this state instead of `active`. */
    val notActive = mutableMapOf<String, String>()

    /** Set to hold commits until it completes. */
    var commitGate: CompletableDeferred<Unit>? = null

    val commits = mutableListOf<Pair<String, ByteArray>>()
    val reloads = mutableListOf<Int>()
    var backups = 0

    /** `listDirs` replies by path; any other path is missing. */
    val dirs = mutableMapOf<String, DirListing>()

    /** `manageStorageOps` modes by package; any other package is `default`. */
    val manageModes = mutableMapOf<String, ManageMode>()

    val sha: String get() = sha(disk)

    override suspend fun readState(): RootRead {
        if (rootDenied) throw RootUnavailableException(RootUnavailableException.Reason.DENIED, "root was denied")
        val bytes = disk
        val rules = if (bytes == null) RulesRead.MISSING else RulesRead(true, bytes, sha(bytes))
        val status = engine(EngineCommand.STATUS)
        val version = ExecOutput.of(0, "isolad api=1 version=$VERSION\nend\n").takeIf { status.exit != 0 }
        return RootRead(rules, BackendProbe(isoladExecutable = true, engineStatus = status, engineVersion = version))
    }

    override suspend fun engine(command: EngineCommand): ExecOutput {
        if (!engineRunning) return ExecOutput.of(3, "", "error code=not-running message=-\n")
        val file = disk?.let { runCatching { RuleFile.parse(it) }.getOrNull() }
        val rules =
            file?.allRules.orEmpty().joinToString("") { r ->
                val state = notActive[r.name] ?: if (r.enabled) "active" else "disabled"
                "rule pkg=${r.name} user=${r.user} enabled=${if (r.enabled) 1 else 0} state=$state reason=-\n"
            }
        val records = if (command == EngineCommand.RULES) rules else ""
        return ExecOutput.of(
            0,
            "isolad api=1 version=$VERSION\nengine state=running pid=42 pending=$pending\n" +
                "rules state=ok\n${records}end\n",
        )
    }

    override suspend fun commit(
        expectedSha: String,
        bytes: ByteArray,
    ): CommitOutcome {
        commitGate?.await()
        commits += expectedSha to bytes
        val failure = failNextCommit.also { failNextCommit = null }
        if (dieInNextCommit) {
            dieInNextCommit = false
            disk = bytes.copyOf()
            throw RootUnavailableException(RootUnavailableException.Reason.FAILED, "the root service died")
        }
        return when {
            failure != null -> {
                if (failWritten) disk = bytes.copyOf()
                CommitOutcome.Failed(failure, failWritten)
            }

            expectedSha != sha -> {
                CommitOutcome.Conflict
            }

            else -> {
                val backup = disk?.let { "/data/adb/storage_isolation_rule_manager/backups/b${++backups}.json" }
                disk = bytes.copyOf()
                CommitOutcome.Saved(sha(bytes), backup)
            }
        }
    }

    override suspend fun reload(expectedRules: Int): ExecOutput {
        reloads += expectedRules
        return ExecOutput.of(0, "BACKEND=engine\nOLD_PID=42\nNEW_PID=42\nOK=1\n")
    }

    override suspend fun listDirs(
        path: String,
        depth: Int,
    ): DirListing = dirs[path] ?: DirListing.Missing

    override suspend fun manageStorageOps(packages: List<String>): Map<String, ManageMode> =
        packages.associateWith { manageModes[it] ?: ManageMode.DEFAULT }

    companion object {
        const val VERSION = "0.2.0"

        fun sha(bytes: ByteArray?): String =
            bytes?.let { MessageDigest.getInstance("SHA-256").digest(it).joinToString("") { b -> "%02x".format(b) } }
                ?: "none"
    }
}
