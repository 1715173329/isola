package io.github.nongfsq.isola.core.writer

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Kotlin writer against an in-memory file system: the same steps, files and reply as
 * `sirm.sh commit` (sirm-contract §4; tests/sirm/write.sh has the shell side). Byte-for-byte
 * equality with `sirm.sh` on a device is the differential test's job (tests/kwriter/).
 */
class KotlinRuleWriterTest {
    private val root = "/t"
    private val paths = RulePaths(root)
    private val clock = Clock.fixed(Instant.parse("2026-11-29T08:09:10Z"), ZoneOffset.UTC)
    private val stamp = "20261129-080910"
    private val label = "u:object_r:fictional_rules_file:s0"
    private val old = rules(enabled = true)
    private val new = rules(enabled = false)
    private val oldTime = 1_600_000_000_123_456_789L

    private fun rules(enabled: Boolean) =
        """{"packages":[{"user_id":0,"package_name":"org.example.notes","enabled":$enabled}],""" +
            """"mount_dirs_templates":[]}"""

    private fun tree(withConfig: Boolean = true): MemoryWriterFs =
        MemoryWriterFs().apply {
            for (d in listOf("/t", "/t/data", "/t/data/adb", paths.ruleDir)) dir(d)
            if (withConfig) file(paths.config, old.toByteArray(), label = label, modifyNanos = oldTime)
        }

    private fun MemoryWriterFs.writer() = KotlinRuleWriter(this, paths, clock)

    private fun sha(s: String) = KotlinRuleWriter.sha256(s.toByteArray())

    private fun MemoryWriterFs.backups() = children(paths.backupDir)

    private fun MemoryWriterFs.assertUntouched() {
        assertContentEquals(old.toByteArray(), nodes.getValue(paths.config).bytes)
        assertEquals(listOf(paths.config), children(paths.ruleDir))
    }

    @Test
    fun `commit backs up, writes a temp file, syncs it and renames it`() {
        val fs = tree()
        val inode = fs.nodes.getValue(paths.config).inode
        val reply = fs.writer().commit(sha(old), new.toByteArray())

        val backup = paths.backup("configuration-$stamp.json")
        assertEquals(listOf("BACKUP=$backup", "NEW_SHA=${sha(new)}", "OK=1"), reply.lines)
        assertEquals(0, reply.exit)
        assertTrue(reply.ok)
        assertEquals("BACKUP=$backup\nNEW_SHA=${sha(new)}\nOK=1\n", reply.stdout)

        val cfg = fs.nodes.getValue(paths.config)
        assertContentEquals(new.toByteArray(), cfg.bytes)
        assertTrue(cfg.inode != inode, "renamed, not written in place")
        assertEquals(Triple(0, 0, 0b110_000_000), Triple(cfg.uid, cfg.gid, cfg.mode))
        assertEquals(label, cfg.label)
        assertEquals(listOf(paths.config), fs.children(paths.ruleDir), "no temp file left")

        val b = fs.nodes.getValue(backup)
        assertContentEquals(old.toByteArray(), b.bytes)
        assertEquals(0b110_000_000, b.mode)
        assertEquals(oldTime, b.modifyNanos, "cp -p keeps the time")
        assertEquals(0b111_000_000, fs.nodes.getValue(paths.dataDir).mode)
        assertEquals(0b111_000_000, fs.nodes.getValue(paths.backupDir).mode)

        val order = fs.log.filter { it.startsWith("fsync") || it.startsWith("rename") || it.startsWith("create") }
        assertEquals(
            listOf(
                "create $backup",
                "fsync $backup",
                "fsync-dir ${paths.backupDir}",
                "create ${paths.temp}",
                "fsync ${paths.temp}",
                "rename ${paths.temp} ${paths.config}",
                "fsync-dir ${paths.ruleDir}",
            ),
            order,
        )
        val log = fs.log
        assertTrue(log.indexOf("chown ${paths.temp} 0:0") < log.indexOf("fsync ${paths.temp}"))
        assertTrue(log.indexOf("label ${paths.temp} $label") < log.indexOf("fsync ${paths.temp}"))
    }

    @Test
    fun `a stale SHA is a conflict and writes nothing`() {
        val fs = tree()
        val reply = fs.writer().commit("0".repeat(64), new.toByteArray())
        assertEquals(1, reply.exit)
        assertTrue(reply.conflict)
        assertEquals("CONFLICT=1", reply.lines[0])
        assertEquals(
            "configuration.json changed on disk since it was loaded (expected ${"0".repeat(64)}, " +
                "found ${sha(old)}); reload first",
            reply.error,
        )
        fs.assertUntouched()
        assertEquals(emptyList(), fs.backups())
        assertFalse(fs.log.any { it.startsWith("create") })
    }

    @Test
    fun `none against an existing file and a SHA against a missing one are conflicts`() {
        assertTrue(tree().writer().commit("none", new.toByteArray()).conflict)
        val reply = tree(withConfig = false).writer().commit(sha(old), new.toByteArray())
        assertTrue(reply.conflict)
        assertTrue(reply.error!!.contains("found none"))
        // sha256sum prints lowercase; an uppercase SHA is a different string
        assertTrue(tree().writer().commit(sha(old).uppercase(), new.toByteArray()).conflict)
    }

