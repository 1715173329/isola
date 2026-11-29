package io.github.nongfsq.isola.core.writer

import java.time.Clock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Backup names and retention, as `sirm.sh`'s `backup_current` has them.
 *
 * - The name is `configuration-<YYYYMMDD-HHMMSS>.json` in local time (`date +%Y%m%d-%H%M%S`).
 *   While that name is taken, it tries `configuration-<now>-1.json`, `-2`, and so on,
 *   reading the clock again for each try, as the shell loop does.
 * - After a backup, only the newest [KEEP] files matching `configuration-*.json` stay.
 *   "Newest" is `ls -1t`: modification time, newest first, then the name in byte order.
 *   A backup keeps the rule file's modification time (`cp -p`), so the order follows
 *   the rule files' times, not when the backups were made.
 */
public object BackupPolicy {
    /** `KEEP_BACKUPS` in `sirm.sh`. */
    public const val KEEP: Int = 30

    private const val PREFIX = "configuration-"
    private const val SUFFIX = ".json"
    private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

    /** `date +%Y%m%d-%H%M%S` at [clock]'s instant, in [clock]'s zone. */
    public fun timestamp(clock: Clock): String = LocalDateTime.now(clock).format(STAMP)

    /** The first free backup name; [taken] says whether a name is in use (`[ -e ]`). */
    public fun nextName(
        clock: Clock,
        taken: (String) -> Boolean,
    ): String {
        var name = "$PREFIX${timestamp(clock)}$SUFFIX"
        var n = 1
        while (taken(name)) {
            name = "$PREFIX${timestamp(clock)}-$n$SUFFIX"
            n++
        }
        return name
    }

    /** Whether the shell glob `configuration-*.json` matches [name]. */
    public fun isBackupName(name: String): Boolean =
        name.length >= PREFIX.length + SUFFIX.length && name.startsWith(PREFIX) && name.endsWith(SUFFIX)

    /** One backup file as the pruning sees it. */
    public data class Entry(
        val name: String,
        val modifyNanos: Long,
    )

    /** The entries to delete so that the newest [keep] stay, in `ls -1t` order. */
    public fun toPrune(
        entries: List<Entry>,
        keep: Int = KEEP,
    ): List<Entry> = entries.sortedWith(LS_T_ORDER).drop(keep)

    // ls -t: newer first; equal times by name, in byte (strcmp) order.
    private val LS_T_ORDER: Comparator<Entry> =
        Comparator<Entry> { a, b -> b.modifyNanos.compareTo(a.modifyNanos) }
            .then { a, b -> compareBytes(a.name, b.name) }

    private fun compareBytes(
        a: String,
        b: String,
    ): Int {
        val x = a.toByteArray(Charsets.UTF_8)
        val y = b.toByteArray(Charsets.UTF_8)
        for (i in 0 until minOf(x.size, y.size)) {
            val d = (x[i].toInt() and BYTE) - (y[i].toInt() and BYTE)
            if (d != 0) return d
        }
        return x.size - y.size
    }

    private const val BYTE = 0xff
}
