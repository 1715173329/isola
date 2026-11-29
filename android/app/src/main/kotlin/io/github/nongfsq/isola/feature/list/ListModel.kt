package io.github.nongfsq.isola.feature.list

import androidx.compose.runtime.Immutable
import io.github.nongfsq.isola.core.apps.AppList
import io.github.nongfsq.isola.core.apps.AppRow
import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.apps.StorageGrant
import io.github.nongfsq.isola.core.apps.StorageKind
import java.util.Locale

/** S1's sort orders (A5, N1). Rules without an app always come last. */
enum class SortOrder {
    /** By label, case and accents ignored (2.1's default). */
    NAME,

    /** Newest install first (2.1's "Recently installed"). */
    INSTALLED,

    /** Newest update first (2.1's "Recently updated"). */
    UPDATED,

    /**
     * Isolated apps first, then by label. The groups already put isolated apps first, so
     * this changes the flat search list; inside a group it sorts by label.
     */
    ISOLATED_FIRST,
}

/**
 * What the filter menu shows and how it sorts (A5, N1). The defaults are 2.1's list: every
 * user app, no system app, by name. Each flag says whether that kind of app is shown.
 *
 * A row in the *Isolated* group is never hidden by the kind filters (user, system,
 * disabled, no storage permission, scoped storage), so an active rule can't disappear from
 * sight; only [isolated] hides it.
 */
@Immutable
data class ListOptions(
    val userApps: Boolean = true,
    val systemApps: Boolean = false,
    val isolated: Boolean = true,
    val notIsolated: Boolean = true,
    val disabledApps: Boolean = true,
    val noPermission: Boolean = true,
    val scopedApps: Boolean = true,
    val sort: SortOrder = SortOrder.NAME,
) {
    /** Anything other than the defaults: the filter icon is tinted so the user knows rows are hidden or reordered. */
    val changed: Boolean get() = this != ListOptions()
}

/**
 * Which group each row sits in, taken when the list is (re)sorted (frozen order, design
 * rules). [isolated] is the *Isolated* group; [fresh] is the *New* group (2.1's new-apps).
 */
@Immutable
data class Settled(
    val isolated: Set<String>,
    val fresh: Set<String>,
)

/**
 * The S1 list as the screen shows it. Without a search there are up to three groups
 * (*New*, *Isolated*, *Apps*); with one, [search] is one flat list with a live count.
 */
@Immutable
data class ListModel(
    val fresh: List<AppRow>,
    val isolated: List<AppRow>,
    val apps: List<AppRow>,
    /** Distinct isolated rule names ("Isolated · N"); a shared-UID rule counts once. */
    val isolatedCount: Int,
    /** Rows matching the query, filtered and sorted; null when there is no query. */
    val search: List<AppRow>?,
) {
    /** No rule is on and nothing sits in the *Isolated* or *New* group: the first-run hint shows. */
    val firstRun: Boolean
        get() = search == null && isolatedCount == 0 && isolated.isEmpty() && fresh.isEmpty()

    /** Nothing to show outside a search: with filters on, they hide every row. */
    val empty: Boolean get() = fresh.isEmpty() && isolated.isEmpty() && apps.isEmpty()

    /** Every row's key in screen order: what the icon prefetch walks. */
    val order: List<String> by lazy {
        (search ?: (fresh + isolated + apps)).filter { it.installed }.map { it.key }
    }
}

/** Builds S1 from the rows: filters, sort, groups and search. Pure, so the JVM suite pins it. */
object ListModels {
    /**
     * "Verified" (A5) read offline: an app Android itself keeps in scoped storage (targets
     * API 30 or later, without All-files access), so it can't scatter files. Pending the
     * owner's confirmation through the coordinator.
     */
    fun scoped(app: InstalledApp): Boolean =
        app.targetSdk >= SCOPED_STORAGE_SDK && StorageGrant.ALL_FILES !in app.grants

    /** The groups as they are now: rows that are on (and rules without an app), and new apps. */
    fun settle(
        rows: List<AppRow>,
        newPackages: Set<String>,
    ): Settled {
        val isolated = AppList.settle(rows)
        val fresh =
            rows
                .filter { it.key !in isolated && !it.system && it.apps.any { app -> app.pkg in newPackages } }
                .mapTo(HashSet()) { it.key }
        return Settled(isolated, fresh)
    }