    @Test
    fun `none creates a missing file with no backup and the default label`() {
        val fs = tree(withConfig = false)
        val reply = fs.writer().commit("none", new.toByteArray())
        assertEquals(listOf("NEW_SHA=${sha(new)}", "OK=1"), reply.lines)
        assertNull(reply.backup)
        val cfg = fs.nodes.getValue(paths.config)
        assertContentEquals(new.toByteArray(), cfg.bytes)
        assertEquals(KotlinRuleWriter.DEFAULT_LABEL, cfg.label)
        assertEquals(0b110_000_000, cfg.mode, "a new file is 600")
        assertEquals(emptyList(), fs.backups())
    }

    @Test
    fun `a missing or unknown label gives the default label`() {
        for (l in listOf(null, "", "?")) {
            val fs = tree()
            fs.nodes.getValue(paths.config).label = l
            fs.writer().commit(sha(old), new.toByteArray())
            assertEquals(KotlinRuleWriter.DEFAULT_LABEL, fs.nodes.getValue(paths.config).label, "label $l")
        }
    }

    @Test
    fun `the backup keeps the old owner, the rule file becomes root and keeps its mode`() {
        val fs = tree()
        fs.nodes.getValue(paths.config).apply {
            uid = 1000
            gid = 1000
            mode = 0b110_100_100
        }
        val reply = fs.writer().commit(sha(old), new.toByteArray())
        val b = fs.nodes.getValue(reply.backup!!)
        assertEquals(Triple(1000, 1000, 0b110_000_000), Triple(b.uid, b.gid, b.mode))
        val cfg = fs.nodes.getValue(paths.config)
        assertEquals(Triple(0, 0, 0b110_100_100), Triple(cfg.uid, cfg.gid, cfg.mode))
    }

    @Test
    fun `the rule file keeps its mode, as sirm_sh does with stat`() {
        val cases =
            mapOf(
                0b110_110_110 to 0b110_110_110, // 666, as Storage Isolation creates it
                0b110_100_100 to 0b110_100_100, // 644
                0b110_000_000 to 0b110_000_000, // 600
                0b111_111_111 to 0b111_111_111, // 777
                0b100_110_110_110 to 0b110_000_000, // 4666: %a has four digits, so 600
                0b000_100_100 to 0b110_000_000, // 044: %a has two digits, so 600
                0 to 0b110_000_000, // 000: %a is "0", so 600
            )
        for ((before, after) in cases) {
            val fs = tree()
            fs.nodes.getValue(paths.config).mode = before
            val reply = fs.writer().commit(sha(old), new.toByteArray())
            assertEquals(0, reply.exit, "mode ${before.toString(8)}")
            assertEquals(after, fs.nodes.getValue(paths.config).mode, "mode ${before.toString(8)}")
            assertEquals(0b110_000_000, fs.nodes.getValue(reply.backup!!).mode, "backup of ${before.toString(8)}")
        }
    }

    @Test
    fun `usage errors come before anything else`() {
        for ((sha, len) in listOf("" to "3", "x" to "", "x" to "-1", "x" to "+3", "x" to "1e3", "x" to " 3")) {
            val fs = tree()
            val reply = fs.writer().commit(sha, len, new.toByteArray())
            assertEquals(listOf("ERROR=usage: commit <expected_sha> <byte_count> < file"), reply.lines, "'$sha' '$len'")
            assertEquals(1, reply.exit)
            assertNull(fs.nodes[paths.dataDir], "no dirs made")
        }
    }

    @Test
    fun `a size mismatch writes nothing but the data dir exists`() {
        for (len in listOf("${new.length - 1}", "${new.length + 1}", "0${new.length}")) {
            val fs = tree()
            val reply = fs.writer().commit(sha(old), len, new.toByteArray())
            assertEquals(listOf("ERROR=size mismatch: got ${new.length}, expected $len"), reply.lines)
            fs.assertUntouched()
            assertNotNull(fs.nodes[paths.backupDir])
        }
    }

    @Test
    fun `the shape checks match check_json_shape`() {
        val cases =
            mapOf(
                "" to "staged file is empty",
                "[]" to "staged file is not a JSON object",
                " $new" to "staged file is not a JSON object",
                "$new," to "staged file is not a JSON object",
                "$new\u000c" to "staged file is not a JSON object",
                "$new\u000b" to "staged file is not a JSON object",
                """{"mount_dirs_templates":[]}""" to "staged file has no packages field",
                """{"packages":[]}""" to "staged file has no mount_dirs_templates field",
                """{"packages":[],"mount_dirs_templates":[]}""" to null,
                "$new\n" to null,
                "$new \t\r\n\r\n" to null,
            )
        for ((text, error) in cases) {
            val fs = tree()
            val reply = fs.writer().commit(sha(old), text.toByteArray())
            if (error == null) {
                assertTrue(reply.ok, "'$text': $reply")
                assertContentEquals(text.toByteArray(), fs.nodes.getValue(paths.config).bytes, "written as sent")
            } else {
                assertEquals(listOf("ERROR=$error"), reply.lines, "'$text'")
                fs.assertUntouched()
                assertEquals(emptyList(), fs.backups())
            }
        }
    }

