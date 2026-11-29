package io.github.nongfsq.isola.feature.list

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.apps.AppList
import io.github.nongfsq.isola.core.apps.AppListModel
import io.github.nongfsq.isola.core.apps.AppRow
import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.sirm.BackendCondition
import io.github.nongfsq.isola.data.Edits
import io.github.nongfsq.isola.data.PackageSource
import io.github.nongfsq.isola.data.RulesController
import io.github.nongfsq.isola.data.RulesPhase
import io.github.nongfsq.isola.data.RulesState
import io.github.nongfsq.isola.ui.components.PillState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn

/** What S1 shows in one frame (addendum G1). */
data class ListUi(
    val content: ListContent = ListContent.Skeleton,
    val pill: PillState? = PillState.Loading,
    val engine: Boolean = false,
    val changedElsewhere: Boolean = false,
    /** Set when the live backend can't apply rules now: the backend banner. */
    val backend: BackendCondition? = null,
    val query: String = "",
    /** The engine is turned off and stops at the next reboot, but still isolates (engine 0.2.0). */
    val enginePending: Boolean = false,
)

sealed interface ListContent {
    /** No snapshot and no live data yet: six skeleton rows. */
    data object Skeleton : ListContent

    data class Rows(
        val model: AppListModel,
        /** Every row, before grouping: what a re-sort settles on. */
        val all: List<AppRow>,
    ) : ListContent
}

/**
 * S1's state: the rows from PackageManager and the rule file, grouped in frozen order
 * (design rules), computed off the main thread. Toggles go through [RulesController].
 */
class ListViewModel(
    private val app: Application,
    private val rules: RulesController,
    private val packages: PackageSource,
) : ViewModel() {
    private val query = MutableStateFlow("")

    /** The last settle; null means "settle on whatever shows" until something is changed. */
    private val base = MutableStateFlow<Set<String>?>(null)
    private var editedSinceSettle = false

    val ui: StateFlow<ListUi> =
        combine(rules.state, packages.apps, query, base) { s, apps, q, b -> build(s, apps, q, b) }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, ListUi())

    init {
        // The first live read replaces the snapshot; re-group then, unless the user already changed something.
        rules.state
            .map { it.live }
            .distinctUntilChanged()
            .filter { it }
            .onEach { if (!editedSinceSettle) base.value = null }
            .launchIn(viewModelScope)
    }

    fun onQuery(text: String) {
        val cleared = text.isBlank() && query.value.isNotBlank()
        query.value = text
        if (cleared) resort()
    }

    /** Re-groups the list: on return to S1, on resume, and when the search is cleared. */
    fun resort() {
        editedSinceSettle = false
        base.value = null
    }

    fun onToggle(
        row: AppRow,
        on: Boolean,
    ) {
        val content = ui.value.content as? ListContent.Rows ?: return
        // Freeze the groups as they are now, so the row stays where it is.
        if (base.value == null) base.value = AppList.settle(content.all)
        val apps = packages.apps.value.orEmpty()
        val edit =
            if (!row.installed) {
                Edits.removeRule(row.ruleName, app.getString(R.string.msg_rule_removed, row.ruleName))
            } else {
                val label = AppList.ruleLabel(row.ruleName, apps)
                Edits.setIsolated(
                    row.ruleName,
                    on,
                    app.getString(if (on) R.string.msg_isolated else R.string.msg_unisolated, label),
                )
            }
        if (rules.edit(edit)) editedSinceSettle = true
    }

    fun reload() {
        rules.reloadFromDisk()
    }

    fun startBackend() {
        rules.restartBackend()
    }

    private fun build(
        s: RulesState,
        apps: List<InstalledApp>?,
        q: String,
        b: Set<String>?,
    ): ListUi {
        val ready = apps != null && (s.phase == RulesPhase.Live || s.phase == RulesPhase.Cached)
        val content =
            if (!ready) {
                ListContent.Skeleton
            } else {
                val rows = AppList.rows(apps, s.file, showSystem = false)
                ListContent.Rows(AppList.model(rows, b ?: AppList.settle(rows), q), rows)
            }
        val backend = s.backend?.takeIf { s.live && !it.running }?.condition
        val pending = s.live && s.engineBackend && s.backend?.pending != null
        return ListUi(content, s.pill, s.engineBackend, s.changedElsewhere, backend, q, pending)
    }
}
