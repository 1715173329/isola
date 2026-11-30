package io.github.nongfsq.isola.root

import android.content.Intent
import android.os.IBinder
import com.topjohnwu.superuser.ipc.RootService
import io.github.nongfsq.isola.core.engine.EngineReply
import io.github.nongfsq.isola.core.root.BackendProbe
import io.github.nongfsq.isola.root.writer.InProcessRuleWriter
import java.io.File
import java.io.IOException

/**
 * The libsu RootService: the app's only root path (ADR-0002 decision 1). libsu starts it
 * in a root process from the APK and the app binds it over AIDL.
 *
 * The rule file is written by the Kotlin writer ([InProcessRuleWriter]), which passed the
 * differential test against `sirm.sh commit` (ADR-0002 Amendment 1). `SirmRuleWriter` stays
 * the fallback: pass `writer = SirmRuleWriter(script)`, RootOps's default, to go back.
 */
class IsolaRootService : RootService() {
    override fun onBind(intent: Intent): IBinder {
        val script = ScriptInstaller(assets)::verifiedPath
        val ops =
            RootOps(script, socket = LocalEngineSocket(), writer = InProcessRuleWriter(), appOps = PlatformAppOps(this))
        return RootImpl(ops, ServerOps(ops, script), SettingsOps(script))
    }
}

/** The Binder object: [IIsolaRoot] over [RootOps], which holds the logic (and its tests). */
@Suppress("TooManyFunctions") // One override per AIDL call; the logic is in RootOps and ServerOps.
internal class RootImpl(
    private val ops: RootOps,
    private val server: ServerOps,
    private val settings: SettingsOps,
) : IIsolaRoot.Stub() {
    override fun version(): Int = IIsolaRoot.VERSION

    override fun readState(): StateBlob = ops.readState()

    override fun engine(command: String): ExecResult = ops.engine(command)

    override fun commit(
        expectedSha: String,
        bytes: ByteArray,
    ): CommitResult = ops.commit(expectedSha, bytes)

    override fun reload(expectedRules: Int): ExecResult = ops.reload(expectedRules)

    // Version 2 (NA3.c): the server sheet, backups and diagnostics.
    override fun legacy(): ExecResult = server.legacy()

    override fun backups(): BackupsBlob = server.backups()

    override fun restore(
        file: String,
        expectedSha: String,
    ): CommitResult = server.restore(file, expectedSha)

    override fun mounts(pkgs: Array<String>): ExecResult = server.mounts(pkgs.toList())

    override fun diagnostics(): String = server.diagnostics()

    // Version 2 (NA3.b): the folder tree and the All-files app-op.
    override fun listDirs(
        path: String,
        depth: Int,
    ): DirsResult = ops.listDirs(path, depth)

    override fun manageStorageOps(packages: Array<String>): AppOpsResult = ops.manageStorageOps(packages)

    // Version 2 (NA3.d): the S7 settings.
    override fun setNotify(on: Boolean): ExecResult = settings.setNotify(on)

    override fun forceStop(pkgs: Array<String>): ExecResult = settings.forceStop(pkgs.toList())
}

/** Where the root service looks. Tests point it at a temp directory. */
internal data class RootPaths(
    val rulesFile: File = File(RootOps.RULES_PATH),
    /** The engine module: `bin/isolad`, and the `disable` / `remove` files. */
    val engineDir: File = File(RootOps.ENGINE_DIR),
    /** Storage Isolation's data dir, for `.server_version`. */
    val siDir: File = File("/data/adb/storage-isolation"),
    val proc: File = File("/proc"),
    /** Isola's data dir (sirm-contract §1), for `backups/`. */
    val dataDir: File = File("/data/adb/storage_isolation_rule_manager"),
    /** Storage Isolation's Zygisk module, for its version in diagnostics. */
    val zygiskDir: File = File("/data/adb/modules/zygisk-storage-isolation"),
    /** Internal storage as root sees it, under FUSE: what `listDirs` reads. */
    val media: File = File("/data/media/0"),
) {
    val isolad: File get() = File(engineDir, "bin/isolad")
    val backupDir: File get() = File(dataDir, "backups")
}

/**
 * The root service's calls, in the root process (ADR-0002 and Amendment 1).
 *
 * - **Reads** are java.io and `isolad` only, never `sirm.sh`: the rule file and its sha256,
 *   then the backend facts that `BackendStatus.from(BackendProbe)` judges.
 * - **Writes** go through the [writer] ([RuleWriter]); reloads through `sirm.sh restart`.
 *
 * Arguments that reach a program are checked here, so a bad call runs nothing.
 */
