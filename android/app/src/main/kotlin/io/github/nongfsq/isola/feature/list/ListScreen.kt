package io.github.nongfsq.isola.feature.list

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.apps.AppRow
import io.github.nongfsq.isola.data.AppContainer
import io.github.nongfsq.isola.feature.server.LocalOpenServer
import io.github.nongfsq.isola.feature.server.ServerEntry
import io.github.nongfsq.isola.ui.components.AppIconSize
import io.github.nongfsq.isola.ui.components.BannerAction
import io.github.nongfsq.isola.ui.components.BannerKind
import io.github.nongfsq.isola.ui.components.GroupLabel
import io.github.nongfsq.isola.ui.components.GroupPosition
import io.github.nongfsq.isola.ui.components.IconSource
import io.github.nongfsq.isola.ui.components.IsolaBanner
import io.github.nongfsq.isola.ui.components.IsolaLayout
import io.github.nongfsq.isola.ui.components.LocalIconSource
import io.github.nongfsq.isola.ui.components.SearchField
import io.github.nongfsq.isola.ui.components.SkeletonRow
import io.github.nongfsq.isola.ui.components.groupItem
import io.github.nongfsq.isola.ui.englishPlural
import io.github.nongfsq.isola.ui.theme.IsolaMotion
import io.github.nongfsq.isola.ui.theme.IsolaTheme
import kotlinx.coroutines.flow.distinctUntilChanged

/** S1, wired to the app's shared objects. */
@Composable
fun ListScreen(
    container: AppContainer,
    onOpenApp: (String) -> Unit,
) {
    val app = LocalContext.current.applicationContext as Application
    val vm: ListViewModel =
        viewModel(
            factory = viewModelFactory { initializer { ListViewModel(app, container.rules, container.packages) } },
        )
    val ui by vm.ui.collectAsStateWithLifecycle()
    // RESUMED comes after the back transition ends, never during a predictive-back preview (NA-A8).
    LifecycleResumeEffect(vm) {
        vm.resort()
        onPauseOrDispose { }
    }
    ListContentScreen(
        ui = ui,
        actions =
            ListActions(
                onQuery = vm::onQuery,
                onToggle = vm::onToggle,
                onOpen = onOpenApp,
                onReload = vm::reload,
                onStart = vm::startBackend,
                onOpenServer = LocalOpenServer.current,
                onOptions = vm::onOptions,
                onRefresh = vm::refresh,
                onDismissNew = vm::dismissNew,
            ),
    )
}

/** What S1 can do. `onOpenServer` opens S7 (null outside its host: then the pill and Details do nothing). */
data class ListActions(
    val onQuery: (String) -> Unit = {},
    val onToggle: (AppRow, Boolean) -> Unit = { _, _ -> },
    val onOpen: (String) -> Unit = {},
    val onReload: () -> Unit = {},
    val onStart: () -> Unit = {},
    val onOpenServer: (() -> Unit)? = null,
    val onOptions: (ListOptions) -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onDismissNew: () -> Unit = {},
)

