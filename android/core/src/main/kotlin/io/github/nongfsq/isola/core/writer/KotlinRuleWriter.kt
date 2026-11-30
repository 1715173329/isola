package io.github.nongfsq.isola.core.writer

import java.io.IOException
import java.security.MessageDigest
import java.time.Clock

/**
 * The rule-file writer of ADR-0002 Amendment 1: `sirm.sh commit` done in the root
 * process, with the same steps, the same files and the same reply.
 *
 * In order (sirm-contract §4):
 * 1. usage, then the data dir and `backups/` exist with mode 700 (`ensure_dirs`);
 * 2. size, then shape ([RuleShape]);
 * 3. the SHA check: the file on disk must still be [commit]'s `expectedSha` (`none` for
 *    no file), or the reply is `CONFLICT=1` and nothing is backed up or written;
 * 4. the backup first ([BackupPolicy]): the current bytes, owner and times, mode 600,
 *    then retention, then `fsync` of the file and of `backups/`;
 * 5. a temp file in the rule file's own directory, `root:root`, the current file's
 *    permission bits ([keptMode]; 600 for a new file), the current file's SELinux label
 *    (or `u:object_r:adb_data_file:s0`), `fsync`, then `rename`
 *    over the rule file and `fsync` of the directory. No global `sync`.
 *
 * Where `sirm.sh` ignores a failure (`chown`, `chmod`, `chcon`, the final `sync`) this
 * writer ignores it too. Two differences, both on paths `sirm.sh` can't reach in a
 * working tree: a failed `fsync` of the temp file fails the write instead of being
 * ignored, and a backup cut short by an error is removed instead of left behind.
 *
 * One write runs at a time per instance. Callers still keep one write in flight, as the
 * contract asks, because the SHA check and the rename are two steps.
 */