internal class RootOps(
    /** The verified bundled script's path; throws [IOException] when it can't be installed. */
    private val script: () -> String,
    private val paths: RootPaths = RootPaths(),
    socket: EngineSocket? = null,
    private val writer: RuleWriter = SirmRuleWriter(script),
    private val sh: String = SH,
    private val appOps: AppOpsReader = CliAppOps(),
) {
    private val engineClient = EngineClient(paths.isolad.path, socket)
    private val dirs = DirLister(paths.media)

    /** Rikka's server on the engine path: looked up on every read, so not a scan each time. */
    private val serverBesideEngine = ProcessWatch(SERVER, paths.proc)

    /** One write or reload at a time in this process (ADR-0002 decision 4). */
    private val writeLock = Any()

    fun readState(): StateBlob {
        val started = System.nanoTime()
        val blob = StateBlob()
        blob.rules = readRules()
        blob.isoladExecutable = paths.isolad.canExecute()
        blob.engineDisableFile = File(paths.engineDir, "disable").exists()
        blob.engineRemoveFile = File(paths.engineDir, "remove").exists()
        if (blob.isoladExecutable) {
            val status = engineClient.run("status")
            blob.engineStatus = status
            val reply = EngineReply.parse(status.exit, status.stdout.decodeToString(), status.stderr.decodeToString())
            // As sirm.sh: without a complete status, `version` says whether the api is supported.
            if (reply !is EngineReply.Ok && reply !is EngineReply.UnsupportedApi) {
                blob.engineVersion = engineClient.run("version")
            }
        }
        val probe =
            BackendProbe(
                blob.isoladExecutable,
                blob.engineDisableFile,
                blob.engineRemoveFile,
                blob.engineStatus?.toOutput(),
                blob.engineVersion?.toOutput(),
            )
        if (!probe.engineInstalled) {
            val pids = ProcScan.pids(setOf(SERVER, DAEMON), paths.proc)
            blob.serverPid = pids[SERVER] ?: 0
            blob.daemonPid = pids[DAEMON] ?: 0
            blob.serverVersion = readText(File(paths.siDir, ".server_version"))
        } else {
            // Rikka's server next to the engine: both apply rules at app start, so S1 and S7 warn.
            // A server that starts shows up within ProcessWatch's interval (10 s), scanned off the read.
            blob.serverPid = serverBesideEngine.pid()
        }
        blob.micros = (System.nanoTime() - started) / NANOS_PER_MICRO
        return blob
    }

    private fun readRules(): RulesBlob =
        RulesBlob().apply {
            sha256 = NO_FILE
            bytes = ByteArray(0)
            exists = paths.rulesFile.exists()
            if (exists) {
                try {
                    bytes = paths.rulesFile.readBytes()
                    sha256 = ScriptInstaller.sha256(bytes)
                } catch (e: IOException) {
                    error = e.message ?: e.javaClass.simpleName
                }
            }
        }

    private fun readText(file: File): String? =
        try {
            file.takeIf { it.isFile }?.readText()
        } catch (_: IOException) {
            null
        }

    fun engine(command: String): ExecResult {
        if (command !in ENGINE_COMMANDS) return refused("engine command not allowed: $command")
        return engineClient.run(command)
    }

    fun commit(
        expectedSha: String,
        bytes: ByteArray,
    ): CommitResult {
        val started = System.nanoTime()
        if (!SHA.matches(expectedSha)) {
            return CommitResult().apply {
                outcome = CommitResult.FAILED
                reason = "expected sha must be 64 hex digits or none"
            }
        }
        val outcome = synchronized(writeLock) { writer.commit(expectedSha, bytes) }
        return outcome.toResult((System.nanoTime() - started) / NANOS_PER_MICRO)
    }

    fun reload(expectedRules: Int): ExecResult =
        synchronized(writeLock) {
            sirm(listOf("restart", expectedRules.coerceAtLeast(0).toString()), timeoutMillis = RELOAD_TIMEOUT)
        }

    /** `sirm.sh dirs` semantics by java.io ([DirLister]). */
    fun listDirs(
        path: String,
        depth: Int,
    ): DirsResult = dirs.list(path, depth)

    /** `sirm.sh appinfo` semantics: package names that aren't `[A-Za-z0-9._]+` are skipped. */
    fun manageStorageOps(packages: Array<String>): AppOpsResult {
        val started = System.nanoTime()
        val valid = packages.filter { PACKAGE.matches(it) }.distinct()
        return AppOpsResult().apply {
            this.packages = valid.toTypedArray()
            modes = Array(valid.size) { appOps.mode(valid[it]) }
            micros = (System.nanoTime() - started) / NANOS_PER_MICRO
        }
    }

    private fun sirm(
        args: List<String>,
        timeoutMillis: Long,
    ): ExecResult {
        val path =
            try {
                script()
            } catch (e: IOException) {
                return refused("bundled sirm.sh unavailable: ${e.message}", ProcessRunner.EXIT_NOT_STARTED)
            }
        return ProcessRunner.run(listOf(sh, path) + args, timeoutMillis = timeoutMillis)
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
        const val ENGINE_DIR: String = "/data/adb/modules/isola_engine"
        const val SH: String = "/system/bin/sh"
        private const val SERVER = "storage_isolation"
        private const val DAEMON = "storage_isolation_daemon"
        private const val NO_FILE = "none"
        private const val EXIT_USAGE = 2
        private const val NANOS_PER_MICRO = 1_000L
        private val ENGINE_COMMANDS = setOf("status", "rules", "version")
        private val SHA = Regex("[0-9a-f]{64}|none")
        private val PACKAGE = Regex("[A-Za-z0-9._]+")

        /** `restart` waits up to 15 s for Storage Isolation, or 10 s for isolad to start, then reloads. */
        private const val RELOAD_TIMEOUT = 45_000L
    }
}