/** S1 from a [ListUi]: stateless, so the Compose tests drive it directly. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListContentScreen(
    ui: ListUi,
    actions: ListActions,
) {
    val page = IsolaTheme.colors.page
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val listState = rememberLazyListState()
    PrefetchIcons(listState, (ui.content as? ListContent.Rows)?.model)
    Scaffold(
        containerColor = page,
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.list_title)) },
                actions = { ServerEntry(ui.pill, ui.engine, actions.onOpenServer) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = page, scrolledContainerColor = page),
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        Box(
            Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                state = listState,
                contentPadding =
                    PaddingValues(
                        start = IsolaLayout.Gutter,
                        end = IsolaLayout.Gutter,
                        bottom = padding.calculateBottomPadding() + IsolaLayout.GroupGap,
                    ),
                modifier = Modifier.widthIn(max = IsolaLayout.MaxContentWidth).fillMaxSize(),
            ) {
                item(key = "search", contentType = "search") {
                    SearchField(
                        query = ui.query,
                        onQuery = actions.onQuery,
                        modifier = Modifier.padding(bottom = IsolaLayout.GroupGap),
                        trailing = { FilterButton(ui.options, actions.onOptions, actions.onRefresh) },
                    )
                }
                banners(ui, actions)
                when (val content = ui.content) {
                    ListContent.Skeleton -> skeleton()
                    is ListContent.Rows -> rows(content.model, ui.query, ui.options.changed, actions)
                }
            }
        }
    }
}

private fun LazyListScope.banners(
    ui: ListUi,
    actions: ListActions,
) {
    if (ui.changedElsewhere) {
        item(key = "banner-changed", contentType = "banner") {
            IsolaBanner(
                kind = BannerKind.Caution,
                title = stringResource(R.string.banner_changed_title),
                subtitle = stringResource(R.string.banner_changed_sub),
                action = BannerAction(stringResource(R.string.action_reload), actions.onReload),
                modifier = Modifier.padding(bottom = IsolaLayout.Tight).animateItem(),
            )
        }
    }
    if (ui.enginePending && ui.backend == null) {
        item(key = "banner-pending", contentType = "banner") {
            IsolaBanner(
                kind = BannerKind.Info,
                title = stringResource(R.string.banner_engine_pending_title),
                subtitle = stringResource(R.string.banner_engine_pending_sub),
                modifier = Modifier.padding(bottom = IsolaLayout.Tight).animateItem(),
            )
        }
    }
    if (ui.bothRunning) {
        item(key = "banner-both", contentType = "banner") {
            IsolaBanner(
                kind = BannerKind.Caution,
                title = stringResource(R.string.banner_both_running_title),
                subtitle = stringResource(R.string.banner_both_running_sub),
                action = actions.onOpenServer?.let { BannerAction(stringResource(R.string.action_details), it) },
                modifier = Modifier.padding(bottom = IsolaLayout.Tight).animateItem(),
            )
        }
    }
    val backend = ui.backend ?: return
    item(key = "banner-backend", contentType = "banner") {
        BackendBanner(backend, ui.engine, actions, Modifier.padding(bottom = IsolaLayout.Tight).animateItem())
    }
}

/** Six skeleton rows with uneven bars, as in the 2.1 WebUI (title, subtitle width). */
private val SkeletonWidths =
    listOf(0.58f to 0.38f, 0.44f to 0.52f, 0.66f to 0.30f, 0.40f to 0.46f, 0.52f to 0.34f, 0.48f to 0.40f)

private fun LazyListScope.skeleton() {
    item(key = "label-isolated", contentType = "label") { GroupLabel(stringResource(R.string.group_isolated)) }
    SkeletonWidths.forEachIndexed { i, (title, sub) ->
        item(key = "skeleton-$i", contentType = "skeleton") {
            SkeletonRow(title, sub, Modifier.groupItem(GroupPosition.of(i, SkeletonWidths.size)))
        }
    }
}

