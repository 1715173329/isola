package io.github.nongfsq.isola.root

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** [ProcessWatch] against a fake `/proc`, a fake clock, and background work run by hand. */
class ProcessWatchTest {
    private val proc: File = Files.createTempDirectory("isola-proc-test").toFile()
    private var now = 0L
    private val queued = mutableListOf<Runnable>()
    private val watch =
        ProcessWatch(SERVER, proc, intervalNanos = INTERVAL, clock = { now }, background = { queued += it })

    private fun start(
        pid: Int,
        argv0: String = SERVER,
    ) {
        File(proc, "$pid").mkdirs()
        File(proc, "$pid/cmdline").writeBytes("$argv0\u0000".toByteArray())
    }

    private fun stop(pid: Int) {
        File(proc, "$pid").deleteRecursively()
    }

    private fun runQueued() {
        val tasks = queued.toList()
        queued.clear()
        tasks.forEach(Runnable::run)
    }

    @AfterTest
    fun cleanUp() {
        proc.deleteRecursively()
    }

    @Test
    fun `only the first read scans in line`() {
        start(812)
        assertEquals(812, watch.pid())
        assertEquals(0, queued.size)
    }

    @Test
    fun `a program that isn't running is scanned for in the background, at most once per interval`() {
        start(1, "/system/bin/init")
        assertEquals(0, watch.pid())
        start(812)
        now = INTERVAL - 1
        assertEquals(0, watch.pid(), "no scan inside the interval")
        assertEquals(0, queued.size)
        now = INTERVAL
        assertEquals(0, watch.pid(), "the read gets the cached value")
        assertEquals(0, watch.pid())
        assertEquals(1, queued.size, "one scan at a time")
        runQueued()
        assertEquals(812, watch.pid())
    }

    @Test
    fun `a pid it found is only checked, and a scan starts at once when that process ends`() {
        start(812)
        assertEquals(812, watch.pid())
        start(700)
        assertEquals(812, watch.pid(), "a found pid is checked, not scanned for again")
        assertEquals(0, queued.size)
        stop(812)
        assertEquals(0, watch.pid(), "an ended server reads as not running")
        runQueued()
        assertEquals(700, watch.pid(), "the interval does not hold back that scan")
        stop(700)
        start(700, "something_else")
        assertEquals(0, watch.pid(), "a pid reused by another program is not the server")
    }

    private companion object {
        const val SERVER = "storage_isolation"
        const val INTERVAL = 10_000L
    }
}
