package io.github.nongfsq.isola.core.writer

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BackupPolicyTest {
    @Test
    fun `the timestamp is date with year month day and time in the clock zone`() {
        val at = Instant.parse("2026-01-02T03:04:05.999Z")
        assertEquals("20260102-030405", BackupPolicy.timestamp(Clock.fixed(at, ZoneOffset.UTC)))
        assertEquals("20260102-110405", BackupPolicy.timestamp(Clock.fixed(at, ZoneId.of("Asia/Shanghai"))))
    }

    @Test
    fun `the glob configuration-star-json`() {
        for (n in listOf("configuration-.json", "configuration-20260102-030405.json", "configuration-x-1.json")) {
            assertTrue(BackupPolicy.isBackupName(n), n)
        }
        for (n in listOf(
            "configuration.json",
            "configuration-x.json.bak",
            ".configuration-x.json",
            "configuration-json",
        )) {
            assertFalse(BackupPolicy.isBackupName(n), n)
        }
    }

    @Test
    fun `ls -t order is time first, then the name in byte order`() {
        val e =
            listOf(
                BackupPolicy.Entry("configuration-b.json", 5),
                BackupPolicy.Entry("configuration-a.json", 5),
                BackupPolicy.Entry("configuration-B.json", 5),
                BackupPolicy.Entry("configuration-z.json", 9),
                BackupPolicy.Entry("configuration-y.json", 1),
            )
        assertEquals(
            listOf("configuration-a.json", "configuration-b.json", "configuration-y.json"),
            BackupPolicy.toPrune(e, keep = 2).map { it.name },
        )
        assertEquals(emptyList(), BackupPolicy.toPrune(e, keep = 5))
    }

    @Test
    fun `sha256 is lowercase hex`() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            KotlinRuleWriter.sha256(ByteArray(0)),
        )
    }
}
