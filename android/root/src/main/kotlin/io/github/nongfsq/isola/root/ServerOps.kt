package io.github.nongfsq.isola.root

import android.system.ErrnoException
import android.system.Os
import io.github.nongfsq.isola.core.backup.Backups
import io.github.nongfsq.isola.core.diag.DiagnosticsFacts
import io.github.nongfsq.isola.core.diag.DiagnosticsReport
import io.github.nongfsq.isola.core.diag.EngineHealth
import io.github.nongfsq.isola.core.diag.RuleFileFacts
import io.github.nongfsq.isola.core.diag.ServerLog
import io.github.nongfsq.isola.core.engine.EngineReply
import io.github.nongfsq.isola.core.root.BackendProbe
import io.github.nongfsq.isola.core.sirm.BackendStatus
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** Owner, mode and SELinux label of a file, for diagnostics. */
internal data class FileMeta(
    val uid: Int,
    val gid: Int,
    /** Permission bits only, for example 0600. */
    val mode: Int,
    val label: String?,
)

/** Reads [FileMeta]; null when the file can't be stat'ed. */
internal fun interface FileMetaReader {
    fun read(path: String): FileMeta?
}

/** [FileMetaReader] over `android.system.Os` (root process only). */
internal object OsFileMetaReader : FileMetaReader {
    private const val PERMISSION_BITS = 0x1ff // 0777

    override fun read(path: String): FileMeta? =
        try {
            val st = Os.stat(path)
            val label =
                try {
                    String(Os.getxattr(path, "security.selinux"), Charsets.UTF_8).trimEnd('\u0000')
                } catch (_: ErrnoException) {
                    null
                }
            FileMeta(st.st_uid, st.st_gid, st.st_mode and PERMISSION_BITS, label)
        } catch (_: ErrnoException) {
            null
        }
}

/**
 * The version 2 calls (NA3.c): Storage Isolation's server facts, backups and restore, mounts,
 * and the N7 diagnostics. Reads are java.io, `/proc`, `isolad` and `logcat`; the one write,
 * [restore], goes through [RootOps.commit], so it shares the `RuleWriter`, its SHA check and
 * its write lock with every other write.
 */
