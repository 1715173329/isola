package io.github.nongfsq.isola.feature.app

import android.app.Application
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.access.FilterNote
import io.github.nongfsq.isola.core.access.ProviderMode
import io.github.nongfsq.isola.core.access.ProvidersSupport
import io.github.nongfsq.isola.core.apps.StorageKind
import io.github.nongfsq.isola.data.AppContainer
import io.github.nongfsq.isola.feature.folders.FolderIcons
import io.github.nongfsq.isola.ui.components.AppIcon
import io.github.nongfsq.isola.ui.components.BannerKind
import io.github.nongfsq.isola.ui.components.GroupCard
import io.github.nongfsq.isola.ui.components.GroupLabel
import io.github.nongfsq.isola.ui.components.IsolaIcons
import io.github.nongfsq.isola.ui.components.IsolaLayout
import io.github.nongfsq.isola.ui.components.IsolationSwitch
import io.github.nongfsq.isola.ui.components.IsolationSwitchSize
import io.github.nongfsq.isola.ui.components.PillState
import io.github.nongfsq.isola.ui.components.StatusPill
import io.github.nongfsq.isola.ui.englishPlural
import io.github.nongfsq.isola.ui.theme.CodeTextStyle
import io.github.nongfsq.isola.ui.theme.IsolaMotion
import io.github.nongfsq.isola.ui.theme.IsolaShapes
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/** S2, wired to the app's shared objects. */
@Composable
fun AppPageScreen(
    container: AppContainer,
    pkg: String,
    nav: AppPageNav,
    mounts: MountCheck? = null,
) {
    val app = LocalContext.current.applicationContext as Application
    val vm: AppPageViewModel =
        viewModel(
            key = "app/$pkg",
            factory =
                viewModelFactory {
                    initializer {
                        AppPageViewModel(
                            app,
                            container.rules,
                            container.packages,
                            container.root,
                            pkg,
                            mounts,
                            isolateOnOpen = { container.requests.takeIsolate(pkg) },
                        )
                    }
                },
        )
    val ui by vm.ui.collectAsStateWithLifecycle()
    AppPageContent(
        ui,
        AppPageActions(
            onBack = nav.onBack,
            onToggle = vm::onToggle,
            onOpenFolders = nav.onOpenFolders,
            onOpenExports = nav.onOpenExports,
            onProviders = vm::onProviders,
            onReload = vm::reload,
            onStart = vm::startBackend,
        ),
    )
}

/** Where S2 leads. A null [onOpenExports] shows the Exports row without opening anything (S5 is NA3.c's). */
data class AppPageNav(
    val onBack: () -> Unit,
    val onOpenFolders: () -> Unit,
    val onOpenExports: (() -> Unit)?,
)

/** What S2 can do. A null [onOpenExports] shows the Exports row without opening anything (S5 is NA3.c's). */
data class AppPageActions(
    val onBack: () -> Unit = {},
    val onToggle: (Boolean) -> Unit = {},
    val onOpenFolders: () -> Unit = {},
    val onOpenExports: (() -> Unit)? = null,
    val onProviders: (ProviderMode) -> Unit = {},
    val onReload: () -> Unit = {},
    val onStart: () -> Unit = {},
    val onOpenServer: (() -> Unit)? = null,
)

/** S2 from an [AppPageUi]: stateless apart from the providers sheet, so the Compose tests drive it. */
@Composable
fun AppPageContent(
    ui: AppPageUi,
    actions: AppPageActions,
) {
    var sheet by remember { mutableStateOf(false) }
    Scaffold(
        containerColor = IsolaTheme.colors.page,
        topBar = { PageTopBar(ui.status.pill, ui.status.engine, actions.onBack, actions.onOpenServer) },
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
            Header(ui)
            val banners =
                pageBanners(ui.status, actions.onReload, actions.onStart) +
                    ui.warnings.map { w ->
                        when (w) {
                            PageWarning.NO_PERMISSION -> PageBanner(BannerKind.Caution, R.string.warn_no_permission)
                            PageWarning.CORE_SYSTEM_APP -> PageBanner(BannerKind.Caution, R.string.warn_core)
                        }
                    }
            PageBannerStack(banners)
            IsolationCard(ui, actions.onToggle)
            if (ui.installed && ui.isolated) {
                AccessGroup(ui, actions, onProviders = { sheet = true })
            }
        }
    }
    if (sheet) {
        ProvidersSheet(
            current = ui.providers,
            engine = ui.providersSupport == ProvidersSupport.ENGINE,
            onPick = { mode ->
                sheet = false
                actions.onProviders(mode)
            },
            onDismiss = { sheet = false },
        )
    }
}

