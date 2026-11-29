package io.github.nongfsq.isola.core.snapshot

import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.apps.StorageGrant
import io.github.nongfsq.isola.core.sirm.BackendKind
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/**
 * The last live state, kept in app-private storage, that the first frame renders from
 * (ADR-0001 "Startup", addendum B11). It holds package names of isolated apps, so it
 * stays private to the app, is never exported, and never leaves the device.
 *
 * The format is a small versioned binary, so decoding 450 apps takes well under a frame.
 * Any file that isn't exactly this format decodes to null and is ignored.
 */
public class Snapshot(
    /** Milliseconds since the epoch, when the live data was read. */
    public val savedAt: Long,
    /** The rule file's bytes as last read or written, and their sha256 (`none` for no file). */
    public val rules: ByteArray,
    public val rulesSha: String,
    public val backend: BackendKind?,
    public val apps: List<InstalledApp>,
) {
    public fun encode(): ByteArray {
        val bytes = ByteArrayOutputStream(rules.size + apps.size * APP_BYTES_GUESS)
        DataOutputStream(bytes).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeLong(savedAt)
            out.writeUTF(rulesSha)
            out.writeInt(rules.size)
            out.write(rules)
            out.writeUTF(backend?.name.orEmpty())
            out.writeInt(apps.size)
            for (app in apps) {
                out.writeUTF(app.pkg)
                out.writeUTF(app.label)
                out.writeInt(app.uid)
                out.writeUTF(app.sharedUserId.orEmpty())
                out.writeBoolean(app.system)
                out.writeInt(app.targetSdk)
                out.writeInt(app.grants.fold(0) { acc, g -> acc or (1 shl g.ordinal) })
                out.writeLong(app.firstInstall)
                out.writeLong(app.lastUpdate)
                out.writeBoolean(app.enabled)
            }
        }
        return bytes.toByteArray()
    }

    public companion object {
        private const val MAGIC = 0x49534E50 // "ISNP"
        private const val VERSION = 2

        /** Version 1 had no `enabled` flag; it still decodes, with every app enabled. */
        private const val VERSION_1 = 1
        private const val APP_BYTES_GUESS = 96

        /** Caps that reject a corrupt length before it allocates. */
        private const val MAX_RULES = 16 * 1024 * 1024
        private const val MAX_APPS = 100_000

        /** Decodes [bytes], or returns null for anything that isn't a version-1 or version-2 snapshot. */
        public fun decode(bytes: ByteArray): Snapshot? =
            try {
                DataInputStream(ByteArrayInputStream(bytes)).use { read(it) }
            } catch (_: IOException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }

        private fun read(input: DataInputStream): Snapshot? {
            if (input.readInt() != MAGIC) return null
            val version = input.readInt()
            require(version == VERSION || version == VERSION_1) { "version" }
            val savedAt = input.readLong()
            val sha = input.readUTF()
            val size = input.readInt()
            require(size in 0..MAX_RULES) { "rules size" }
            val rules = ByteArray(size).also { input.readFully(it) }
            val backend = input.readUTF().takeIf { it.isNotEmpty() }?.let { BackendKind.valueOf(it) }
            val count = input.readInt()
            require(count in 0..MAX_APPS) { "app count" }
            val apps = List(count) { readApp(input, version) }
            if (input.read() != -1) return null
            return Snapshot(savedAt, rules, sha, backend, apps)
        }

        private fun readApp(
            input: DataInputStream,
            version: Int,
        ): InstalledApp {
            val pkg = input.readUTF()
            val label = input.readUTF()
            val uid = input.readInt()
            val shared = input.readUTF().takeIf { it.isNotEmpty() }
            val system = input.readBoolean()
            val targetSdk = input.readInt()
            val mask = input.readInt()
            val grants = StorageGrant.entries.filterTo(HashSet()) { mask and (1 shl it.ordinal) != 0 }
            val firstInstall = input.readLong()
            val lastUpdate = input.readLong()
            val enabled = version == VERSION_1 || input.readBoolean()
            return InstalledApp(pkg, label, uid, shared, system, targetSdk, grants, firstInstall, lastUpdate, enabled)
        }
    }
}
