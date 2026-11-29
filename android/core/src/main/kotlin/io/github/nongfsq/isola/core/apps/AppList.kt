package io.github.nongfsq.isola.core.apps

import io.github.nongfsq.isola.core.rules.Rule
import io.github.nongfsq.isola.core.rules.RuleFile
import java.text.CollationKey
import java.text.Collator
import java.util.Locale

/** The one line under an app's name on S1 (design S1; 2.1 copy). The UI turns it into text. */
public sealed interface RowNote {
    /**
     * An isolated app: the folders it sees ([templates] titles, then [customDirs]) and its
     * export count. Both lists empty reads "Own storage only".
     */
    public data class Sees(
        val templates: List<String>,
        val customDirs: List<String>,
        val exports: Int,
    ) : RowNote

    /** A rule whose app isn't installed: "Not installed · rule kept". */
    public data object NotInstalled : RowNote

    /** "Core system app", in the caution colour. */
    public data object CoreSystemApp : RowNote

    /** "No storage permission". */
    public data object NoStoragePermission : RowNote

    public data object None : RowNote
}

/**
 * One S1 row. [key] is the package (for a shared-UID group, its first member's package),
 * or the rule name for a rule without an app. [apps] are the installed apps the row
 * stands for: one app, every member of a shared-UID group (A3, one row per rule as in
 * the design canvas), or none for a rule without an app.
 */
public data class AppRow(
    val key: String,
    val ruleName: String,
    val label: String,
    val isolated: Boolean,
    val note: RowNote,
    val installed: Boolean,
    val system: Boolean,
    val apps: List<InstalledApp> = emptyList(),
)

/**
 * The S1 list as the screen shows it. Without a search there are two groups; with one,
 * [search] is one flat list with a live count, and the groups are empty.
 */
public data class AppListModel(
    val isolated: List<AppRow>,
    val apps: List<AppRow>,
    /** Distinct isolated rule names ("Isolated · N"); a shared-UID rule counts once. */
    val isolatedCount: Int,
    /** Rows matching the query, sorted; null when there is no query. */
    val search: List<AppRow>?,
) {
    /** No rule is on and nothing sits in the Isolated group: the first-run hint shows. */
    val firstRun: Boolean get() = search == null && isolatedCount == 0 && isolated.isEmpty()
}

/**
 * Builds S1 from the installed apps and the rule file, as the 2.1 WebUI does.
 *
 * **Frozen order** (design rules): which group a row sits in comes from [settle], taken
 * when the list is (re)sorted, not from the current file. A row you just flipped stays
 * where it is until the next [settle].
 */
public object AppList {
    private val builtInTitles =
        mapOf(
            "BUILT_IN_PHOTOS" to "Photos",
            "BUILT_IN_MUSIC" to "Music",
            "BUILT_IN_DOWNLOADS" to "Downloads",
        )

    /**
     * Every row: one per installed app, or one per shared-UID group (its members joined
     * with " + " by label), then rules whose app isn't installed. A group is a system row
     * only when every member is a system app; system rows show only when [showSystem], or
     * when their rule is on. Unsorted.
     */
    public fun rows(
        apps: List<InstalledApp>,
        file: RuleFile?,
        showSystem: Boolean,
    ): List<AppRow> {
        val out = ArrayList<AppRow>(apps.size)
        val used = HashSet<String>()
        val titles =
            file?.templates.orEmpty().associate {
                it.id to (builtInTitles[it.id] ?: it.title.ifEmpty { it.id })
            }
        val collator = labelCollator()
        for ((name, group) in apps.groupBy { it.ruleName }) {
            val members =
                if (group.size == 1) {
                    group
                } else {
                    group.sortedWith { a, b ->
                        collator.compare(a.label, b.label).takeIf { it != 0 }
                            ?: a.pkg.compareTo(b.pkg)
                    }
                }
            val rule = file?.rule(name)
            if (rule != null) used += name
            val on = rule?.enabled == true
            val system = members.all { it.system }
            if (system && !showSystem && !on) continue
            val note = noteFor(members, rule, file, titles)
            val key = members.minOf { it.pkg }
            val label = members.joinToString(" + ") { it.label }
            out += AppRow(key, name, label, on, note, installed = true, system = system, apps = members)
        }
        for (rule in file?.rules.orEmpty()) {
            if (!used.add(rule.name)) continue
            out +=
                AppRow(
                    rule.name,
                    rule.name,
                    rule.name,
                    rule.enabled,
                    RowNote.NotInstalled,
                    installed = false,
                    system = false,
                )
        }
        return out
    }

