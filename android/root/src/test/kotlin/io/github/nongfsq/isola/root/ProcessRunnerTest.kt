package io.github.nongfsq.isola.root

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The root side's process runner, on the host's /bin/sh (no device, no root). */
class ProcessRunnerTest {
    @Test
    fun `stdin reaches the program byte for byte, and stdout comes back the same`() {
        val bytes = Random(7).nextBytes(300_000) // larger than any pipe buffer, with every byte value
        val r = ProcessRunner.run(listOf("/bin/sh", "-c", "cat"), bytes, timeoutMillis = 10_000)
        assertEquals(0, r.exit)
        assertContentEquals(bytes, r.stdout)
    }

    @Test
    fun `a program that writes a lot before reading stdin does not deadlock`() {
        val script = "head -c 400000 /dev/zero; cat >/dev/null; echo done >&2"
        val r = ProcessRunner.run(listOf("/bin/sh", "-c", script), ByteArray(400_000), timeoutMillis = 10_000)
        assertEquals(0, r.exit)
        assertEquals(400_000, r.stdout.size)
        assertEquals("done\n", r.stderr.toString(Charsets.UTF_8))
    }

    @Test
    fun `exit codes and stderr are kept`() {
        val r =
            ProcessRunner.run(
                listOf("/bin/sh", "-c", "echo out; echo err >&2; exit 3"),
                null,
                timeoutMillis = 10_000,
            )
        assertEquals(3, r.exit)
        assertEquals("out\n", r.stdout.toString(Charsets.UTF_8))
        assertEquals("err\n", r.stderr.toString(Charsets.UTF_8))
        assertTrue(r.micros > 0)
    }

    @Test
    fun `a program that can't start, or runs past its timeout, gets a shell-style exit code`() {
        val missing = ProcessRunner.run(listOf("/nonexistent/isolad", "status"), null, timeoutMillis = 1_000)
        assertEquals(ProcessRunner.EXIT_NOT_STARTED, missing.exit)
        val slow = ProcessRunner.run(listOf("/bin/sh", "-c", "sleep 30"), null, timeoutMillis = 300)
        assertEquals(ProcessRunner.EXIT_TIMED_OUT, slow.exit)
    }
}
