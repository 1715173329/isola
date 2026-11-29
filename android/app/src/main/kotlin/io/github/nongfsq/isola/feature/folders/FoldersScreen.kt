package io.github.nongfsq.isola.feature.folders

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.access.PathCheck
import io.github.nongfsq.isola.data.AppContainer
import io.github.nongfsq.isola.feature.app.PageBanner
import io.github.nongfsq.isola.feature.app.PageBannerStack
import io.github.nongfsq.isola.feature.app.PageTopBar
import io.github.nongfsq.isola.feature.app.pageBanners
import io.github.nongfsq.isola.ui.components.BannerAction
import io.github.nongfsq.isola.ui.components.BannerKind
import io.github.nongfsq.isola.ui.components.GroupLabel
import io.github.nongfsq.isola.ui.components.IsolaBanner
import io.github.nongfsq.isola.ui.components.IsolaLayout
import io.github.nongfsq.isola.ui.components.LocalIsolaSnackbar
import io.github.nongfsq.isola.ui.components.SnackbarMessage
import io.github.nongfsq.isola.ui.theme.IsolaMotion
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/** S3 and S4, wired to the app's shared objects. */
@Composable
fun FoldersScreen(
    container: AppContainer,
    pkg: String,
    onBack: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as Application
    val vm: FoldersViewModel =
        viewModel(
            key = "folders/$pkg",
            factory =
                viewModelFactory {
                    initializer { FoldersViewModel(app, container.rules, container.packages, container.root, pkg) }
                },
        )
    val ui by vm.ui.collectAsStateWithLifecycle()
    val snackbar = LocalIsolaSnackbar.current
    LaunchedEffect(vm, snackbar) { vm.notices.collect { snackbar?.show(SnackbarMessage(it)) } }
    BackHandler(enabled = ui.tab == FoldersTab.CHOOSE && ui.dir.isNotEmpty()) { vm.onUp() }
    FoldersContent(
        ui,
        FoldersActions(
            onBack = onBack,
            onTab = vm::onTab,
            onOpen = vm::onOpen,
            onToggleFolder = vm::onToggleFolder,
            onToggleTemplate = vm::onToggleTemplate,
            onRetry = vm::onRetry,
            onCheck = vm::check,
            onAdd = vm::onAdd,
            onRename = vm::onRename,
            onRemove = vm::onRemove,
            onTidy = vm::onTidy,
            onReload = vm::reload,
            onStart = vm::startBackend,
        ),
    )
}

/** What S3–S4 can do. [onAdd] and [onRename] return false when the path was refused. */
data class FoldersActions(
    val onBack: () -> Unit = {},
    val onTab: (FoldersTab) -> Unit = {},
    val onOpen: (String) -> Unit = {},
    val onToggleFolder: (String) -> Unit = {},
    val onToggleTemplate: (String) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onCheck: (String, String?) -> PathCheck = { input, _ -> PathCheck.Ok(input) },
    val onAdd: (String) -> Boolean = { true },
    val onRename: (String, String) -> Boolean = { _, _ -> true },
    val onRemove: (String) -> Unit = {},
    val onTidy: () -> Unit = {},
    val onReload: () -> Unit = {},
    val onStart: () -> Unit = {},
    val onOpenServer: (() -> Unit)? = null,
)

/** The add or rename sheet: null when closed, else the folder being renamed ("" adds). */
private class SheetState {
    var editing: String? by mutableStateOf(null)
}

/** S3–S4 from a [FoldersUi]: stateless apart from the path sheet, so the Compose tests drive it. */
@Composable
fun FoldersContent(
    ui: FoldersUi,
    actions: FoldersActions,
) {
    val sheet = remember { SheetState() }
    Scaffold(
        containerColor = IsolaTheme.colors.page,
        topBar = {
            PageTopBar(
                ui.status.pill,
                ui.status.engine,
                actions.onBack,
                actions.onOpenServer,
                stringResource(R.string.folders_title),
            )
        },
    ) { padding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(IsolaLayout.GroupGap),
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = IsolaLayout.Gutter)
                    .padding(bottom = IsolaLayout.GroupGap)
                    .widthIn(max = IsolaLayout.MaxContentWidth),
        ) {
            PillTabs(ui.tab, actions.onTab)
            val banners =
                pageBanners(ui.status, actions.onReload, actions.onStart)
            if (banners.isNotEmpty() || ui.conflicts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(IsolaLayout.Tight)) {
                    // At most two banners at once (addendum F3): the conflicts banner takes the second place.
                    PageBannerStack(banners.take(if (ui.conflicts.isEmpty()) 2 else 1))
                    if (ui.conflicts.isNotEmpty()) ConflictsBanner(ui, actions.onTidy)
                }
            }
            when (ui.tab) {
                FoldersTab.CHOOSE -> ChooseTab(ui, actions, onEdit = { sheet.editing = it })
                FoldersTab.PREVIEW -> PreviewTab(ui, actions.onRetry)
            }
        }
    }
    val editing = sheet.editing
    if (editing != null) {
        val renaming = editing.takeIf { it.isNotEmpty() }
        FolderPathSheet(
            renaming = renaming,
            check = { actions.onCheck(it, renaming) },
            onSave = { input ->
                val saved = if (renaming == null) actions.onAdd(input) else actions.onRename(renaming, input)
                if (saved) sheet.editing = null
            },
            onDismiss = { sheet.editing = null },
        )
    }
}

