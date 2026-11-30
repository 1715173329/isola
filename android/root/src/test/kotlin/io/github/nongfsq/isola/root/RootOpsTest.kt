package io.github.nongfsq.isola.root

import io.github.nongfsq.isola.core.sirm.CommitOutcome
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The root service's calls against a temp directory laid out like the device: stand-in
 * `sirm.sh` and `isolad` scripts on the host's /bin/sh, a fake `/proc`, and a fake socket.
 * What reaches each program, what is refused before anything runs, and what the reads find.
 */
class RootOpsTest {
    private val dir: File = Files.createTempDirectory("isola-root-test").toFile()
    private val log = File(dir, "calls.log")
    private val received = File(dir, "stdin.bin")
    private val engineDir = File(dir, "isola_engine")
    private val proc = File(dir, "proc").apply { mkdirs() }
    private val siDir = File(dir, "storage-isolation").apply { mkdirs() }
    private val rules = File(siDir, "configuration.json")
    private val paths = RootPaths(rules, engineDir, siDir, proc)

    /** Records its arguments and its stdin, then answers like `commit` does. */
    private val script =
        File(dir, "sirm.sh").apply {
            writeText(
                """
                echo "sirm ${'$'}*" >> "${log.path}"
                cat > "${received.path}"
                echo "BACKUP=/b/configuration-1.json"
                echo "NEW_SHA=feed"
                echo "OK=1"
                """.trimIndent(),
            )
        }

    private val running =
        "isolad api=1 version=0.2.0\nengine state=running reason=- detail=- pid=4242 pending=-\nend\n"

    /** A stand-in isolad: logs `isolad <cmd>`, prints `<cmd>.out` and exits with `<cmd>.rc` (0 by default). */
    private fun installIsolad(vararg replies: Pair<String, Pair<Int, String>>) {
        val bin = File(engineDir, "bin").apply { mkdirs() }
        for ((cmd, reply) in replies) {
            File(engineDir, "$cmd.out").writeText(reply.second)
            File(engineDir, "$cmd.rc").writeText(reply.first.toString())
        }
        File(bin, "isolad").apply {
            writeText(
                """
                #!/bin/sh
                echo "isolad ${'$'}1" >> "${log.path}"
                d="${engineDir.path}"
                [ -f "${'$'}d/${'$'}1.out" ] && cat "${'$'}d/${'$'}1.out"
                exit ${'$'}(cat "${'$'}d/${'$'}1.rc" 2>/dev/null || echo 0)
                """.trimIndent(),
            )
            setExecutable(true)
        }
    }

    private fun fakeProcess(
        pid: Int,
        argv0: String,
    ) {
        File(proc, "$pid").mkdirs()
        File(proc, "$pid/cmdline").writeBytes("$argv0\u0000--flag\u0000".toByteArray())
    }

    private class FakeSocket(
        val reply: (String) -> ByteArray?,
    ) : EngineSocket {
        val asked = mutableListOf<String>()

        override fun request(command: String): ByteArray? = reply(command).also { asked += command }
    }

    private fun ops(
        socket: EngineSocket? = null,
        writer: RuleWriter? = null,
        scriptPath: () -> String = { script.path },
    ) = if (writer != null) {
        RootOps(scriptPath, paths, socket, writer, sh = "/bin/sh")
    } else {
        RootOps(scriptPath, paths, socket, SirmRuleWriter(scriptPath, sh = "/bin/sh"), sh = "/bin/sh")
    }

    private val moduleDir = File(dir, "modules/storage_isolation_rule_manager")

    private fun settings() = SettingsOps({ script.path }, sh = "/bin/sh", moduleDir = moduleDir)

    /** The module's own sirm.sh: logs `module <args>`. */
    private fun installModuleScript() {
        File(moduleDir, "bin").mkdirs()
        File(moduleDir, "bin/sirm.sh").writeText("echo \"module ${'$'}*\" >> \"${log.path}\"\n")
    }

