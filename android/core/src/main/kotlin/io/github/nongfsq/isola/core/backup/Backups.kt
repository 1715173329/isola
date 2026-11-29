package io.github.nongfsq.isola.core.backup

import io.github.nongfsq.isola.core.json.JsonArray
import io.github.nongfsq.isola.core.json.JsonBoolean
import io.github.nongfsq.isola.core.json.JsonNumber
import io.github.nongfsq.isola.core.json.JsonObject
import io.github.nongfsq.isola.core.json.JsonString
import io.github.nongfsq.isola.core.json.JsonValue
import io.github.nongfsq.isola.core.rules.RuleFile

/**
 * One backup from the root side's `backups()` (sirm-contract §5 `backups`, plus its bytes
 * so S7 can say what each one changed without a second call).
 */
public class BackupEntry(
    /** `/data/adb/storage_isolation_rule_manager/backups/configuration-<stamp>[-n].json`. */
    public val path: String,
    public val size: Long,
    /** Modification time, epoch seconds. */
    public val mtime: Long,
    /** The file's bytes; null when it was too large to send or could not be read. */
    public val bytes: ByteArray?,
)

/** The list `backups()` returns: the newest backups first, and how many there are in all. */
public class BackupList(
    public val entries: List<BackupEntry>,
    public val total: Int,
    /** Set when the backups directory could not be read. */
    public val error: String? = null,
)

/** One S7 backup row: when, and what restoring it would bring back (the 2.1 WebUI's `diffText`). */
public data class BackupRow(
    val path: String,
    /** When the backup was made (the change it undoes happened then), epoch milliseconds. */
    val whenMillis: Long,
    /** "+ Reader · Notes: folders", "Settings", or null when the backup could not be read. */
    val change: String?,
)

public object Backups {
    /** The 2.1 WebUI shows the newest ten. */
    public const val SHOWN: Int = 10

    /** sirm.sh keeps the newest 30 (`KEEP_BACKUPS`). */
    public const val KEPT: Int = 30

    private val NAME = Regex("""configuration-(\d{8}-\d{6})(?:-\d+)?\.json""")

    /** A backup's file name as `sirm.sh` writes it, nothing else. */
    public fun isBackupName(name: String): Boolean = NAME.matches(name)

    /**
     * When the backup was made, from its name (`configuration-YYYYMMDD-HHMMSS[-n].json`, local
     * time on the device), as epoch milliseconds in [zone]; null for any other name.
     */
    public fun timeOf(
        path: String,
        zone: java.util.TimeZone = java.util.TimeZone.getDefault(),
    ): Long? {
        val stamp = NAME.matchEntire(path.substringAfterLast('/'))?.groupValues?.get(1) ?: return null
        val format =
            java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).apply {
                timeZone = zone
                isLenient = false
            }
        return runCatching { format.parse(stamp)?.time }.getOrNull()
    }

    /**
     * The S7 rows for [list], newest first, each saying what changed between that backup and
     * the next newer file ([current] for the newest). [label] names a rule for people.
     */
    public fun rows(
        list: BackupList,
        current: RuleFile?,
        label: (String) -> String,
    ): List<BackupRow> {
        val sorted =
            list.entries
                .sortedWith(compareByDescending<BackupEntry> { timeOf(it.path) ?: 0L }.thenByDescending { it.mtime })
                .take(SHOWN)
        var newer = current
        return sorted.map { e ->
            val file = e.bytes?.let { runCatching { RuleFile.parse(it) }.getOrNull() }
            val change = if (file != null && newer != null) BackupDiff.describe(file, newer, label) else null
            if (file != null) newer = file
            BackupRow(e.path, timeOf(e.path) ?: e.mtime * MILLIS, change)
        }
    }

    private const val MILLIS = 1_000L
}

