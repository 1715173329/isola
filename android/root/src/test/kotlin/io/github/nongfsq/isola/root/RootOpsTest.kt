package io.github.nongfsq.isola.root

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The root service's calls with a stand-in script on the host's /bin/sh: what reaches
 * `sirm.sh`, what is refused before anything runs, and the direct read of the rule file.
 */
class RootOpsTest {
    private val dir: File = Files.createTempDirectory("isola-root-test").toFile()
    private val log = File(dir, "calls.log")
    private val received = File(dir, "stdin.bin")

    /** Records its arguments and its stdin, then answers like `commit` does. */
    private val script =
        File(dir, "sirm.sh").apply {
            writeText(
                """
                echo "${'$'}*" >> "${log.path}"
                cat > "${received.path}"
                echo "NEW_SHA=feed"
                echo "OK=1"
                """.trimIndent(),
            )
        }

    private val rules = File(dir, "configuration.json")

    private fun impl(scriptPath: () -> String = { script.path }) =
        RootOps(scriptPath, rulesFile = rules, isolad = File(dir, "isolad").path, sh = "/bin/sh")

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `commit runs sirm commit with the sha and byte count, and streams the bytes on stdin`() {
        val bytes = "{\"packages\":[],\"mount_dirs_templates\":[]}\n".toByteArray()
        val sha = "a".repeat(64)
        val r = impl().commit(sha, bytes)
        assertEquals(0, r.exit)
        assertEquals("NEW_SHA=feed\nOK=1\n", r.stdout.toString(Charsets.UTF_8))
        assertEquals("commit $sha ${bytes.size}\n", log.readText())
        assertContentEquals(bytes, received.readBytes())
        assertEquals(0, impl().commit("none", bytes).exit)
    }

    @Test
    fun `a malformed sha is refused and nothing runs`() {
        for (bad in listOf("", "ABC", "a".repeat(63), "a".repeat(64) + " ; reboot", "../x")) {
            val r = impl().commit(bad, ByteArray(1))
            assertEquals(2, r.exit, bad)
            assertTrue(r.stdout.toString(Charsets.UTF_8).startsWith("ERROR="), bad)
        }
        assertFalse(log.exists())
    }

    @Test
    fun `backend and reload call status and restart`() {
        impl().backend()
        impl().reload(4)
        impl().reload(-1)
        assertEquals("status\nrestart 4\nrestart 0\n", log.readText())
    }

    @Test
    fun `only read-only engine commands run`() {
        File(dir, "isolad").apply {
            writeText("#!/bin/sh\necho \"isolad api=1 version=test\"\necho \"${'$'}1\" >> \"${log.path}\"\necho end\n")
            setExecutable(true)
        }
        assertEquals(0, impl().engine("status").exit)
        assertEquals(0, impl().engine("rules").exit)
        for (bad in listOf("reload", "daemon", "status; id", "")) assertEquals(2, impl().engine(bad).exit, bad)
        assertEquals("status\nrules\n", log.readText())
    }

    @Test
    fun `a script that can't be installed is an error reply, not a crash`() {
        val r = impl { throw IOException("read-only file system") }.backend()
        assertEquals(ProcessRunner.EXIT_NOT_STARTED, r.exit)
        assertTrue(r.stdout.toString(Charsets.UTF_8).startsWith("ERROR=bundled sirm.sh unavailable"))
    }

    @Test
    fun `readRules returns the bytes and their sha256, or none for no file`() {
        val missing = impl().readRules()
        assertFalse(missing.exists)
        assertEquals("none", missing.sha256)
        val bytes = "{\"packages\":[]}\n".toByteArray()
        rules.writeBytes(bytes)
        val read = impl().readRules()
        assertTrue(read.exists)
        assertContentEquals(bytes, read.bytes)
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals(sha, read.sha256)
    }
}
