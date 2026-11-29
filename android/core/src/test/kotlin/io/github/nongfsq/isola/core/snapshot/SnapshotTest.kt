package io.github.nongfsq.isola.core.snapshot

import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.apps.StorageGrant
import io.github.nongfsq.isola.core.sirm.BackendKind
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The cached first frame's file: a lossless round trip, and anything else ignored. */
class SnapshotTest {
    private val rules = "{\"packages\":[],\"mount_dirs_templates\":[]}\n".toByteArray()
    private val apps =
        listOf(
            InstalledApp(
                "com.example.reader",
                "Reader · 读书",
                10_123,
                null,
                false,
                34,
                setOf(StorageGrant.READ, StorageGrant.MEDIA),
                1,
                2,
            ),
            InstalledApp("com.example.suite.a", "Suite A", 10_124, "com.example.suite", true, 30, emptySet(), 3, 4),
            InstalledApp("com.example.off", "Off", 10_125, null, false, 33, emptySet(), 5, 6, enabled = false),
        )
    private val snapshot = Snapshot(1_764_400_000_000, rules, "ab".repeat(32), BackendKind.ENGINE, apps)

    @Test
    fun `round trip`() {
        val back = assertNotNull(Snapshot.decode(snapshot.encode()))
        assertEquals(snapshot.savedAt, back.savedAt)
        assertContentEquals(rules, back.rules)
        assertEquals(snapshot.rulesSha, back.rulesSha)
        assertEquals(BackendKind.ENGINE, back.backend)
        assertEquals(apps, back.apps)
        assertNull(Snapshot(0, ByteArray(0), "none", null, emptyList()).encode().let(Snapshot::decode)?.backend)
    }

    @Test
    fun `truncated, extended, foreign or empty files decode to null`() {
        val bytes = snapshot.encode()
        for (cut in listOf(0, 3, 8, 20, bytes.size - 1)) assertNull(Snapshot.decode(bytes.copyOf(cut)), "cut at $cut")
        assertNull(Snapshot.decode(bytes + 0))
        assertNull(Snapshot.decode("{\"not\":\"a snapshot\"}".toByteArray()))
        val otherVersion = bytes.copyOf().also { it[7] = 9 }
        assertNull(Snapshot.decode(otherVersion))
    }

    @Test
    fun `a version-1 file still decodes, with every app enabled`() {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(0x49534E50)
            out.writeInt(1)
            out.writeLong(7)
            out.writeUTF("none")
            out.writeInt(0)
            out.writeUTF("")
            out.writeInt(1)
            out.writeUTF("com.example.notes")
            out.writeUTF("Notes")
            out.writeInt(10_101)
            out.writeUTF("")
            out.writeBoolean(false)
            out.writeInt(34)
            out.writeInt(0)
            out.writeLong(1)
            out.writeLong(2)
        }
        val back = assertNotNull(Snapshot.decode(bytes.toByteArray()))
        assertEquals(
            listOf(InstalledApp("com.example.notes", "Notes", 10_101, null, false, 34, emptySet(), 1, 2)),
            back.apps,
        )
    }

    @Test
    fun `a corrupt length is rejected before it allocates`() {
        val bytes = snapshot.encode()
        // magic(4) + version(4) + savedAt(8) + sha UTF (2 + 64), then the rules length.
        val at = 4 + 4 + 8 + 2 + 64
        val huge = bytes.copyOf().also { b -> byteArrayOf(0x7F, -1, -1, -1).copyInto(b, at) }
        assertNull(Snapshot.decode(huge))
    }
}