private fun LazyListScope.rows(
    model: ListModel,
    query: String,
    filtered: Boolean,
    actions: ListActions,
) {
    val search = model.search
    if (search != null) {
        item(key = "label-search", contentType = "label") {
            GroupLabel(englishPlural(R.plurals.search_count, search.size, search.size))
        }
        if (search.isEmpty()) {
            item(
                key = "search-none",
                contentType = "hint",
            ) { CentredHint(stringResource(R.string.search_none, query.trim())) }
        }
        // Search typing has no item animation (addendum I2): results replace at once.
        group(search, actions, animate = false)
        return
    }
    if (filtered && model.empty) {
        // Not the first-run hint: rules may exist, the filters only hide them.
        item(key = "filter-none", contentType = "hint") { CentredHint(stringResource(R.string.filter_none)) }
        return
    }
    if (model.fresh.isNotEmpty()) {
        stickyHeader(key = "label-new", contentType = "label-action") {
            NewGroupLabel(model.fresh.size, actions.onDismissNew)
        }
        group(model.fresh, actions, animate = true)
        item(key = "gap-new", contentType = "gap") { Spacer(Modifier.height(IsolaLayout.GroupGap)) }
    }
    if (model.firstRun) {
        item(key = "first-run", contentType = "banner") {
            IsolaBanner(
                kind = BannerKind.Hint,
                title = stringResource(R.string.first_run),
                modifier = Modifier.padding(bottom = IsolaLayout.GroupGap),
            )
        }
    }
    if (model.isolated.isNotEmpty()) {
        stickyHeader(key = "label-isolated", contentType = "label") {
            GroupLabel(
                stringResource(R.string.group_isolated_count, model.isolatedCount),
                Modifier.background(IsolaTheme.colors.page),
            )
        }
        group(model.isolated, actions, animate = true)
        item(key = "gap-isolated", contentType = "gap") { Spacer(Modifier.height(IsolaLayout.GroupGap)) }
    }
    if (model.apps.isNotEmpty()) {
        stickyHeader(key = "label-apps", contentType = "label") {
            GroupLabel(stringResource(R.string.group_apps), Modifier.background(IsolaTheme.colors.page))
        }
        group(model.apps, actions, animate = true)
    }
}

/** A one-line hint in place of a group: no search match, or nothing left by the filters. */
@Composable
private fun CentredHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = IsolaLayout.GroupGap),
    )
}

/**
 * "New · N" with **Dismiss** (2.1's new-apps group). The label lines up with the other
 * group labels; the text button keeps its 48 dp target and ends at the group's edge.
 */
@Composable
private fun NewGroupLabel(
    count: Int,
    onDismiss: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().background(IsolaTheme.colors.page),
    ) {
        Text(
            stringResource(R.string.group_new_count, count),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f).padding(start = IsolaLayout.Gutter).semantics { heading() },
        )
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_dismiss)) }
    }
}

/**
 * Prefetches icons one screen ahead of the last visible row (ADR-0001 "Icons"), so a fling
 * lands on real icons. Without an [IconSource] (tests) it does nothing.
 */
@Composable
private fun PrefetchIcons(
    state: LazyListState,
    model: ListModel?,
) {
    val source = LocalIconSource.current ?: return
    val px = with(LocalDensity.current) { AppIconSize.roundToPx() }
    val order = model?.order ?: return
    LaunchedEffect(source, order, px) {
        val index = HashMap<String, Int>(order.size * 2).also { m -> order.forEachIndexed { i, k -> m[k] = i } }
        snapshotFlow {
            val visible = state.layoutInfo.visibleItemsInfo
            val last = visible.asReversed().firstNotNullOfOrNull { index[it.key] } ?: -1
            last to visible.size
        }.distinctUntilChanged().collect { (last, count) ->
            val from = last + 1
            if (from < order.size) source.prefetch(order.subList(from, minOf(order.size, from + count)), px)
        }
    }
}

/** One group's rows as lazy items. Keys are the row keys, so a re-sort moves rows between groups. */
private fun LazyListScope.group(
    rows: List<AppRow>,
    actions: ListActions,
    animate: Boolean,
) {
    items(rows.size, key = { rows[it].key }, contentType = { "app" }) { i ->
        val row = rows[i]
        val reduced = IsolaTheme.reducedMotion
        // List re-sort (addendum I2): `spatial` placement, `effect` fades; instant under reduced motion.
        val motion =
            if (animate && !reduced) {
                Modifier.animateItem(IsolaMotion.effect(), IsolaMotion.spatial(), IsolaMotion.effect())
            } else {
                Modifier
            }
        AppListRow(
            row = row,
            onToggle = { on -> actions.onToggle(row, on) },
            onOpen = { actions.onOpen(row.key) },
            modifier = Modifier.groupItem(GroupPosition.of(i, rows.size)).then(motion),
        )
    }
}
