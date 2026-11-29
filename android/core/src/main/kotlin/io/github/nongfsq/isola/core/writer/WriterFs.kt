package io.github.nongfsq.isola.core.writer

import java.io.Closeable
import java.io.IOException

/**
 * The file-system calls the Kotlin writer makes, so its logic runs on the JVM in tests.
 *
 * On a device, `:root` implements it over `android.system.Os` in the root process. Every
 * call that fails throws [IOException]; the writer decides which failures matter, as
 * `sirm.sh` does (a failed `chown`, `chmod` or `chcon` is ignored there too).
 */
public interface WriterFs {
    /** `stat(2)`, following symlinks, or null when nothing is there. */
    public fun stat(path: String): FileStat?

    /** The whole file. */
    public fun readFile(path: String): ByteArray

    /** `mkdir(2)` with [mode]. Throws when it fails, also when [path] exists. */
    public fun mkdir(
        path: String,
        mode: Int,
    )

    /** `chmod(2)`. */
    public fun chmod(
        path: String,
        mode: Int,
    )

    /** The names in [dir], without `.` and `..`, in no set order; null when it can't be listed. */
    public fun list(dir: String): List<String>?

    /** The `security.selinux` label without its trailing NUL, or null when there is none. */
    public fun label(path: String): String?

    /** Opens [path] for writing: created with [mode] when missing, truncated when present. */
    public fun create(
        path: String,
        mode: Int,
    ): WriterFile

    /** `rename(2)`: replaces [to] in one step. */
    public fun rename(
        from: String,
        to: String,
    )

    /** `fsync(2)` on the directory [dir], so the names in it reach the disk. */
    public fun syncDir(dir: String)

    /** `unlink(2)` or `rmdir(2)`. */
    public fun remove(path: String)
}

/** A file open for writing. Calls act on the open file, by descriptor where `Os` allows it. */
public interface WriterFile : Closeable {
    /** Writes all of [bytes]. */
    public fun write(bytes: ByteArray)

    /** `fchown(2)`. */
    public fun chown(
        uid: Int,
        gid: Int,
    )

    /** `fchmod(2)`. */
    public fun chmod(mode: Int)

    /** Sets the `security.selinux` label, as `chcon` does. */
    public fun setLabel(label: String)

    /** Sets the access and modification times, in nanoseconds since the epoch. */
    public fun setTimes(
        accessNanos: Long,
        modifyNanos: Long,
    )

    /** `fsync(2)`: the data and the inode reach the disk. */
    public fun sync()
}

/** What the writer needs from `stat(2)`. Times are nanoseconds since the epoch. */
public data class FileStat(
    val isRegularFile: Boolean,
    val isDirectory: Boolean,
    val uid: Int,
    val gid: Int,
    val mode: Int,
    val accessNanos: Long,
    val modifyNanos: Long,
)