/** What restoring a backup brings back, in the 2.1 WebUI's words (`diffText`). */
public object BackupDiff {
    /**
     * What changed from [older] to [newer]: `+ Name` (isolated), `− Name` (turned off),
     * `Name: folders`, `− Name rule`, `Name: + export`, `Name: − export`, `Name: exports`,
     * `Name: providers`. Two items at most, then `· +n`; `Settings` when no rule changed.
     */
    public fun describe(
        older: RuleFile,
        newer: RuleFile,
        label: (String) -> String,
    ): String {
        val ra = rulesByName(older)
        val rb = rulesByName(newer)
        val names =
            LinkedHashSet<String>().apply {
                addAll(ra.keys)
                addAll(rb.keys)
                addAll(observerNames(older))
                addAll(observerNames(newer))
            }
        val out = ruleChanges(ra, rb, label) + names.flatMap { exportChanges(older, newer, it, label) }
        return when {
            out.isEmpty() -> "Settings"
            out.size > 2 -> out.take(2).joinToString(" · ") + " · +${out.size - 2}"
            else -> out.joinToString(" · ")
        }
    }

    private fun ruleChanges(
        ra: Map<String, JsonObject>,
        rb: Map<String, JsonObject>,
        label: (String) -> String,
    ): List<String> {
        val out = mutableListOf<String>()
        for ((n, r) in rb) {
            val o = ra[n]
            when {
                o == null || (!o.enabled() && r.enabled()) -> out += "+ ${label(n)}"
                o.enabled() && !r.enabled() -> out += "− ${label(n)}"
                o != r -> out += "${label(n)}: folders"
            }
        }
        for (n in ra.keys) if (n !in rb) out += "− ${label(n)} rule"
        return out
    }

    private fun exportChanges(
        older: RuleFile,
        newer: RuleFile,
        n: String,
        label: (String) -> String,
    ): List<String> {
        val xa = observersOf(older, n)
        val xb = observersOf(newer, n)
        val export =
            when {
                xb.size > xa.size -> "${label(n)}: + export"
                xb.size < xa.size -> "${label(n)}: − export"
                xa != xb -> "${label(n)}: exports"
                else -> null
            }
        val providers = "${label(n)}: providers".takeIf { overrideOf(older, n) != overrideOf(newer, n) }
        return listOfNotNull(export, providers)
    }

    private fun root(file: RuleFile): JsonObject? = file.document.root as? JsonObject

    private fun rulesByName(file: RuleFile): Map<String, JsonObject> =
        objects(root(file)?.get("packages"))
            .filter { (it["user_id"] as? JsonNumber)?.literal == "0" }
            .mapNotNull { r -> (r["package_name"] as? JsonString)?.value?.let { it to r } }
            .toMap(LinkedHashMap())

    private fun observerNames(file: RuleFile): List<String> =
        objects(root(file)?.get("observers")).mapNotNull { (it["package_name"] as? JsonString)?.value }

    private fun observersOf(
        file: RuleFile,
        name: String,
    ): List<JsonObject> =
        objects(root(file)?.get("observers")).filter {
            it.isUser0() &&
                (it["package_name"] as? JsonString)?.value == name
        }

    /** `default`, `on` or `off`: the `enhanced_mode.package_override` for [name], as the WebUI reads it. */
    private fun overrideOf(
        file: RuleFile,
        name: String,
    ): String {
        val em = root(file)?.get("enhanced_mode") as? JsonObject ?: return "default"
        val o =
            objects(em["package_override"]).firstOrNull {
                (it["name"] as? JsonString)?.value == name && it.isUser0()
            } ?: return "default"
        return if (o["app_interaction_fix"] == JsonBoolean.TRUE) "off" else "on"
    }
}

private fun JsonObject.isUser0(): Boolean = (this["user_id"] as? JsonNumber)?.literal?.let { it == "0" } ?: true

private fun JsonObject.enabled(): Boolean = this["enabled"] == JsonBoolean.TRUE

private fun objects(value: JsonValue?): List<JsonObject> =
    (value as? JsonArray)?.items.orEmpty().filterIsInstance<JsonObject>()
