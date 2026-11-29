package io.github.nongfsq.isola.root

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

/**
 * `sirm.sh dirs <rel> [1|2]` by java.io in the root process (ADR-0001 `listDirs`, sirm-contract
 * §5): the folders under [base]`/<rel>`, down to the given depth, hidden ones (any segment
 * starting with `.`) skipped, each with whether it has a subfolder that isn't hidden.
 *
 * Paths are relative to `<rel>` and sorted by their UTF-8 bytes, as `sort` sorts the script's
 * records. Like `find`, it doesn't follow symbolic links below `<rel>`. One hardening beyond
 * the script: a `<rel>` that resolves outside [base] through a link is reported missing.
 */
internal class DirLister(
    private val base: File,
) {
    fun list(
        rel: String,
        depth: Int,
    ): DirsResult {
        val started = System.nanoTime()
        val result =
            when {
                depth !in 1..MAX_DEPTH -> refused("invalid depth")
                !validRel(rel) -> refused("invalid path")
                else -> walk(rel, depth)
            }
        result.micros = (System.nanoTime() - started) / NANOS_PER_MICRO
        return result
    }

    private fun walk(
        rel: String,
        depth: Int,
    ): DirsResult {
        val dir = if (rel.isEmpty()) base else File(base, rel)
        if (!dir.isDirectory || !inside(dir)) return status(DirsResult.MISSING)
        val found = ArrayList<Pair<String, Boolean>>()
        collect(dir.toPath(), "", depth, found)
        found.sortWith { a, b -> compareBytes(a.first, b.first) }
        return status(DirsResult.OK).apply {
            paths = Array(found.size) { found[it].first }
            children = BooleanArray(found.size) { found[it].second }
        }
    }

    private fun collect(
        dir: Path,
        prefix: String,
        levels: Int,
        out: MutableList<Pair<String, Boolean>>,
    ) {
        for (child in subdirs(dir)) {
            val name = child.fileName.toString()
            val path = if (prefix.isEmpty()) name else "$prefix/$name"
            out += path to subdirs(child).isNotEmpty()
            if (levels > 1) collect(child, path, levels - 1, out)
        }
    }

    /** Folders directly inside [dir] that aren't hidden and aren't links. Unreadable means none. */
    private fun subdirs(dir: Path): List<Path> =
        try {
            Files.newDirectoryStream(dir).use { stream ->
                stream.filter { p ->
                    !p.fileName.toString().startsWith(".") && Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)
                }
            }
        } catch (_: IOException) {
            emptyList()
        } catch (_: SecurityException) {
            emptyList()
        }

    private fun inside(dir: File): Boolean =
        try {
            val root = base.canonicalPath
            val path = dir.canonicalPath
            path == root || path.startsWith("$root/")
        } catch (_: IOException) {
            false
        }

    private fun status(code: Int): DirsResult =
        DirsResult().apply {
            status = code
            paths = emptyArray()
            children = BooleanArray(0)
        }

    private fun refused(reason: String): DirsResult = status(DirsResult.REFUSED).apply { this.reason = reason }

    internal companion object {
        const val MAX_DEPTH = 2
        private const val NANOS_PER_MICRO = 1_000L

        /** The script's checks: no leading `/`, and no empty, `.` or `..` segment (so no trailing `/`). */
        fun validRel(rel: String): Boolean =
            rel.isEmpty() || (!rel.startsWith("/") && rel.split('/').none { it.isEmpty() || it == "." || it == ".." })

        /** `sort`'s byte order on the records `<path>\t…`, where the tab sorts before any name byte. */
        fun compareBytes(
            a: String,
            b: String,
        ): Int {
            val x = (a + "\t").toByteArray(Charsets.UTF_8)
            val y = (b + "\t").toByteArray(Charsets.UTF_8)
            for (i in 0 until minOf(x.size, y.size)) {
                val d = (x[i].toInt() and BYTE) - (y[i].toInt() and BYTE)
                if (d != 0) return d
            }
            return x.size - y.size
        }

        private const val BYTE = 0xFF
    }
}
