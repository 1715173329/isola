package io.github.nongfsq.isola.root.writer

import io.github.nongfsq.isola.core.sirm.CommitOutcome
import io.github.nongfsq.isola.core.writer.FileStat
import io.github.nongfsq.isola.core.writer.KotlinRuleWriter
import io.github.nongfsq.isola.core.writer.RulePaths
import io.github.nongfsq.isola.core.writer.WriteReply
import io.github.nongfsq.isola.core.writer.WriterFile
import io.github.nongfsq.isola.core.writer.WriterFs
import io.github.nongfsq.isola.root.RootOps
import io.github.nongfsq.isola.root.RootPaths
import io.github.nongfsq.isola.root.toOutcome
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermission
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The Kotlin [io.github.nongfsq.isola.root.RuleWriter]: its replies read as
 * `SirmRuleWriter`'s are, and the whole path from `RootOps.commit` to the file works on the
 * host's file system. Equality with `sirm.sh` on a device is tests/kwriter/'s job.
 */
class InProcessRuleWriterTest {
    private val dir: File = Files.createTempDirectory("isola-kwriter-test").toFile()
    private val paths = RulePaths(dir.path)
    private val rules = File(paths.config)
    private val ruleDir = File(paths.ruleDir)
    private val old = """{"packages":[],"mount_dirs_templates":[]}"""
    private val new =
        """{"packages":[{"user_id":0,"package_name":"org.example.notes","enabled":true}],""" +
            """"mount_dirs_templates":[]}"""

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun sha(s: String) = KotlinRuleWriter.sha256(s.toByteArray())

    @Test
    fun `replies map as sirm replies do`() {
        assertEquals(
            CommitOutcome.Saved("ab", "/b/c.json"),
            InProcessRuleWriter.outcome(WriteReply(0, listOf("BACKUP=/b/c.json", "NEW_SHA=ab", "OK=1"))),
        )
        assertEquals(
            CommitOutcome.Saved("ab", null),
            InProcessRuleWriter.outcome(WriteReply(0, listOf("NEW_SHA=ab", "OK=1"))),
        )
        assertEquals(
            CommitOutcome.Conflict,
            InProcessRuleWriter.outcome(WriteReply(1, listOf("CONFLICT=1", "ERROR=x"))),
        )
        assertEquals(
            CommitOutcome.Failed("rename failed", written = false),
            InProcessRuleWriter.outcome(WriteReply(1, listOf("BACKUP=/b", "ERROR=rename failed"))),
        )
        assertEquals(
            CommitOutcome.Failed("late", written = true),
            InProcessRuleWriter.outcome(WriteReply(1, listOf("NEW_SHA=ab", "ERROR=late"))),
        )
    }

    @Test
    fun `an unexpected exception is a failure that may have written`() {
        val throwing =
            object : WriterFs by NioWriterFs() {
                override fun stat(path: String): FileStat? = throw UnsupportedOperationException("boom")
            }
        val outcome = InProcessRuleWriter(throwing, paths).commit("none", new.toByteArray())
        assertIs<CommitOutcome.Failed>(outcome)
        assertTrue(outcome.written)
        assertTrue("boom" in outcome.reason)
    }

    @Test
    fun `RootOps commits through it, backup first, then the new file`() {
        ruleDir.mkdirs()
        rules.writeText(old)
        val ops =
            RootOps(
                { error("no sirm.sh on this path") },
                RootPaths(rules),
                writer = InProcessRuleWriter(NioWriterFs(), paths),
            )

        val saved = ops.commit(sha(old), new.toByteArray()).toOutcome()
        assertIs<CommitOutcome.Saved>(saved)
        assertEquals(sha(new), saved.newSha)
        assertContentEquals(new.toByteArray(), rules.readBytes())
        assertEquals(old, File(saved.backup!!).readText())
        assertEquals(listOf("configuration.json"), ruleDir.list()!!.toList())

        assertEquals(CommitOutcome.Conflict, ops.commit(sha(old), old.toByteArray()).toOutcome())
        assertContentEquals(new.toByteArray(), rules.readBytes())
    }

    @Test
    fun `a missing file is created with none`() {
        ruleDir.mkdirs()
        val saved = InProcessRuleWriter(NioWriterFs(), paths).commit("none", new.toByteArray())
        assertEquals(CommitOutcome.Saved(sha(new), null), saved)
        assertContentEquals(new.toByteArray(), rules.readBytes())
    }
}

/** [WriterFs] over java.nio for host tests. Owner and label calls fail, as they do for a non-root user. */
private class NioWriterFs : WriterFs {
    override fun stat(path: String): FileStat? {
        val p = Paths.get(path)
        if (!Files.exists(p)) return null
        val a = Files.readAttributes(p, "unix:mode,uid,gid,lastAccessTime,lastModifiedTime")
        return FileStat(
            isRegularFile = Files.isRegularFile(p),
            isDirectory = Files.isDirectory(p),
            uid = a["uid"] as Int,
            gid = a["gid"] as Int,
            mode = (a["mode"] as Int) and PERMISSIONS,
            accessNanos = (a["lastAccessTime"] as FileTime).to(TimeUnit.NANOSECONDS),
            modifyNanos = (a["lastModifiedTime"] as FileTime).to(TimeUnit.NANOSECONDS),
        )
    }

    override fun readFile(path: String): ByteArray = File(path).readBytes()

    override fun mkdir(
        path: String,
        mode: Int,
    ) {
        if (!File(path).mkdir()) throw IOException("mkdir $path")
    }

    override fun chmod(
        path: String,
        mode: Int,
    ) {
        Files.setPosixFilePermissions(Paths.get(path), perms(mode))
    }

    override fun list(dir: String): List<String>? = File(dir).list()?.toList()

    override fun label(path: String): String? = null

    override fun create(
        path: String,
        mode: Int,
    ): WriterFile {
        val out = FileOutputStream(path)
        Files.setPosixFilePermissions(Paths.get(path), perms(mode))
        return object : WriterFile {
            override fun write(bytes: ByteArray) = out.write(bytes)

            override fun chown(
                uid: Int,
                gid: Int,
            ): Unit = throw IOException("not root")

            override fun chmod(mode: Int) = Files.setPosixFilePermissions(Paths.get(path), perms(mode)).let { }

            override fun setLabel(label: String): Unit = throw IOException("no SELinux")

            override fun setTimes(
                accessNanos: Long,
                modifyNanos: Long,
            ) {
                Files.setLastModifiedTime(Paths.get(path), FileTime.from(modifyNanos, TimeUnit.NANOSECONDS))
            }

            override fun sync() = out.fd.sync()

            override fun close() = out.close()
        }
    }

    override fun rename(
        from: String,
        to: String,
    ) {
        Files.move(Paths.get(from), Paths.get(to), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    override fun syncDir(dir: String) = Unit

    override fun remove(path: String) {
        Files.delete(Paths.get(path))
    }

    private fun perms(mode: Int): Set<PosixFilePermission> =
        PosixFilePermission.entries.filterIndexed { i, _ -> mode and (OWNER_READ shr i) != 0 }.toSet()

    private companion object {
        const val PERMISSIONS = 0xfff
        const val OWNER_READ = 0b100_000_000
    }
}
