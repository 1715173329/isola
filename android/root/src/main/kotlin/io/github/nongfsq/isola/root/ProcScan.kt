package io.github.nongfsq.isola.root

import java.io.File
import java.io.IOException

/**
 * `pidof` without a process: scans `/proc/<pid>/cmdline` for programs whose `argv[0]`, or its
 * last path part, is one of the names (as toybox `pidof` matches them).
 */
internal object ProcScan {
    /** The lowest pid for each name that is running; names that aren't are left out. */
    fun pids(
        names: Set<String>,
        proc: File = File("/proc"),
    ): Map<String, Int> {
        val found = mutableMapOf<String, Int>()
        val pids =
            proc
                .list()
                .orEmpty()
                .mapNotNull { it.toIntOrNull() }
                .sorted()
        for (pid in pids) {
            if (found.size == names.size) break
            val name = argv0(File(proc, "$pid/cmdline"))?.let { argv0 -> match(argv0, names) }
            if (name != null) found.putIfAbsent(name, pid)
        }
        return found
    }

    private fun match(
        argv0: String,
        names: Set<String>,
    ): String? = names.firstOrNull { it == argv0 || it == argv0.substringAfterLast('/') }

    private fun argv0(cmdline: File): String? =
        try {
            val bytes = cmdline.readBytes()
            val end = bytes.indexOf(0).takeIf { it >= 0 } ?: bytes.size
            String(bytes, 0, end, Charsets.UTF_8).takeIf { it.isNotEmpty() }
        } catch (_: IOException) {
            // The process ended while we looked.
            null
        }
}