/** The top bar of S2 and S3: back, an optional title, and the pill when it shows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageTopBar(
    pill: PillState?,
    engine: Boolean,
    onBack: () -> Unit,
    onOpenServer: (() -> Unit)?,
    title: String? = null,
) {
    val page = IsolaTheme.colors.page
    TopAppBar(
        title = { if (title != null) Text(title) },
        navigationIcon = {
            IconButton(
                onClick = onBack,
            ) { Icon(IsolaIcons.Back, contentDescription = stringResource(R.string.cd_back)) }
        },
        actions = {
            if (pill != null) {
                val backend = stringResource(if (engine) R.string.backend_engine else R.string.backend_server)
                StatusPill(pill, backend, onClick = onOpenServer, modifier = Modifier.padding(end = 12.dp))
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = page, scrolledContainerColor = page),
    )
}

@Composable
private fun Header(ui: AppPageUi) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(ui.pkg, ui.name, installed = ui.installed, large = true)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(ui.name, style = MaterialTheme.typography.titleLarge, maxLines = 2)
            Text(ui.pkg, style = CodeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val permission = ui.permission
            if (permission != null) PermissionTag(permission, ui.targetSdk)
        }
    }
}

/** "Read & write · API 35" (addendum F: a tag-styled label, not a chip; it isn't interactive). */
@Composable
private fun PermissionTag(
    kind: StorageKind,
    sdk: Int,
) {
    val word =
        when (kind) {
            StorageKind.ALL -> R.string.perm_all
            StorageKind.READ_WRITE -> R.string.perm_rw
            StorageKind.READ -> R.string.perm_read
            StorageKind.MEDIA -> R.string.perm_media
            StorageKind.NONE -> R.string.perm_none
        }
    Surface(shape = IsolaShapes.Small, color = IsolaTheme.colors.field) {
        Text(
            stringResource(R.string.perm_label, stringResource(word), sdk),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/** The isolation card (addendum G2): `group` when off, `primaryContainer` when on; the large switch. */
@Composable
private fun IsolationCard(
    ui: AppPageUi,
    onToggle: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val on = ui.isolated
    val fill by animateColorAsState(
        if (on) colors.primaryContainer else IsolaTheme.colors.group,
        IsolaMotion.effectFor(IsolaTheme.reducedMotion),
        label = "card",
    )
    val secondary = if (on) colors.onPrimaryContainer else colors.onSurfaceVariant
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = fill,
        contentColor = if (on) colors.onPrimaryContainer else colors.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    stringResource(if (on) R.string.page_isolated else R.string.page_not_isolated),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).padding(top = 10.dp),
                )
                IsolationSwitch(
                    checked = on,
                    onCheckedChange = onToggle,
                    label = stringResource(R.string.isolate_cd, ui.ruleLabel),
                    size = IsolationSwitchSize.Page,
                )
            }
            val lines =
                buildList {
                    if (ui.members.isNotEmpty()) {
                        add(
                            stringResource(
                                R.string.page_covers,
                                ui.members.joinToString(stringResource(R.string.page_covers_join)),
                            ),
                        )
                    }
                    liveText(ui.live)?.let(::add)
                    if (!ui.installed) add(stringResource(R.string.page_not_installed))
                }
            for (line in lines) {
                Text(
                    line,
                    style = MaterialTheme.typography.bodyMedium,
                    color = secondary,
                    modifier = Modifier.padding(end = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}

@Composable
private fun liveText(live: LiveLine?): String? =
    when (live) {
        null -> null
        LiveLine.Checking -> stringResource(R.string.live_checking)
        LiveLine.Failed -> stringResource(R.string.live_failed)
        LiveLine.NextStart -> stringResource(R.string.live_next_start)
        is LiveLine.Active -> englishPlural(R.plurals.live_active, live.processes, live.processes)
        LiveLine.Unisolated -> stringResource(R.string.live_unisolated)
    }

/** *Access*: Shared folders, Exports, System providers, each one line plus its value (addendum G2). */
@Composable
private fun AccessGroup(
    ui: AppPageUi,
    actions: AppPageActions,
    onProviders: () -> Unit,
) {
    Column {
        GroupLabel(stringResource(R.string.group_access))
        GroupCard {
            AccessRow(
                FolderIcons.Eye,
                stringResource(R.string.access_folders),
                ui.sees.ifEmpty { stringResource(R.string.access_none) },
                actions.onOpenFolders,
                accent = true,
            )
            val exports =
                when (ui.exports.size) {
                    0 -> stringResource(R.string.access_none)
                    1 -> stringResource(R.string.exports_one, ui.exports[0])
                    else -> englishPlural(R.plurals.exports_many, ui.exports.size, ui.exports.size)
                }
            AccessRow(FolderIcons.Export, stringResource(R.string.access_exports), exports, actions.onOpenExports)
            val providers =
                if (ui.providersSupport == ProvidersSupport.NOT_AVAILABLE) {
                    stringResource(R.string.prov_not_available)
                } else {
                    val mode = stringResource(AppPageViewModel.providerTitle(ui.providers))
                    filterNote(ui.providersNote)?.let { stringResource(R.string.access_value_note, mode, it) } ?: mode
                }
            val open = onProviders.takeIf { ui.providersSupport != ProvidersSupport.NOT_AVAILABLE }
            AccessRow(FolderIcons.Layers, stringResource(R.string.access_providers), providers, open)
        }
    }
}

/** The engine's filter note after the providers value (CONTROL-API §3a); null when it applies. */
@Composable
private fun filterNote(note: FilterNote): String? =
    when (note) {
        FilterNote.NONE -> null
        FilterNote.NEXT_START -> stringResource(R.string.filter_next_start)
        FilterNote.FAILED -> stringResource(R.string.filter_failed)
        FilterNote.KILL_SWITCH -> stringResource(R.string.filter_kill_switch)
        FilterNote.CRASH_LOOP -> stringResource(R.string.filter_crash_loop)
        FilterNote.DENYLIST -> stringResource(R.string.filter_denylist)
        FilterNote.UNKNOWN -> stringResource(R.string.filter_unknown)
    }