    /** Whether [options] show [row], given the group it settled in. */
    fun visible(
        row: AppRow,
        inIsolated: Boolean,
        options: ListOptions,
    ): Boolean =
        when {
            inIsolated -> options.isolated
            !options.notIsolated -> false
            else -> kindShown(row, options)
        }

    /** The kind filters: user or system, disabled, no storage permission, scoped storage. */
    private fun kindShown(
        row: AppRow,
        options: ListOptions,
    ): Boolean {
        val apps = row.apps
        if (apps.isEmpty()) return true
        val hiddenKind =
            (row.system && !options.systemApps) ||
                (!row.system && !options.userApps) ||
                (!options.disabledApps && apps.all { !it.enabled }) ||
                (!options.noPermission && apps.all { it.storageKind == StorageKind.NONE }) ||
                (!options.scopedApps && apps.all(::scoped))
        return !hiddenKind
    }

    /** [rows] in [order]. [isolated] is the settled *Isolated* group, for [SortOrder.ISOLATED_FIRST]. */
    fun sorted(
        rows: List<AppRow>,
        order: SortOrder,
        isolated: Set<String>,
    ): List<AppRow> {
        val byName = AppList.sorted(rows)
        val rank = HashMap<String, Int>(byName.size * 2).also { m -> byName.forEachIndexed { i, r -> m[r.key] = i } }
        val name = compareBy<AppRow> { rank.getValue(it.key) }
        val installedFirst = compareBy<AppRow> { !it.installed }
        val comparator =
            when (order) {
                SortOrder.NAME -> {
                    return byName
                }

                SortOrder.INSTALLED -> {
                    installedFirst.thenByDescending { r ->
                        r.apps.maxOfOrNull { it.firstInstall }
                            ?: 0
                    }
                }

                SortOrder.UPDATED -> {
                    installedFirst.thenByDescending { r -> r.apps.maxOfOrNull { it.lastUpdate } ?: 0 }
                }

                SortOrder.ISOLATED_FIRST -> {
                    installedFirst.thenBy { it.key !in isolated }
                }
            }
        return rows.sortedWith(comparator.then(name))
    }

    /**
     * The model for one frame. [settled] is the last settle; [query] filters by label or
     * package, case-insensitively, into one flat list. Filters apply in both views.
     */
    fun build(
        rows: List<AppRow>,
        settled: Settled,
        query: String,
        options: ListOptions,
    ): ListModel {
        val count = rows.filter { it.isolated }.mapTo(HashSet()) { it.ruleName }.size
        val shown = rows.filter { visible(it, it.key in settled.isolated, options) }
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isNotEmpty()) {
            val hits = shown.filter { AppList.matches(it, q) }
            return ListModel(emptyList(), emptyList(), emptyList(), count, sorted(hits, options.sort, settled.isolated))
        }
        val all = sorted(shown, options.sort, settled.isolated)
        val isolated = ArrayList<AppRow>()
        val fresh = ArrayList<AppRow>()
        val rest = ArrayList<AppRow>(all.size)
        for (row in all) {
            when (row.key) {
                in settled.isolated -> isolated += row
                in settled.fresh -> fresh += row
                else -> rest += row
            }
        }
        return ListModel(fresh, isolated, rest, count, search = null)
    }

    private const val SCOPED_STORAGE_SDK = 30
}

/**
 * New apps (2.1's `new-apps`, read in the app): a user app is new when it isn't in the
 * known set and has no rule. It stays new until it is dismissed or isolated, as in 2.1.
 * The first time there is no known set, every app present is recorded and none is new,
 * like the 2.1 watcher's first scan.
 */
object NewApps {
    /** The packages to flag; empty until the known set has been recorded. */
    fun fresh(
        known: Set<String>?,
        apps: List<InstalledApp>,
        ruleNames: Set<String>,
    ): Set<String> {
        if (known == null) return emptySet()
        return apps
            .filter { !it.system && it.pkg !in known && it.ruleName !in ruleNames }
            .mapTo(HashSet()) { it.pkg }
    }

    /**
     * The known set to keep after this load: the first record, or the old set without
     * apps that are gone, plus every user app that now has a rule.
     */
    fun next(
        known: Set<String>?,
        apps: List<InstalledApp>,
        ruleNames: Set<String>,
    ): Set<String> {
        val user = apps.filter { !it.system }
        if (known == null) return user.mapTo(HashSet()) { it.pkg }
        val present = user.mapTo(HashSet()) { it.pkg }
        return known.filterTo(HashSet()) { it in present } + user.filter { it.ruleName in ruleNames }.map { it.pkg }
    }
}