/**
 * N6's banner: the number of overlapping or contradictory rules, the first one in one line,
 * and **Fix** when a tidy can resolve the folder ones. It sits under the page banners.
 */
@Composable
private fun ConflictsBanner(
    ui: FoldersUi,
    onTidy: () -> Unit,
) {
    val res = LocalResources.current
    val first = ui.conflicts.first()
    IsolaBanner(
        kind = BannerKind.Caution,
        title = pluralStringResource(R.plurals.conflict_title, ui.conflicts.size, ui.conflicts.size),
        subtitle = FolderText.conflict(res, first),
        action = if (ui.canTidy) BannerAction(stringResource(R.string.action_fix), onTidy) else null,
    )
}

@Composable
private fun ChooseTab(
    ui: FoldersUi,
    actions: FoldersActions,
    onEdit: (String) -> Unit,
) {
    if (ui.tiles.isNotEmpty()) {
        Column {
            GroupLabel(stringResource(R.string.quick_picks))
            QuickPicks(ui.tiles, actions.onToggleTemplate)
        }
    }
    Column {
        if (ui.dir.isEmpty()) GroupLabel(stringResource(R.string.real_storage)) else Crumbs(ui.crumbs, actions.onOpen)
        FolderLevel(ui.dir, ui.tree) { tree -> TreeGroup(tree, actions) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(IsolaLayout.Tight)) {
        if (ui.custom.isNotEmpty()) {
            Column {
                GroupLabel(stringResource(R.string.group_custom))
                CustomGroup(ui.custom, onRename = onEdit, onRemove = actions.onRemove)
            }
        }
        FilledTonalButton(
            onClick = { onEdit("") },
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = IsolaTheme.colors.field),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Icon(FolderIcons.Plus, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
            Text(stringResource(R.string.action_add_folder))
        }
    }
}

/**
 * A folder level moving in (addendum I2): deeper fades in with a 16 dp slide from the end,
 * up from the start. Under reduced motion the level swaps at once.
 */
@Composable
private fun FolderLevel(
    dir: String,
    tree: TreeUi,
    content: @Composable (TreeUi) -> Unit,
) {
    val reduced = IsolaTheme.reducedMotion
    val slide = with(LocalDensity.current) { 16.dp.roundToPx() }
    AnimatedContent(
        // Keyed by the folder, so the level going out keeps drawing its own rows.
        targetState = dir to tree,
        contentKey = { it.first },
        transitionSpec = {
            if (reduced) {
                ContentTransform(EnterTransition.None, ExitTransition.None)
            } else {
                val deeper = targetState.first.length > initialState.first.length
                (
                    fadeIn(IsolaMotion.enter()) +
                        slideInHorizontally(IsolaMotion.enter()) { if (deeper) slide else -slide }
                ).togetherWith(fadeOut(IsolaMotion.exit()))
            }
        },
        label = "folder-level",
    ) { (_, shown) -> content(shown) }
}

@Composable
private fun PreviewTab(
    ui: FoldersUi,
    onRetry: () -> Unit,
) {
    when (val p = ui.preview) {
        PreviewUi.Loading -> {
            Column {
                GroupLabel(stringResource(R.string.preview_sees, ui.appLabel))
                SkeletonGroup()
            }
        }

        PreviewUi.Failed -> {
            Column {
                GroupLabel(stringResource(R.string.preview_sees, ui.appLabel))
                FailedGroup(onRetry)
            }
        }

        is PreviewUi.Ready -> {
            Column {
                GroupLabel(stringResource(R.string.preview_sees, ui.appLabel))
                PreviewGroup(p.preview.entries)
            }
            val hidden = p.preview.hidden
            if (hidden.isNotEmpty()) {
                Column {
                    GroupLabel(pluralStringResource(R.plurals.preview_hidden, hidden.size, hidden.size))
                    Text(
                        hidden.joinToString(stringResource(R.string.list_join)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = IsolaLayout.Gutter),
                    )
                }
            }
        }
    }
}
