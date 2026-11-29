package io.github.nongfsq.isola.data

import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The disk label cache: a lossless round trip, and anything else read as empty. */
class LabelCacheTest {
    @TempDir lateinit var dir: File

    private val entries =
        mapOf(
            "com.example.reader" to LabelCache.Entry(2, "Reader · 读书"),
            "com.example.notes" to LabelCache.Entry(7, "Notes"),
        )

    @Test
    fun `round trip through the file`() {
        val cache = LabelCache(dir)
        assertTrue(cache.load().isEmpty())
        cache.save(entries)
        assertEquals(entries, LabelCache(dir).load())
        assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test
    fun `truncated, extended or foreign bytes decode to empty`() {
        val bytes = LabelCache.encode(entries)
        for (cut in listOf(
            0,
            3,
            8,
            bytes.size - 1,
        )) {
            assertTrue(LabelCache.decode(bytes.copyOf(cut)).isEmpty(), "cut $cut")
        }
        assertTrue(LabelCache.decode(bytes + 0).isEmpty())
        assertTrue(LabelCache.decode("{}".toByteArray()).isEmpty())
    }
}