    private fun calls(): String = if (log.exists()) log.readText() else ""

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `the sirm writer runs commit with the sha and byte count, and streams the bytes on stdin`() {
        val bytes = "{\"packages\":[],\"mount_dirs_templates\":[]}\n".toByteArray()
        val sha = "a".repeat(64)
        val r = ops().commit(sha, bytes)
        assertEquals(CommitResult.SAVED, r.outcome)
        assertEquals("feed", r.newSha)
        assertEquals("/b/configuration-1.json", r.backup)
        assertEquals(CommitOutcome.Saved("feed", "/b/configuration-1.json"), r.toOutcome())
        assertEquals("sirm commit $sha ${bytes.size}\n", calls())
        assertContentEquals(bytes, received.readBytes())
        assertEquals(CommitResult.SAVED, ops().commit("none", bytes).outcome)
    }

    @Test
    fun `the sirm writer reads conflicts and failures`() {
        script.writeText("cat > /dev/null\necho CONFLICT=1\necho 'ERROR=changed on disk'\nexit 1\n")
        assertEquals(CommitOutcome.Conflict, ops().commit("b".repeat(64), ByteArray(3)).toOutcome())
        script.writeText("cat > /dev/null\necho 'ERROR=size mismatch'\nexit 1\n")
        assertEquals(CommitOutcome.Failed("size mismatch", false), ops().commit("none", ByteArray(3)).toOutcome())
        val gone = ops(scriptPath = { throw IOException("read-only file system") }).commit("none", ByteArray(1))
        assertEquals(
            CommitOutcome.Failed("bundled sirm.sh unavailable: read-only file system", false),
            gone.toOutcome(),
        )
    }

    @Test
    fun `a malformed sha is refused and the writer is never called`() {
        var called = false
        val writer =
            object : RuleWriter {
                override fun commit(
                    expectedSha: String,
                    bytes: ByteArray,
                ): CommitOutcome {
                    called = true
                    return CommitOutcome.Conflict
                }
            }
        for (bad in listOf("", "ABC", "a".repeat(63), "a".repeat(64) + " ; reboot", "../x")) {
            val r = ops(writer = writer).commit(bad, ByteArray(1))
            assertEquals(CommitResult.FAILED, r.outcome, bad)
            assertFalse(r.written, bad)
        }
        assertFalse(called)
        assertEquals(CommitResult.CONFLICT, ops(writer = writer).commit("c".repeat(64), ByteArray(1)).outcome)
    }

    @Test
    fun `reload calls restart`() {
        ops().reload(4)
        ops().reload(-1)
        assertEquals("sirm restart 4\nsirm restart 0\n", calls())
    }

    @Test
    fun `setNotify runs notify on or off`() {
        settings().setNotify(true)
        settings().setNotify(false)
        assertEquals("sirm notify on\nsirm notify off\n", calls())
    }

    @Test
    fun `setNotify runs the module's own script while the module is active`() {
        installModuleScript()
        settings().setNotify(true)
        File(moduleDir, "disable").writeText("")
        settings().setNotify(true)
        File(moduleDir, "disable").delete()
        File(moduleDir, "remove").writeText("")
        settings().setNotify(false)
        settings().forceStop(listOf("com.example.chat"))
        assertEquals(
            "module notify on\nsirm notify on\nsirm notify off\nsirm force-stop com.example.chat\n",
            calls(),
            "a turned-off module, and every other call, use the bundled copy",
        )
    }

    @Test
    fun `forceStop passes only package names to force-stop, once each, and skips the rest`() {
        val out = settings().forceStop(listOf("com.example.chat", "bad name", "com.example.chat", "x;id", "a.b"))
        assertEquals("sirm force-stop com.example.chat a.b\n", calls())
        assertTrue(out.stdout.decodeToString().startsWith("SKIP=bad name\nSKIP=x;id\n"))
    }

    @Test
    fun `forceStop with no package name runs nothing`() {
        val out = settings().forceStop(listOf("", "a b"))
        assertEquals("", calls())
        assertEquals(0, out.exit)
        assertEquals("SKIP=\nSKIP=a b\n", out.stdout.decodeToString())
    }

    @Test
    fun `only read-only engine commands run`() {
        installIsolad("status" to (0 to running), "rules" to (0 to running), "version" to (0 to "isolad api=1\nend\n"))
        assertEquals(0, ops().engine("status").exit)
        assertEquals(0, ops().engine("rules").exit)
        for (bad in listOf("reload", "start", "daemon", "status; id", "")) assertEquals(2, ops().engine(bad).exit, bad)
        assertEquals("isolad status\nisolad rules\n", calls())
    }