    /**
     * The name a rule is shown by: its app's label, the labels of every member of a
     * shared-UID rule joined with " + ", or the rule name when no app has it.
     */
    public fun ruleLabel(
        ruleName: String,
        apps: List<InstalledApp>,
    ): String {
        val members = apps.filter { it.ruleName == ruleName }
        return if (members.isEmpty()) ruleName else members.joinToString(" + ") { it.label }
    }

    private fun noteFor(
        members: List<InstalledApp>,
        rule: Rule?,
        file: RuleFile?,
        titles: Map<String, String>,
    ): RowNote =
        when {
            rule != null && rule.enabled && file != null -> {
                RowNote.Sees(
                    rule.mount.templateIds.mapNotNull { titles[it] },
                    rule.mount.customDirs,
                    file.exportCount(rule.name),
                )
            }

            members.any { it.critical } -> {
                RowNote.CoreSystemApp
            }

            members.all { !it.system && it.storageKind == StorageKind.NONE } -> {
                RowNote.NoStoragePermission
            }

            else -> {
                RowNote.None
            }
        }

    /** The keys that belong in the Isolated group now: rows that are on, and rules without an app. */
    public fun settle(rows: List<AppRow>): Set<String> =
        rows.filter { it.isolated || !it.installed }.mapTo(HashSet()) { it.key }

    /** Sorts as 2.1 does: installed first, then by label (case and accents ignored), then by key. */
    public fun sorted(rows: List<AppRow>): List<AppRow> {
        // One collation key per row instead of a collator call per comparison: about 3x faster at 500 rows.
        val collator = labelCollator()
        return rows
            .map { it to collator.getCollationKey(it.label) }
            .sortedWith(
                compareBy<Pair<AppRow, CollationKey>> { !it.first.installed }
                    .thenBy { it.second }
                    .thenBy { it.first.key },
            ).map { it.first }
    }

    /** Compares labels as 2.1 does: case and accents ignored. Not thread-safe: one per call. */
    public fun labelCollator(): Collator = Collator.getInstance(Locale.ROOT).apply { strength = Collator.PRIMARY }

    /**
     * The model for one frame. [base] is the last [settle]; [query] filters by label or
     * package, case-insensitively, into one flat list.
     */
    public fun model(
        rows: List<AppRow>,
        base: Set<String>,
        query: String,
    ): AppListModel {
        val all = sorted(rows)
        val count = all.filter { it.isolated }.mapTo(HashSet()) { it.ruleName }.size
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isNotEmpty()) {
            val hits =
                all.filter {
                    matches(it, q)
                }
            return AppListModel(emptyList(), emptyList(), count, hits)
        }
        val (isolated, rest) = all.partition { it.key in base }
        return AppListModel(isolated, rest, count, search = null)
    }

    /**
     * Whether [row] matches a search: [query], already trimmed and lowercased, is in its
     * label, its key, or any member's package.
     */
    public fun matches(
        row: AppRow,
        query: String,
    ): Boolean =
        row.label.lowercase(Locale.ROOT).contains(query) ||
            row.key.lowercase(Locale.ROOT).contains(query) ||
            row.apps.any { it.pkg.lowercase(Locale.ROOT).contains(query) }
}
