package io.github.nongfsq.isola.feature.list

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.apps.AppList
import io.github.nongfsq.isola.core.apps.AppRow
import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.sirm.BackendCondition
import io.github.nongfsq.isola.data.Edits
import io.github.nongfsq.isola.data.PackageSource
import io.github.nongfsq.isola.data.RulesController
import io.github.nongfsq.isola.data.RulesPhase
import io.github.nongfsq.isola.data.RulesState
import io.github.nongfsq.isola.ui.components.PillState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    /** The filter menu's choices (A5, N1). */
    val options: ListOptions = ListOptions(),
    /** The engine isolates and Storage Isolation's own server runs too: "use one". */
    val bothRunning: Boolean = false,
)

sealed interface ListContent {
    /** No snapshot and no live data yet: six skeleton rows. */
    data object Skeleton : ListContent

    data class Rows(
        val model: ListModel,
        /** The groups this frame was built on: what a toggle freezes. */
        val settled: Settled,
    ) : ListContent
}

/** The inputs that only S1 owns, bundled so the main combine stays typed. */
private data class ListInputs(
    val query: String,
    val base: Settled?,
    val options: ListOptions,
    val known: Set<String>?,
)

/**
 * S1's state: the rows from PackageManager and the rule file, filtered, sorted and grouped
 * in frozen order (design rules), computed off the main thread. Toggles go through
 * [RulesController]. While S1 is alive a receiver reloads the app table when a package is
 * added, removed or replaced.
 */
class ListViewModel(
    private val app: Application,
    private val rules: RulesController,
    private val packages: PackageSource,
) : ViewModel() {
    private val query = MutableStateFlow("")

    /** The last settle; null means "settle on whatever shows" until something is changed. */
    private val base = MutableStateFlow<Settled?>(null)
    private var editedSinceSettle = false

    /** Null until read from disk, so the first frame never sorts by the wrong order. */
    private val options = MutableStateFlow<ListOptions?>(null)

    private val prefs = ListPrefs(app)
    private val newApps = NewAppTracker(KnownApps(app.filesDir), viewModelScope)

    private val inputs =
        combine(query, base, options.filterNotNull(), newApps.known) { q, b, o, k -> ListInputs(q, b, o, k) }

    val ui: StateFlow<ListUi> =
        combine(rules.state, packages.apps, inputs, ::build)
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, ListUi())

    private val packageChanges = PackageChanges(app) { packages.load() }

    init {
        viewModelScope.launch {
            // The known set first: the first frame waits for the options, so it never lacks the New group.
            newApps.load()
            options.value = withContext(Dispatchers.IO) { prefs.load() }
            // S7's "Show system apps" is the same preference (NA3.d).
            addCloseable(
                prefs.watchSystemApps { on ->
                    if (options.value?.systemApps != on) {
                        options.update { it?.copy(systemApps = on) }
                        resort()
                    }
                },
            )
        }
        // The first live read replaces the snapshot; re-group then, unless the user already changed something.
        rules.state
            .map { it.live }
            .distinctUntilChanged()
            .filter { it }
            .onEach { if (!editedSinceSettle) base.value = null }
            .launchIn(viewModelScope)
        newApps.track(packages.apps.filterNotNull(), rules.state.map { ruleNames(it) })
        packageChanges.start(viewModelScope)
    }

    override fun onCleared() {
        packageChanges.stop()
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

    /** A new filter or sort applies at once: the user asked for a new order. */
    fun onOptions(next: ListOptions) {
        options.value = next
        resort()
        viewModelScope.launch(Dispatchers.IO) { prefs.save(next) }
    }

    /** **Dismiss** on the *New* group: its apps become known. */
    fun dismissNew() {
        val content = ui.value.content as? ListContent.Rows ?: return
        val pkgs = content.model.fresh.flatMap { row -> row.apps.map { it.pkg } }
        newApps.remember(pkgs)
        resort()
    }

    /** The menu's **Refresh**: read the rules and the app table again. */
    fun refresh() {
        rules.refresh()
        viewModelScope.launch { packages.load() }
    }

    fun onToggle(
        row: AppRow,
        on: Boolean,
    ) {
        val content = ui.value.content as? ListContent.Rows ?: return
        // Freeze the groups as they are now, so the row stays where it is.
        if (base.value == null) base.value = content.settled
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
        if (rules.edit(edit)) {
            editedSinceSettle = true
            // Isolating a new app answers its flag (2.1's new-apps-clear); the row stays put until the re-sort.
            if (on) newApps.remember(row.apps.map { it.pkg })
        }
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
        input: ListInputs,
    ): ListUi {
        val ready = apps != null && (s.phase == RulesPhase.Live || s.phase == RulesPhase.Cached)
        val content =
            if (!ready) {
                ListContent.Skeleton
            } else {
                val rows = AppList.rows(apps, s.file, showSystem = true)
                val fresh = NewApps.fresh(input.known, apps, ruleNames(s).orEmpty())
                val settled = input.base ?: ListModels.settle(rows, fresh)
                ListContent.Rows(ListModels.build(rows, settled, input.query, input.options), settled)
            }
        val backend = s.backend?.takeIf { s.live && !it.running }?.condition
        val pending = s.live && s.engineBackend && s.backend?.pending != null
        return ListUi(
            content,
            s.pill,
            s.engineBackend,
            s.changedElsewhere,
            backend,
            input.query,
            pending,
            input.options,
            bothRunning = s.live && s.backend?.bothRunning == true,
        )
    }
}

private fun ruleNames(s: RulesState): Set<String>? = s.file?.rules?.mapTo(HashSet()) { it.name }

/**
 * Reloads the app table while S1 is alive when a package is added, removed, replaced or
 * changed (enabled or disabled). Package broadcasts come from the system, which reaches a
 * non-exported receiver. An install arrives as a burst (remove, add, replace); one reload
 * covers it.
 */
private class PackageChanges(
    private val context: Context,
    private val reload: suspend () -> Unit,
) {
    private var scope: CoroutineScope? = null
    private var pending: Job? = null

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                pending?.cancel()
                pending =
                    scope?.launch {
                        delay(BURST_MILLIS)
                        reload()
                    }
            }
        }

    fun start(scope: CoroutineScope) {
        this.scope = scope
        val filter =
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun stop() {
        context.unregisterReceiver(receiver)
        scope = null
    }

    private companion object {
        const val BURST_MILLIS = 300L
    }
}
