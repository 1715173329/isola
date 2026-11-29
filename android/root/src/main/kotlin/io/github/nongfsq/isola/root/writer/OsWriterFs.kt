package io.github.nongfsq.isola.root.writer

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import android.system.StructTimespec
import io.github.nongfsq.isola.core.writer.FileStat
import io.github.nongfsq.isola.core.writer.WriterFile
import io.github.nongfsq.isola.core.writer.WriterFs
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.attribute.BasicFileAttributeView
import java.nio.file.attribute.FileTime
import java.util.concurrent.TimeUnit

/**
 * [WriterFs] over `android.system.Os`, for the Kotlin writer in the root process
 * (ADR-0002 Amendment 1). Every [ErrnoException] becomes an [IOException].
 *
 * `Os` has no `fsetxattr` or `futimens`, so the label and the times are set by path
 * while the file is open.
 */
internal class OsWriterFs : WriterFs {
    override fun stat(path: String): FileStat? =
        try {
            Os.stat(path).toFileStat()
        } catch (e: ErrnoException) {
            if (e.errno == OsConstants.ENOENT || e.errno == OsConstants.ENOTDIR) null else throw e.io(path)
        }

    override fun readFile(path: String): ByteArray =
        try {
            File(path).readBytes()
        } catch (e: IOException) {
            throw IOException("read $path: ${e.message}", e)
        }

    override fun mkdir(
        path: String,
        mode: Int,
    ): Unit = errno(path) { Os.mkdir(path, mode) }

    override fun chmod(
        path: String,
        mode: Int,
    ): Unit = errno(path) { Os.chmod(path, mode) }

    override fun list(dir: String): List<String>? = File(dir).list()?.toList()

    override fun label(path: String): String =
        errno(path) {
            val raw = Os.getxattr(path, SELINUX_XATTR)
            val end = raw.indexOf(0).let { if (it < 0) raw.size else it }
            String(raw, 0, end, Charsets.US_ASCII)
        }

    override fun create(
        path: String,
        mode: Int,
    ): WriterFile {
        val flags = OsConstants.O_WRONLY or OsConstants.O_CREAT or OsConstants.O_TRUNC or OsConstants.O_CLOEXEC
        return OsFile(path, errno(path) { Os.open(path, flags, mode) })
    }

    override fun rename(
        from: String,
        to: String,
    ): Unit = errno(from) { Os.rename(from, to) }

    override fun syncDir(dir: String) {
        val fd =
            errno(dir) { Os.open(dir, OsConstants.O_RDONLY or OsConstants.O_CLOEXEC, 0) }
        try {
            errno(dir) { Os.fsync(fd) }
        } finally {
            closeQuietly(fd)
        }
    }

    override fun remove(path: String): Unit = errno(path) { Os.remove(path) }

    private class OsFile(
        private val path: String,
        private val fd: FileDescriptor,
    ) : WriterFile {
        override fun write(bytes: ByteArray) {
            var off = 0
            while (off < bytes.size) {
                val n = errno(path) { Os.write(fd, bytes, off, bytes.size - off) }
                if (n <= 0) throw IOException("write $path: wrote $n bytes")
                off += n
            }
        }

        override fun chown(
            uid: Int,
            gid: Int,
        ): Unit = errno(path) { Os.fchown(fd, uid, gid) }

        override fun chmod(mode: Int): Unit = errno(path) { Os.fchmod(fd, mode) }

        // Os has no fsetxattr: by path, while the file is open. chcon writes the label
        // with its trailing NUL, as libselinux's setfilecon does.
        override fun setLabel(label: String): Unit =
            errno(path) { Os.setxattr(path, SELINUX_XATTR, (label + "\u0000").toByteArray(Charsets.US_ASCII), 0) }

        // Os has no futimens: java.nio, which keeps nanoseconds where libcore does.
        override fun setTimes(
            accessNanos: Long,
            modifyNanos: Long,
        ) {
            val view = Files.getFileAttributeView(Paths.get(path), BasicFileAttributeView::class.java)
            view.setTimes(
                FileTime.from(modifyNanos, TimeUnit.NANOSECONDS),
                FileTime.from(accessNanos, TimeUnit.NANOSECONDS),
                null,
            )
        }

        override fun sync(): Unit = errno(path) { Os.fsync(fd) }

        override fun close(): Unit = errno(path) { Os.close(fd) }
    }

    private companion object {
        const val SELINUX_XATTR = "security.selinux"
        const val NANOS = 1_000_000_000L

        fun StructStat.toFileStat(): FileStat =
            FileStat(
                isRegularFile = OsConstants.S_ISREG(st_mode),
                isDirectory = OsConstants.S_ISDIR(st_mode),
                uid = st_uid,
                gid = st_gid,
                mode = st_mode and PERMISSION_BITS,
                accessNanos = st_atim.nanos(),
                modifyNanos = st_mtim.nanos(),
            )

        const val PERMISSION_BITS = 0xfff // 07777

        fun StructTimespec.nanos(): Long = tv_sec * NANOS + tv_nsec

        fun ErrnoException.io(path: String): IOException = IOException("$path: ${message ?: "errno $errno"}", this)

        inline fun <T> errno(
            path: String,
            block: () -> T,
        ): T =
            try {
                block()
            } catch (e: ErrnoException) {
                throw e.io(path)
            }

        fun closeQuietly(fd: FileDescriptor) {
            try {
                Os.close(fd)
            } catch (_: ErrnoException) {
                // the directory was only opened for fsync
            }
        }
    }
}
