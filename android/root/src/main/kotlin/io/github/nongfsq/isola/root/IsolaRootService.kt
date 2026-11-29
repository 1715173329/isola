package io.github.nongfsq.isola.root

import android.content.Intent
import android.os.IBinder
import com.topjohnwu.superuser.ipc.RootService
import java.io.File
import java.io.IOException

/**
 * The libsu RootService: the app's only root path (ADR-0002 decision 1). libsu starts it
 * in a root process from the APK and the app binds it over AIDL.
 */
class IsolaRootService : RootService() {
    override fun onBind(intent: Intent): IBinder = RootImpl(RootOps(ScriptInstaller(assets)::verifiedPath))
}

/** The Binder object: [IIsolaRoot] over [RootOps], which holds the logic (and its tests). */
internal class RootImpl(
    private val ops: RootOps,
) : IIsolaRoot.Stub() {
    override fun version(): Int = IIsolaRoot.VERSION

    override fun readRules(): RulesBlob = ops.readRules()

    override fun backend(): ExecResult = ops.backend()

    override fun engine(command: String): ExecResult = ops.engine(command)

    override fun commit(
        expectedSha: String,
        bytes: ByteArray,
    ): ExecResult = ops.commit(expectedSha, bytes)

    override fun reload(expectedRules: Int): ExecResult = ops.reload(expectedRules)
}

/**
 * The root service's calls, in the root process. It reads the rule file itself and never writes it:
 * every write is `sirm.sh commit` from the verified bundled copy (ADR-0002 decision 2).
 * Arguments that reach a program are checked here, so a bad call runs nothing.
 */
internal class RootOps(
    /** The verified bundled script's path; throws [IOException] when it can't be installed. */
    private val script: () -> String,
    private val rulesFile: File = File(RULES_PATH),
    private val isolad: String = ISOLAD_PATH,
    private val sh: String = SH,
) {
    /** One write or reload at a time in this process (ADR-0002 decision 4). */
    private val writeLock = Any()

    fun readRules(): RulesBlob =
        RulesBlob().apply {
            sha256 = NO_FILE
            bytes = ByteArray(0)
            exists = rulesFile.exists()
            if (exists) {
                try {
                    bytes = rulesFile.readBytes()
                    sha256 = ScriptInstaller.sha256(bytes)
                } catch (e: IOException) {
                    error = e.message ?: e.javaClass.simpleName
                }
            }
        }

    fun backend(): ExecResult = sirm(listOf("status"), timeoutMillis = READ_TIMEOUT)

    fun engine(command: String): ExecResult {
        if (command !in ENGINE_COMMANDS) return refused("engine command not allowed: $command")
        return ProcessRunner.run(listOf(isolad, command), timeoutMillis = READ_TIMEOUT)
    }

    fun commit(
        expectedSha: String,
        bytes: ByteArray,
    ): ExecResult {
        if (!SHA.matches(expectedSha)) return refused("expected sha must be 64 hex digits or none")
        return synchronized(writeLock) {
            sirm(listOf("commit", expectedSha, bytes.size.toString()), bytes, WRITE_TIMEOUT)
        }
    }

    fun reload(expectedRules: Int): ExecResult =
        synchronized(writeLock) {
            sirm(listOf("restart", expectedRules.coerceAtLeast(0).toString()), timeoutMillis = RELOAD_TIMEOUT)
        }

    private fun sirm(
        args: List<String>,
        stdin: ByteArray? = null,
        timeoutMillis: Long,
    ): ExecResult {
        val path =
            try {
                script()
            } catch (e: IOException) {
                return refused("bundled sirm.sh unavailable: ${e.message}", ProcessRunner.EXIT_NOT_STARTED)
            }
        return ProcessRunner.run(listOf(sh, path) + args, stdin, timeoutMillis)
    }

    private fun refused(
        message: String,
        exit: Int = EXIT_USAGE,
    ): ExecResult =
        ExecResult().apply {
            this.exit = exit
            stdout = "ERROR=$message\n".toByteArray()
            stderr = ByteArray(0)
        }

    companion object {
        const val RULES_PATH: String = "/data/adb/storage-isolation/configuration.json"
        const val ISOLAD_PATH: String = "/data/adb/modules/isola_engine/bin/isolad"
        private const val SH = "/system/bin/sh"
        private const val NO_FILE = "none"
        private const val EXIT_USAGE = 2
        private val ENGINE_COMMANDS = setOf("status", "rules", "version")
        private val SHA = Regex("[0-9a-f]{64}|none")

        private const val READ_TIMEOUT = 15_000L
        private const val WRITE_TIMEOUT = 20_000L

        /** `restart` waits up to 15 s for Storage Isolation, or 10 s for isolad to start, then reloads. */
        private const val RELOAD_TIMEOUT = 45_000L
    }
}
