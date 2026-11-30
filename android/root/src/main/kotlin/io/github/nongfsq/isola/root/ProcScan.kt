package io.github.nongfsq.isola.root

import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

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
            val name = nameOf(pid, names, proc)
            if (name != null) found.putIfAbsent(name, pid)
        }
        return found
    }

    /** Which of the names [pid] runs, or null when it runs none of them or has ended. */
    fun nameOf(
        pid: Int,
        names: Set<String>,
        proc: File = File("/proc"),
    ): String? = argv0(File(proc, "$pid/cmdline"))?.let { argv0 -> match(argv0, names) }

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

/**
 * One program's pid, for a read that runs often (Pixel 7, 2026-11-30: a full [ProcScan] on
 * every `readState` took it from 2.25 ms to 37.9 ms when the program never runs, since the
 * scan then reads every `/proc/<pid>/cmdline`).
 *
 * Only the first call scans in line. After that a read costs at most one `cmdline` read:
 * - a pid it found is checked; when that process ended, the read gets 0 and a scan starts in
 *   the [background];
 * - when the program isn't running, a background scan starts at most once per
 *   [intervalNanos], so a program that starts shows up within that time plus one read.
 */
internal class ProcessWatch(
    private val name: String,
    private val proc: File = File("/proc"),
    private val intervalNanos: Long = DEFAULT_INTERVAL_NANOS,
    private val clock: () -> Long = System::nanoTime,
    private val background: (Runnable) -> Unit = { task -> BACKGROUND.execute(task) },
) {
    private val names = setOf(name)
    private var pid = 0
    private var scannedAt: Long? = null
    private var scanning = false

    /** The pid, or 0 when it isn't running. */
    @Synchronized
    fun pid(): Int {
        val last = scannedAt
        when {
            last == null -> {
                store(scan())
            }

            pid > 0 && ProcScan.nameOf(pid, names, proc) == null -> {
                pid = 0
                scanInBackground()
            }

            pid == 0 && clock() - last >= intervalNanos -> {
                scanInBackground()
            }
        }
        return pid
    }

    private fun scan(): Int = ProcScan.pids(names, proc)[name] ?: 0

    private fun store(found: Int) {
        pid = found
        scannedAt = clock()
    }

    private fun scanInBackground() {
        if (scanning) return
        scanning = true
        background {
            val found = scan()
            synchronized(this) {
                store(found)
                scanning = false
            }
        }
    }

    companion object {
        const val DEFAULT_INTERVAL_NANOS: Long = 10_000_000_000L

        /** One daemon thread for every watch in the root process; it idles between scans. */
        private val BACKGROUND by lazy {
            Executors.newSingleThreadExecutor { task -> Thread(task, "isola-proc-watch").apply { isDaemon = true } }
        }
    }
}
