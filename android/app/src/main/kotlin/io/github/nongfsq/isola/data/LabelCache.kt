package io.github.nongfsq.isola.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

/**
 * App labels on disk, keyed by (package, lastUpdateTime) (ADR-0001 "App list"), so a cold
 * start never waits for `loadLabel` on apps it has seen before, with or without root.
 * One small file in app-private `filesDir`, written by temp file and rename, excluded
 * from backups and device transfer like everything else there (`res/xml`).
 */
class LabelCache(
    dir: File,
) {
    private val file = File(dir, FILE_NAME)
    private val temp = File(dir, "$FILE_NAME.tmp")

    /** A label as last seen: valid while the package's lastUpdateTime is still [lastUpdate]. */
    data class Entry(
        val lastUpdate: Long,
        val label: String,
    )

    /** Every entry by package; empty when there is no file or it isn't this format. */
    fun load(): Map<String, Entry> =
        try {
            if (file.isFile) decode(file.readBytes()) else emptyMap()
        } catch (_: IOException) {
            emptyMap()
        }

    fun save(entries: Map<String, Entry>) {
        try {
            temp.writeBytes(encode(entries))
            if (!temp.renameTo(file)) temp.delete()
        } catch (_: IOException) {
            // A missed save only costs the next cold start some loadLabel calls.
            temp.delete()
        }
    }

    companion object {
        private const val FILE_NAME = "labels-v1.bin"
        private const val MAGIC = 0x49534C42 // "ISLB"
        private const val MAX_ENTRIES = 100_000

        fun encode(entries: Map<String, Entry>): ByteArray {
            val bytes = ByteArrayOutputStream(entries.size * ENTRY_BYTES_GUESS)
            DataOutputStream(bytes).use { out ->
                out.writeInt(MAGIC)
                out.writeInt(entries.size)
                for ((pkg, entry) in entries) {
                    out.writeUTF(pkg)
                    out.writeLong(entry.lastUpdate)
                    out.writeUTF(entry.label)
                }
            }
            return bytes.toByteArray()
        }

        /** Anything that isn't exactly this format decodes to an empty map. */
        fun decode(bytes: ByteArray): Map<String, Entry> =
            try {
                DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                    if (input.readInt() != MAGIC) return emptyMap()
                    val count = input.readInt()
                    if (count !in 0..MAX_ENTRIES) return emptyMap()
                    val out = HashMap<String, Entry>(count * 2)
                    repeat(count) { out[input.readUTF()] = Entry(input.readLong(), input.readUTF()) }
                    if (input.read() != -1) emptyMap() else out
                }
            } catch (_: IOException) {
                emptyMap()
            }

        private const val ENTRY_BYTES_GUESS = 64
    }
}