    @Test
    fun `status and rules ask the socket first, and fall back to the CLI on anything but a complete reply`() {
        installIsolad("status" to (3 to ""), "version" to (0 to "isolad api=1 version=0.2.0\nend\n"))
        val good = FakeSocket { running.toByteArray() }
        assertEquals(running, ops(good).engine("status").stdout.decodeToString())
        assertEquals(running, ops(good).engine("rules").stdout.decodeToString())
        assertEquals("", calls())
        assertEquals(listOf("status", "rules"), good.asked)
        val errorRecord = FakeSocket { "error code=bad-request message=x\n".toByteArray() }
        val none = FakeSocket { null }
        val cut = FakeSocket { "isolad api=1 version=0.2.0\nengine state=running\n".toByteArray() }
        for (socket in listOf(errorRecord, none, cut)) assertEquals(3, ops(socket).engine("status").exit)
        assertEquals(0, ops(good).engine("version").exit)
        assertEquals("isolad status\nisolad status\nisolad status\nisolad version\n", calls())
    }

    @Test
    fun `readState with no engine finds Storage Isolation by its processes`() {
        val bytes = "{\"packages\":[]}\n".toByteArray()
        rules.writeBytes(bytes)
        fakeProcess(1, "/system/bin/init")
        fakeProcess(812, "storage_isolation")
        fakeProcess(640, "/data/adb/storage-isolation/bin/storage_isolation_daemon")
        fakeProcess(900, "storage_isolation_helper")
        File(siDir, ".server_version").writeText("1.4.2\n")
        val s = ops().readState()
        assertTrue(s.rules.exists)
        assertContentEquals(bytes, s.rules.bytes)
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals(sha, s.rules.sha256)
        assertFalse(s.isoladExecutable)
        assertNull(s.engineStatus)
        assertEquals(812, s.serverPid)
        assertEquals(640, s.daemonPid)
        assertEquals("1.4.2\n", s.serverVersion)
        assertTrue(s.micros >= 0)
        assertEquals("", calls())
    }

    @Test
    fun `readState on a running engine asks status only, and finds Storage Isolation's server next to it`() {
        installIsolad("version" to (0 to "isolad api=1 version=0.2.0\nend\n"))
        fakeProcess(812, "storage_isolation")
        val s = ops(FakeSocket { running.toByteArray() }).readState()
        assertFalse(s.rules.exists)
        assertEquals("none", s.rules.sha256)
        assertTrue(s.isoladExecutable)
        assertEquals(running, s.engineStatus?.stdout?.decodeToString())
        assertNull(s.engineVersion)
        // Both apply rules at app start, so S1 and S7 warn (Pixel 7 sitting, 2026-11-30).
        assertEquals(812, s.serverPid)
        assertEquals(0, s.daemonPid, "the daemon and the version file stay the Storage Isolation path's")
        assertNull(s.serverVersion)
        assertEquals("", calls())
    }

    @Test
    fun `readState on a stopped engine also asks version`() {
        installIsolad("status" to (3 to ""), "version" to (0 to "isolad api=1 version=0.2.0\nend\n"))
        val s = ops(FakeSocket { null }).readState()
        assertEquals(3, s.engineStatus?.exit)
        assertEquals(0, s.engineVersion?.exit)
        assertEquals("isolad status\nisolad version\n", calls())
    }

    @Test
    fun `a turned-off engine stays the backend only while it reports pending`() {
        installIsolad()
        File(engineDir, "disable").writeText("")
        fakeProcess(812, "storage_isolation")
        val pending = running.replace("pending=-", "pending=disable")
        val kept = ops(FakeSocket { pending.toByteArray() }).readState()
        assertTrue(kept.engineDisableFile)
        assertTrue(kept.toRead().backend.engineInstalled, "pending keeps the engine the backend")
        assertNull(kept.serverVersion, "and the Storage Isolation path's reads are skipped")
        val handedOver = ops(FakeSocket { running.toByteArray() }).readState()
        assertFalse(handedOver.toRead().backend.engineInstalled)
        assertEquals(812, handedOver.serverPid)
    }
}
