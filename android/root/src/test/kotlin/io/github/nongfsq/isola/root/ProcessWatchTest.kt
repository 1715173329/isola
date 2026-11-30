package io.github.nongfsq.isola.root

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** [ProcessWatch] against a fake `/proc` and a fake clock. */
class ProcessWatchTest {
    private val proc: File = Files.createTempDirectory("isola-proc-test").toFile()
    private var now = 0L
    private val watch = ProcessWatch(SERVER, proc, intervalNanos = INTERVAL, clock = { now })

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

    @AfterTest
    fun cleanUp() {
        proc.deleteRecursively()
    }

    @Test
    fun `a program that isn't running is scanned for at most once per interval`() {
        start(1, "/system/bin/init")
        assertEquals(0, watch.pid())
        start(812)
        now = INTERVAL - 1
        assertEquals(0, watch.pid(), "no scan inside the interval")
        now = INTERVAL
        assertEquals(812, watch.pid())
    }

    @Test
    fun `a pid it found is only checked, and a scan follows at once when that process ends`() {
        start(812)
        assertEquals(812, watch.pid())
        start(700)
        assertEquals(812, watch.pid(), "a found pid is checked, not scanned for again")
        stop(812)
        assertEquals(700, watch.pid(), "the interval does not hold back the scan after it ended")
        stop(700)
        start(700, "something_else")
        assertEquals(0, watch.pid(), "a pid reused by another program is not the server")
    }

    private companion object {
        const val SERVER = "storage_isolation"
        const val INTERVAL = 10_000L
    }
}