    @Test
    fun `a failed temp write leaves the old file whole and removes the temp file`() {
        for (fail in listOf("create", "write", "sync")) {
            val fs = tree()
            when (fail) {
                "create" -> fs.failCreate = { it == paths.temp }
                "write" -> fs.failWrite = { it == paths.temp }
                else -> fs.failSync = { it == paths.temp }
            }
            val reply = fs.writer().commit(sha(old), new.toByteArray())
            assertEquals(1, reply.exit, fail)
            assertEquals("cannot write ${paths.temp}", reply.error, fail)
            assertNotNull(reply.backup, "the backup came first")
            assertEquals(reply.lines.size, 2)
            fs.assertUntouched()
            assertEquals(1, fs.backups().size)
        }
    }

    @Test
    fun `a failed rename leaves the old file whole and removes the temp file`() {
        val fs = tree()
        fs.failRename = { it == paths.config }
        val reply = fs.writer().commit(sha(old), new.toByteArray())
        assertEquals(listOf("BACKUP=${paths.backup("configuration-$stamp.json")}", "ERROR=rename failed"), reply.lines)
        fs.assertUntouched()
    }

    @Test
    fun `a failed backup stops the write and leaves no partial backup`() {
        val fs = tree()
        fs.failWrite = { it.startsWith(paths.backupDir) }
        val reply = fs.writer().commit(sha(old), new.toByteArray())
        assertEquals(listOf("ERROR=backup failed"), reply.lines)
        fs.assertUntouched()
        assertEquals(emptyList(), fs.backups())
    }

    @Test
    fun `a data dir that can't be made is reported`() {
        val fs = tree()
        fs.failMkdir = { it == paths.dataDir }
        assertEquals(
            listOf("ERROR=cannot create ${paths.backupDir}"),
            fs.writer().commit(sha(old), new.toByteArray()).lines,
        )
        fs.assertUntouched()
    }

    @Test
    fun `a taken backup name gets -1, then -2`() {
        val fs = tree()
        fs.dir(paths.dataDir)
        fs.dir(paths.backupDir)
        fs.file(paths.backup("configuration-$stamp.json"), "x".toByteArray())
        fs.file(paths.backup("configuration-$stamp-1.json"), "y".toByteArray())
        val reply = fs.writer().commit(sha(old), new.toByteArray())
        assertEquals(paths.backup("configuration-$stamp-2.json"), reply.backup)
    }

    @Test
    fun `a stale temp file is replaced`() {
        val fs = tree()
        fs.file(paths.temp, "half a file".toByteArray(), label = "u:object_r:shell_data_file:s0").uid = 1000
        assertTrue(fs.writer().commit(sha(old), new.toByteArray()).ok)
        assertEquals(listOf(paths.config), fs.children(paths.ruleDir))
        assertEquals(label, fs.nodes.getValue(paths.config).label)
        assertEquals(0, fs.nodes.getValue(paths.config).uid)
    }

    @Test
    fun `retention keeps the newest 30 by time, so an old rule file's backup can go at once`() {
        val fs = tree()
        fs.dir(paths.dataDir)
        fs.dir(paths.backupDir)
        // 30 backups newer than the rule file
        for (i in 1..30) {
            fs.file(
                paths.backup("configuration-2026010%02d.json".format(i)),
                "b".toByteArray(),
                modifyNanos =
                    oldTime + i,
            )
        }
        val reply = fs.writer().commit(sha(old), new.toByteArray())
        assertTrue(reply.ok)
        assertEquals(paths.backup("configuration-$stamp.json"), reply.backup)
        assertEquals(30, fs.backups().size)
        assertNull(fs.nodes[reply.backup!!], "its time is the oldest, so it is pruned, as ls -1t | tail does")
    }

    @Test
    fun `retention removes the oldest beyond 30`() {
        val fs = tree()
        fs.dir(paths.dataDir)
        fs.dir(paths.backupDir)
        for (i in 1..31) {
            fs.file(
                paths.backup("configuration-a%02d.json".format(i)),
                "b".toByteArray(),
                modifyNanos = i.toLong(),
            )
        }
        fs.file(paths.backup("not-a-backup.json"), "b".toByteArray(), modifyNanos = 0)
        val reply = fs.writer().commit(sha(old), new.toByteArray())
        val left = fs.backups().map { it.substringAfterLast('/') }.toSet()
        assertEquals(31, left.size)
        assertTrue("configuration-a01.json" !in left && "configuration-a02.json" !in left)
        assertTrue("not-a-backup.json" in left)
        assertTrue(reply.backup!!.substringAfterLast('/') in left)
    }
}
