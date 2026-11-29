package io.github.nongfsq.isola.root

import io.github.nongfsq.isola.core.diag.EngineHealth
import io.github.nongfsq.isola.core.sirm.CommitOutcome
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The version 2 calls against a temp directory laid out like the device: backups and restore
 * (through the writer, with sirm's path checks), mounts from `/proc` and from isolad, legacy,
 * and the diagnostics report. Fictional packages only.
 */
class ServerOpsTest {
    private val dir: File = Files.createTempDirectory("isola-server-test").toFile()
    private val engineDir = File(dir, "isola_engine")
    private val proc = File(dir, "proc").apply { mkdirs() }
    private val siDir = File(dir, "storage-isolation").apply { mkdirs() }
    private val rules = File(siDir, "configuration.json")
    private val dataDir = File(dir, "rule_manager")
    private val backups = File(dataDir, "backups").apply { mkdirs() }
    private val zygisk = File(dir, "zygisk")
    private val paths = RootPaths(rules, engineDir, siDir, proc, dataDir, zygisk)

    /** Answers `status` and `loaded` with fixed keys. */
    private val script =
        File(dir, "sirm.sh").apply {
            writeText(
                "case \"${'$'}1\" in\n" +
                    "  status) echo SERVER_PID=812; echo ZYGISK_MODULE=1 ;;\n" +
                    "  loaded) echo CONFIG_LOADED=unknown; echo LOADED_SOURCE=none ;;\n" +
                    "esac\n",
            )
        }

    /** A writer that records what it was asked to write. */
    private class RecordingWriter : RuleWriter {
        val calls = mutableListOf<Pair<String, ByteArray>>()

        override fun commit(
            expectedSha: String,
            bytes: ByteArray,
        ): CommitOutcome {
            calls += expectedSha to bytes
            return CommitOutcome.Saved("f".repeat(64), "/b/configuration-new.json")
        }
    }

    private val writer = RecordingWriter()
    private val logcatCalls = mutableListOf<List<String>>()
    private var logcatText = ""

    private fun server(): ServerOps {
        val ops = RootOps({ script.path }, paths, null, writer, sh = "/bin/sh")
        return ServerOps(
            ops,
            { script.path },
            paths,
            sh = "/bin/sh",
            logcat = { args ->
                logcatCalls += args
                ExecResult().apply {
                    exit = 0
                    stdout = logcatText.toByteArray()
                    stderr = ByteArray(0)
                }
            },
            meta = { FileMeta(0, 0, "600".toInt(8), "u:object_r:adb_data_file:s0") },
        )
    }

    private fun installIsolad(script: String) {
        File(engineDir, "bin").mkdirs()
        File(engineDir, "bin/isolad").apply {
            writeText("#!/bin/sh\n$script\n")
            setExecutable(true)
        }
    }

    private fun backup(
        name: String,
        text: String,
        mtime: Long,
    ): File = File(backups, name).apply { writeText(text) }.also { it.setLastModified(mtime) }

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    @Test
    fun `backups lists sirm's names only, newest first, with their bytes`() {
        backup("configuration-20261129-100000.json", "{\"a\":1}", 1_000_000)
        backup("configuration-20261129-120000.json", "{\"b\":2}", 3_000_000)
        backup("configuration-20261129-110000-1.json", "{\"c\":3}", 2_000_000)
        backup("notes.txt", "x", 4_000_000)
        val blob = server().backups()
        assertEquals(3, blob.total)
        assertEquals(
            listOf(
                "configuration-20261129-120000.json",
                "configuration-20261129-110000-1.json",
                "configuration-20261129-100000.json",
            ),
            blob.entries.map { File(it.path).name },
        )
        assertContentEquals("{\"b\":2}".toByteArray(), blob.entries[0].bytes)
        assertEquals(3_000L, blob.entries[0].mtime)
        assertNull(blob.error)
        val list = blob.toList()
        assertEquals(3, list.entries.size)
    }

    @Test
    fun `restore writes the backup's bytes through the writer with the caller's sha`() {
        rules.writeText("{\"now\":1}")
        val b = backup("configuration-20261129-100000.json", "{\"packages\":[],\"mount_dirs_templates\":[]}", 1_000)
        val sha = "a".repeat(64)
        val r = server().restore(b.path, sha)
        assertEquals(CommitResult.SAVED, r.outcome)
        assertEquals("/b/configuration-new.json", r.backup)
        assertEquals(sha, writer.calls.single().first)
        assertContentEquals(b.readBytes(), writer.calls.single().second)
    }

    @Test
    fun `restore refuses anything that is not a backup, before the writer runs`() {
        val outside = File(dir, "configuration-20261129-100000.json").apply { writeText("{}") }
        val wrongName = File(backups, "evil.json").apply { writeText("{}") }
        val link = File(backups, "configuration-20261129-130000.json")
        Files.createSymbolicLink(link.toPath(), outside.toPath())
        val sha = "a".repeat(64)
        for (path in listOf(
            outside.path,
            wrongName.path,
            link.path,
            "${backups.path}/../configuration-20261129-100000.json",
            "/nope",
        )) {
            val r = server().restore(path, sha)
            assertEquals(CommitResult.FAILED, r.outcome, path)
            assertFalse(r.written)
        }
        assertTrue(writer.calls.isEmpty())
        // A malformed sha is refused by RootOps.commit, as for every write.
        val b = backup("configuration-20261129-100000.json", "{}", 1_000)
        assertEquals(CommitResult.FAILED, server().restore(b.path, "nope").outcome)
        assertTrue(writer.calls.isEmpty())
    }

    @Test
    fun `mounts without the engine reads each process's storage mount from proc, and skips bad names`() {
        File(proc, "300").mkdirs()
        File(proc, "300/cmdline").writeBytes("com.example.reader\u0000".toByteArray())
        File(proc, "300/mountinfo").writeText(
            "1 0 0:1 / / rw - rootfs rootfs rw\n" +
                "7 1 0:9 /0/Android/data/com.example.reader/sdcard /storage/emulated/0 rw - fuse fuse rw\n",
        )
        File(proc, "301").mkdirs()
        File(proc, "301/cmdline").writeBytes("com.example.notes\u0000".toByteArray())
        val out =
            server()
                .mounts(
                    listOf("com.example.reader", "bad;name", "com.example.missing"),
                ).stdout
                .decodeToString()
        assertEquals("SKIP=bad;name\nMOUNT=com.example.reader 300 /0/Android/data/com.example.reader/sdcard\n", out)
    }

    @Test
    fun `mounts on the engine keeps isolad's primary records with a pid`() {
        val reply =
            "isolad api=1 version=0.2.0\n" +
                "mount pkg=com.example.reader pid=300 primary=1 " +
                "root=/0/Android/data/com.example.reader/sdcard state=isolated\n" +
                "mount pkg=com.example.reader pid=300 primary=0 root=/media/0 state=lower\n" +
                "mount pkg=com.example.notes pid=- primary=0 root=- state=not-running\n" +
                "end\n"
        val replyFile = File(dir, "mounts.out").apply { writeText(reply) }
        installIsolad(
            "case \"${'$'}1\" in\n" +
                "  status) printf 'isolad api=1 version=0.2.0\\nengine state=running pid=4242 " +
                "pending=-\\nend\\n' ;;\n" +
                "  mounts) cat '${replyFile.path}' ;;\n" +
                "esac",
        )
        val out = server().mounts(listOf("com.example.reader", "com.example.notes")).stdout.decodeToString()
        assertEquals("MOUNT=com.example.reader 300 /0/Android/data/com.example.reader/sdcard isolated\n", out)
    }

    @Test
    fun `legacy is status then loaded in one reply`() {
        val r = server().legacy()
        assertEquals(0, r.exit)
        assertEquals(
            "SERVER_PID=812\nZYGISK_MODULE=1\nCONFIG_LOADED=unknown\nLOADED_SOURCE=none\n",
            r.stdout.decodeToString(),
        )
    }

    @Test
    fun `diagnostics on the engine carries status, file facts and the health grep, never the rule content`() {
        rules.writeText("{\"packages\":[{\"package_name\":\"com.example.secret\"}],\"mount_dirs_templates\":[]}")
        installIsolad(
            "case \"${'$'}1\" in\n" +
                "  status) printf 'isolad api=1 version=0.2.0\\nengine state=running pid=4242 " +
                "pending=-\\nend\\n' ;;\n" +
                "  version) printf 'isolad api=1 version=0.2.0\\nend\\n' ;;\n" +
                "esac",
        )
        logcatText =
            "W IsolaEngine: pid=9 uid=10224: companion timed out after 5000 ms, starting unisolated\nI " +
            "IsolaEngine: fine\n"
        val text = server().diagnostics()
        assertTrue(text.startsWith("Backend: Isola Engine (running)"), text)
        assertTrue("mode 600 · label u:object_r:adb_data_file:s0" in text, text)
        assertTrue(
            "  W IsolaEngine: pid=9 uid=10224: companion timed out after 5000 ms, starting unisolated" in text,
            text,
        )
        assertFalse("fine" in text, text)
        assertFalse("com.example.secret" in text, text)
        assertEquals(listOf("-d", "-s", EngineHealth.TAG), logcatCalls.single())
    }

    @Test
    fun `diagnostics on Storage Isolation carries the server, the Zygisk module and its errors`() {
        File(proc, "812").mkdirs()
        File(proc, "812/cmdline").writeBytes("storage_isolation\u0000".toByteArray())
        File(siDir, ".server_version").writeText("355")
        zygisk.mkdirs()
        File(zygisk, "module.prop").writeText("id=zygisk-storage-isolation\nversion=v1.4\n")
        logcatText = "E/StorageRedirect(  812): failed to bind\nI/StorageRedirect(  812): ok\n"
        val text = server().diagnostics()
        assertTrue(text.startsWith("Backend: Storage Isolation (running)"), text)
        assertTrue("Server: v355 · PID 812 · daemon not running" in text, text)
        assertTrue("Zygisk module: v1.4" in text, text)
        assertTrue("Rule file: missing" in text, text)
        assertTrue("  E/StorageRedirect(  812): failed to bind" in text, text)
        assertEquals(listOf("-d", "-v", "brief", "StorageRedirect:V", "*:S"), logcatCalls.single())
    }
}