internal class ServerOps(
    private val ops: RootOps,
    private val script: () -> String,
    private val paths: RootPaths = RootPaths(),
    private val sh: String = RootOps.SH,
    /** `logcat <args>`; tests replace it. */
    private val logcat: (List<String>) -> ExecResult = { args ->
        ProcessRunner.run(listOf("logcat") + args, timeoutMillis = LOGCAT_TIMEOUT)
    },
    private val meta: FileMetaReader = OsFileMetaReader,
) {
    /** `sirm.sh status`, then `sirm.sh loaded`: one reply with both commands' keys. */
    fun legacy(): ExecResult {
        val started = System.nanoTime()
        val path =
            try {
                script()
            } catch (e: IOException) {
                return failed("bundled sirm.sh unavailable: ${e.message}", ProcessRunner.EXIT_NOT_STARTED)
            }
        val status = ProcessRunner.run(listOf(sh, path, "status"), timeoutMillis = SIRM_TIMEOUT)
        val loaded = ProcessRunner.run(listOf(sh, path, "loaded"), timeoutMillis = SIRM_TIMEOUT)
        return ExecResult().apply {
            exit = if (status.exit != 0) status.exit else loaded.exit
            stdout = status.stdout + loaded.stdout
            stderr = status.stderr + loaded.stderr
            micros = (System.nanoTime() - started) / NANOS_PER_MICRO
        }
    }

    /** The newest [Backups.SHOWN] backups, newest first (by mtime, as `ls -t`), with their bytes. */
    fun backups(): BackupsBlob {
        val started = System.nanoTime()
        val blob = BackupsBlob().apply { entries = emptyList() }
        val files =
            paths.backupDir
                .listFiles()
                ?.filter { it.isFile && Backups.isBackupName(it.name) }
                ?.sortedByDescending { it.lastModified() }
        if (files == null) {
            blob.error = if (paths.backupDir.exists()) "cannot read ${paths.backupDir}" else null
        } else {
            var budget = CONTENT_BUDGET
            blob.total = files.size
            blob.entries =
                files.take(Backups.SHOWN).map { f ->
                    BackupFile().apply {
                        path = f.path
                        size = f.length()
                        mtime = f.lastModified() / MILLIS
                        bytes =
                            if (size <= budget) {
                                readOrNull(f)?.also { budget -= it.size }
                            } else {
                                null
                            }
                    }
                }
        }
        blob.micros = (System.nanoTime() - started) / NANOS_PER_MICRO
        return blob
    }

    /**
     * `sirm.sh restore <file> <sha>`: [file] must be a backup in the backups directory (by
     * name and by real path, no link); its bytes then go through [RootOps.commit], which
     * checks the SHA, backs up the current file first and installs by temp file and rename.
     */
    fun restore(
        file: String,
        expectedSha: String,
    ): CommitResult {
        val f = File(file)
        val inside =
            try {
                Backups.isBackupName(f.name) &&
                    f.parentFile?.canonicalFile == paths.backupDir.canonicalFile &&
                    !Files.isSymbolicLink(f.toPath()) &&
                    f.isFile
            } catch (_: IOException) {
                false
            }
        val bytes = if (inside) readOrNull(f) else null
        return when {
            !inside -> failedCommit("not a backup file")
            bytes == null -> failedCommit("cannot read the backup")
            else -> ops.commit(expectedSha, bytes)
        }
    }

    /** `sirm.sh mounts` semantics (sirm-contract §5): the engine's primary records, else `/proc`. */
    fun mounts(pkgs: List<String>): ExecResult {
        val started = System.nanoTime()
        val out = StringBuilder()
        val valid = pkgs.filter { PKG.matches(it) }
        pkgs.filterNot { PKG.matches(it) }.forEach { out.append("SKIP=").append(it).append('\n') }
        if (valid.isNotEmpty()) {
            val engine = if (probe().engineInstalled) engineMounts(valid) else null
            out.append(engine ?: procMounts(valid))
        }
        return ExecResult().apply {
            exit = 0
            stdout = out.toString().toByteArray()
            stderr = ByteArray(0)
            micros = (System.nanoTime() - started) / NANOS_PER_MICRO
        }
    }

    private fun engineMounts(pkgs: List<String>): String? {
        val r = ProcessRunner.run(listOf(paths.isolad.path, "mounts") + pkgs, timeoutMillis = ENGINE_TIMEOUT)
        val reply = EngineReply.parse(r.exit, r.stdout.decodeToString(), r.stderr.decodeToString())
        if (reply !is EngineReply.Ok) return null
        return reply.records
            .filter { it.kind == "mount" && it["primary"] == "1" && it["pid"] != null }
            .joinToString("") { "MOUNT=${it["pkg"]} ${it["pid"]} ${it["root"] ?: "-"} ${it["state"] ?: "-"}\n" }
    }

    /** For each running process of each package: the source of its `/storage/emulated/0` mount. */
    private fun procMounts(pkgs: List<String>): String {
        val wanted = pkgs.toSet()
        val byPkg = mutableMapOf<String, MutableList<Int>>()
        paths.proc
            .list()
            .orEmpty()
            .mapNotNull { it.toIntOrNull() }
            .sorted()
            .forEach { pid ->
                val name = argv0(File(paths.proc, "$pid/cmdline"))?.substringAfterLast('/')
                if (name != null && name in wanted) byPkg.getOrPut(name) { mutableListOf() } += pid
            }
        return buildString {
            for (p in pkgs) {
                for (pid in byPkg[p].orEmpty()) {
                    append(
                        "MOUNT=",
                    ).append(p).append(' ').append(pid).append(' ').append(storageSource(pid)).append('\n')
                }
            }
        }
    }

    private fun storageSource(pid: Int): String =
        try {
            File(paths.proc, "$pid/mountinfo").useLines { lines ->
                lines
                    .map {
                        it.split(
                            ' ',
                        )
                    }.firstOrNull { it.size > MOUNT_POINT && it[MOUNT_POINT] == STORAGE }
                    ?.get(ROOT_FIELD)
            } ?: "-"
        } catch (_: IOException) {
            "-"
        }

    /** N7: everything [DiagnosticsReport] needs, collected here; never the rule file's content. */
    fun diagnostics(): String {
        val started = System.nanoTime()
        val state = ops.readState()
        val read = state.toRead()
        val probe = read.backend
        val backend = BackendStatus.from(probe, read.rules.exists, read.rules.sha256)
        val m = if (read.rules.exists) meta.read(paths.rulesFile.path) else null
        val rules =
            RuleFileFacts(
                exists = read.rules.exists,
                sha256 = read.rules.sha256,
                size =
                    if (read.rules.exists) {
                        read.rules.bytes.size
                            .toLong()
                    } else {
                        null
                    },
                uid = m?.uid,
                gid = m?.gid,
                mode = m?.mode?.let { Integer.toOctalString(it) },
                label = m?.label,
            )
        var facts = DiagnosticsFacts(backend, rules)
        if (probe.isoladExecutable) {
            val version = ops.engine("version")
            val log = logcat(listOf("-d", "-s", EngineHealth.TAG))
            facts =
                facts.copy(
                    engineStatusExit = probe.engineStatus?.exit,
                    engineStatus = probe.engineStatus?.stdoutText,
                    engineVersion = version.stdout.decodeToString(),
                    engineHealth = EngineHealth.matching(log.stdout.decodeToString()),
                )
        }
        if (!probe.engineInstalled) {
            val log = logcat(listOf("-d", "-v", "brief", "${ServerLog.TAG}:V", "*:S"))
            facts =
                facts.copy(
                    daemonPid = probe.daemonPid,
                    zygiskModule = zygiskVersion(),
                    serverErrors = ServerLog.errors(log.stdout.decodeToString(), probe.serverPid),
                )
        }
        val millis = (System.nanoTime() - started) / NANOS_PER_MILLI
        return DiagnosticsReport.build(facts.copy(millis = millis))
    }

    /** sirm.sh `status`'s `ZYGISK_VERSION`, when the module is there and not turned off. */
    private fun zygiskVersion(): String? {
        val dir = paths.zygiskDir
        val on = dir.isDirectory && !File(dir, "disable").exists() && !File(dir, "remove").exists()
        val prop = if (on) readOrNull(File(dir, "module.prop"))?.decodeToString() else null
        return when {
            !on -> {
                null
            }

            prop == null -> {
                "?"
            }

            else -> {
                prop
                    .lineSequence()
                    .firstOrNull { it.startsWith("version=") }
                    ?.substringAfter('=')
                    ?.trim() ?: "?"
            }
        }
    }

    private fun probe(): BackendProbe = ops.readState().toRead().backend

    companion object {
        /** sirm-contract §1: package names. */
        private val PKG = Regex("[A-Za-z0-9._]+")
        private const val STORAGE = "/storage/emulated/0"
        private const val ROOT_FIELD = 3
        private const val MOUNT_POINT = 4
        private const val SIRM_TIMEOUT = 20_000L
        private const val ENGINE_TIMEOUT = 15_000L
        private const val LOGCAT_TIMEOUT = 10_000L
        private const val NANOS_PER_MICRO = 1_000L
        private const val NANOS_PER_MILLI = 1_000_000L
        private const val MILLIS = 1_000L

        /** Bytes of backup content sent in one Binder reply, well under its 1 MB limit. */
        private const val CONTENT_BUDGET = 512L * 1024
    }
}

private fun readOrNull(f: File): ByteArray? =
    try {
        f.readBytes()
    } catch (_: IOException) {
        null
    }

private fun argv0(cmdline: File): String? =
    try {
        val bytes = cmdline.readBytes()
        val end = bytes.indexOf(0).takeIf { it >= 0 } ?: bytes.size
        String(bytes, 0, end, Charsets.UTF_8).takeIf { it.isNotEmpty() }
    } catch (_: IOException) {
        null
    }

private fun failed(
    message: String,
    exit: Int,
): ExecResult =
    ExecResult().apply {
        this.exit = exit
        stdout = "ERROR=$message\n".toByteArray()
        stderr = ByteArray(0)
    }

private fun failedCommit(reason: String): CommitResult =
    CommitResult().apply {
        outcome = CommitResult.FAILED
        this.reason = reason
        written = false
    }
