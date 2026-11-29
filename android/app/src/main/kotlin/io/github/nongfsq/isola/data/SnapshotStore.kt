package io.github.nongfsq.isola.data

import io.github.nongfsq.isola.core.snapshot.Snapshot
import java.io.File
import java.io.IOException

/**
 * The cached first frame on disk (ADR-0001 "Startup", addendum B11): one file in the
 * app's private `filesDir`, written by temp file and rename so a crash never leaves half
 * a snapshot. It is excluded from backups and device transfer (`res/xml`).
 *
 * [load] runs before the first frame (the splash screen waits for it), so it must stay
 * small: rules plus one row per app, a few tens of KB.
 */
class SnapshotStore(
    dir: File,
) {
    private val file = File(dir, FILE_NAME)
    private val temp = File(dir, "$FILE_NAME.tmp")

    fun load(): Snapshot? =
        try {
            if (file.isFile) Snapshot.decode(file.readBytes()) else null
        } catch (_: IOException) {
            null
        }

    fun save(snapshot: Snapshot) {
        try {
            temp.writeBytes(snapshot.encode())
            if (!temp.renameTo(file)) temp.delete()
        } catch (_: IOException) {
            // A missed snapshot only costs the next cold start its cached frame.
            temp.delete()
        }
    }

    private companion object {
        const val FILE_NAME = "snapshot-v1.bin"
    }
}