public class KotlinRuleWriter(
    private val fs: WriterFs,
    public val paths: RulePaths = RulePaths(),
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    /** `sirm.sh commit <expectedSha> <bytes.size>` with [bytes] on stdin. */
    public fun commit(
        expectedSha: String,
        bytes: ByteArray,
    ): WriteReply = commit(expectedSha, bytes.size.toString(), bytes)

    /**
     * `sirm.sh commit <expectedSha> <declaredLength>` with [bytes] on stdin, with the
     * arguments as text, as the shell gets them. The differential test uses this form.
     */
    @Synchronized
    public fun commit(
        expectedSha: String,
        declaredLength: String,
        bytes: ByteArray,
    ): WriteReply {
        val out = ArrayList<String>(INITIAL_LINES)
        return try {
            write(expectedSha, declaredLength, bytes, out)
            out += "OK=1"
            WriteReply(0, out)
        } catch (e: WriteFailure) {
            out += "ERROR=${e.message}"
            WriteReply(1, out)
        } catch (e: IOException) {
            // a stat or a listing that failed for a reason other than "not there"
            out += "ERROR=${e.message?.lineSequence()?.firstOrNull().orEmpty()}"
            WriteReply(1, out)
        }
    }

    private fun write(
        expectedSha: String,
        declaredLength: String,
        bytes: ByteArray,
        out: MutableList<String>,
    ) {
        if (expectedSha.isEmpty() || declaredLength.isEmpty() || declaredLength.any { it !in '0'..'9' }) fail(USAGE)
        ensureDirs()
        RuleShape.sizeError(bytes, declaredLength)?.let(::fail)
        RuleShape.shapeError(bytes)?.let(::fail)

        val current = readCurrent()
        if (expectedSha != current.sha) {
            out += "CONFLICT=1"
            fail(
                "configuration.json changed on disk since it was loaded " +
                    "(expected $expectedSha, found ${current.sha}); reload first",
            )
        }
        if (current.bytes != null && current.stat != null) {
            out += "BACKUP=${backup(current.bytes, current.stat)}"
        }
        install(bytes, keptMode(current.stat))
        out += "NEW_SHA=${sha256(bytes)}"
    }

    // ensure_dirs: mkdir -p "$BACKUP_DIR"; chmod 700 "$DATA_DIR" "$BACKUP_DIR"
    private fun ensureDirs() {
        if (!mkdirs(paths.backupDir)) fail("cannot create ${paths.backupDir}")
        ignore { fs.chmod(paths.dataDir, DIR_MODE) }
        ignore { fs.chmod(paths.backupDir, DIR_MODE) }
    }

    // mkdir -p: each missing directory from the top, mode 700 (umask 077 in sirm.sh)
    private fun mkdirs(dir: String): Boolean {
        val st = fs.stat(dir)
        val parent = dir.substringBeforeLast('/', "")
        return when {
            st != null -> st.isDirectory
            parent.isNotEmpty() && !mkdirs(parent) -> false
            else -> ignoring { fs.mkdir(dir, DIR_MODE) } != null || fs.stat(dir)?.isDirectory == true
        }
    }

    private class Current(
        val bytes: ByteArray?,
        val stat: FileStat?,
        val sha: String,
    )

    // sha_of: "none" unless [ -f ]; a file that can't be read gives an empty sha, as
    // `sha256sum` printing nothing does.
    private fun readCurrent(): Current {
        val st = fs.stat(paths.config)
        if (st == null || !st.isRegularFile) return Current(null, null, NO_FILE_SHA)
        return try {
            val bytes = fs.readFile(paths.config)
            // cp -p takes its stat after sha256sum read the file, so the atime it keeps
            // is the one after a read
            Current(bytes, fs.stat(paths.config) ?: st, sha256(bytes))
        } catch (_: IOException) {
            Current(null, null, "")
        }
    }

    // backup_current: cp -p, chmod 600, then keep the newest KEEP_BACKUPS.
    private fun backup(
        bytes: ByteArray,
        st: FileStat,
    ): String {
        val name = BackupPolicy.nextName(clock) { fs.stat(paths.backup(it)) != null }
        val path = paths.backup(name)
        try {
            fs.create(path, FILE_MODE).use { f ->
                f.write(bytes)
                ignore { f.chown(st.uid, st.gid) }
                ignore { f.chmod(FILE_MODE) }
                ignore { f.setTimes(st.accessNanos, st.modifyNanos) }
                f.sync()
            }
        } catch (_: IOException) {
            ignore { fs.remove(path) }
            fail("backup failed")
        }
        prune()
        ignore { fs.syncDir(paths.backupDir) }
        return path
    }

    private fun prune() {
        val names = fs.list(paths.backupDir) ?: return
        val entries =
            names.filter(BackupPolicy::isBackupName).mapNotNull { name ->
                fs.stat(paths.backup(name))?.takeUnless { it.isDirectory }?.let {
                    BackupPolicy.Entry(name, it.modifyNanos)
                }
            }
        for (old in BackupPolicy.toPrune(entries)) ignore { fs.remove(paths.backup(old.name)) }
    }

    // install_file: temp file, chown 0:0, chmod <kept mode>, chcon <label>, sync, mv -f, sync.
    private fun install(
        bytes: ByteArray,
        mode: Int,
    ) {
        val label = (ignoring { fs.label(paths.config) })?.takeUnless { it.isEmpty() || it == "?" } ?: DEFAULT_LABEL
        val tmp = paths.temp
        try {
            fs.create(tmp, FILE_MODE).use { f ->
                f.write(bytes)
                ignore { f.chown(ROOT, ROOT) }
                ignore { f.chmod(mode) }
                ignore { f.setLabel(label) }
                f.sync()
            }
        } catch (_: IOException) {
            ignore { fs.remove(tmp) }
            fail("cannot write $tmp")
        }
        try {
            fs.rename(tmp, paths.config)
        } catch (_: IOException) {
            ignore { fs.remove(tmp) }
            fail("rename failed")
        }
        ignore { fs.syncDir(paths.ruleDir) }
    }

    private fun fail(message: String): Nothing = throw WriteFailure(message)

    private class WriteFailure(
        message: String,
    ) : Exception(message)

    public companion object {
        /** The SHA a caller passes when it read no file. */
        public const val NO_FILE_SHA: String = "none"

        /** The label a new rule file gets when the old one had none. */
        public const val DEFAULT_LABEL: String = "u:object_r:adb_data_file:s0"

        private const val USAGE = "usage: commit <expected_sha> <byte_count> < file"
        private const val DIR_MODE = 0b111_000_000 // 0700
        private const val FILE_MODE = 0b110_000_000 // 0600
        private const val ROOT = 0
        private const val SPECIAL_BITS = 0b111_000_000_000 // 07000
        private const val OWNER_BITS = 0b111_000_000 // 0700
        private const val INITIAL_LINES = 4

        /**
         * `install_file`'s `stat -c %a`: the rule file keeps its permission bits (Storage
         * Isolation creates it 666). 600 when there is no file, and wherever `sirm.sh` falls
         * back to 600 because `%a` is not three digits: a setuid, setgid or sticky bit (four
         * digits), or no owner bits (`%a` drops the leading zero).
         */
        public fun keptMode(stat: FileStat?): Int =
            stat?.mode?.takeIf { it and SPECIAL_BITS == 0 && it and OWNER_BITS != 0 } ?: FILE_MODE

        /** Lowercase hex sha256, as `sha256sum` prints it. */
        public fun sha256(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val hex = CharArray(digest.size * 2)
            digest.forEachIndexed { i, b ->
                val v = b.toInt() and BYTE
                hex[i * 2] = HEX[v ushr NIBBLE]
                hex[i * 2 + 1] = HEX[v and LOW]
            }
            return String(hex)
        }

        private const val HEX = "0123456789abcdef"
        private const val BYTE = 0xff
        private const val LOW = 0x0f
        private const val NIBBLE = 4

        private inline fun ignore(block: () -> Unit) {
            try {
                block()
            } catch (_: IOException) {
                // sirm.sh ignores this step's failure too
            }
        }

        private inline fun <T> ignoring(block: () -> T): T? =
            try {
                block()
            } catch (_: IOException) {
                null
            }
    }
}
