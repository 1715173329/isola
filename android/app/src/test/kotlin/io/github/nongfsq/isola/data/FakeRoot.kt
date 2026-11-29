package io.github.nongfsq.isola.data

import io.github.nongfsq.isola.core.root.EngineCommand
import io.github.nongfsq.isola.core.root.ExecOutput
import io.github.nongfsq.isola.core.root.RootGateway
import io.github.nongfsq.isola.core.root.RootUnavailableException
import io.github.nongfsq.isola.core.root.RulesRead
import io.github.nongfsq.isola.core.rules.RuleFile
import kotlinx.coroutines.CompletableDeferred
import java.security.MessageDigest

/**
 * A root process in memory that behaves like `sirm.sh` and an api=1 engine: `commit`
 * checks the SHA and installs the bytes as sent, `restart` loads them, and `isolad rules`
 * reports every enabled rule active unless told otherwise.
 */
class FakeRoot(
    initial: String?,
) : RootGateway {
    var disk: ByteArray? = initial?.toByteArray()
    var engineRunning = true
    var rootDenied = false

    /** Fails the next commit with this `ERROR=` text. */
    var failNextCommit: String? = null

    /** Rules `isolad rules` reports in this state instead of `active`. */
    val notActive = mutableMapOf<String, String>()

    /** Set to hold commits until it completes. */
    var commitGate: CompletableDeferred<Unit>? = null

    val commits = mutableListOf<Pair<String, ByteArray>>()
    val reloads = mutableListOf<Int>()
    var backups = 0

    val sha: String get() = sha(disk)

    override suspend fun readRules(): RulesRead {
        if (rootDenied) throw RootUnavailableException(RootUnavailableException.Reason.DENIED, "root was denied")
        val bytes = disk ?: return RulesRead.MISSING
        return RulesRead(true, bytes, sha(bytes))
    }

    override suspend fun backend(): ExecOutput =
        ExecOutput.of(
            0,
            "CONFIG_EXISTS=${if (disk == null) 0 else 1}\nCONFIG_SHA=$sha\nBACKEND=engine\nENGINE_API=1\n" +
                if (engineRunning) "ENGINE_STATE=running\nSERVER_PID=42\n" else "ENGINE_STATE=stopped\nSERVER_PID=\n",
        )

    override suspend fun engine(command: EngineCommand): ExecOutput {
        if (!engineRunning) return ExecOutput.of(3, "", "error code=not-running message=-\n")
        val file = disk?.let(RuleFile::parse)
        val rules =
            file?.allRules.orEmpty().joinToString("") { r ->
                val state = notActive[r.name] ?: if (r.enabled) "active" else "disabled"
                "rule pkg=${r.name} user=${r.user} enabled=${if (r.enabled) 1 else 0} state=$state reason=-\n"
            }
        val records = if (command == EngineCommand.RULES) rules else ""
        return ExecOutput.of(
            0,
            "isolad api=1 version=test\nengine state=running pid=42\nrules state=ok\n${records}end\n",
        )
    }

    override suspend fun commit(
        expectedSha: String,
        bytes: ByteArray,
    ): ExecOutput {
        commitGate?.await()
        commits += expectedSha to bytes
        val failure = failNextCommit.also { failNextCommit = null }
        return when {
            failure != null -> {
                ExecOutput.of(1, "ERROR=$failure\n")
            }

            expectedSha != sha -> {
                ExecOutput.of(1, "CONFLICT=1\nERROR=configuration.json changed on disk\n")
            }

            else -> {
                val backup =
                    if (disk !=
                        null
                    ) {
                        "BACKUP=/data/adb/storage_isolation_rule_manager/backups/b${++backups}.json\n"
                    } else {
                        ""
                    }
                disk = bytes.copyOf()
                ExecOutput.of(0, "${backup}NEW_SHA=${sha(bytes)}\nOK=1\n")
            }
        }
    }

    override suspend fun reload(expectedRules: Int): ExecOutput {
        reloads += expectedRules
        return ExecOutput.of(0, "BACKEND=engine\nOLD_PID=42\nNEW_PID=42\nOK=1\n")
    }

    companion object {
        fun sha(bytes: ByteArray?): String =
            bytes?.let { MessageDigest.getInstance("SHA-256").digest(it).joinToString("") { b -> "%02x".format(b) } }
                ?: "none"
    }
}
