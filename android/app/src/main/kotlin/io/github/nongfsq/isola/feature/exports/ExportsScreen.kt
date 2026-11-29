package io.github.nongfsq.isola.feature.exports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.apps.AppList
import io.github.nongfsq.isola.core.rules.ExportEditor
import io.github.nongfsq.isola.core.rules.ExportRule
import io.github.nongfsq.isola.core.rules.Exports
import io.github.nongfsq.isola.core.sirm.BackendCondition
import io.github.nongfsq.isola.data.AppContainer
import io.github.nongfsq.isola.data.RuleEdit
import io.github.nongfsq.isola.data.RulesController
import io.github.nongfsq.isola.feature.server.LocalOpenServer
import io.github.nongfsq.isola.ui.components.BannerAction
import io.github.nongfsq.isola.ui.components.BannerKind
import io.github.nongfsq.isola.ui.components.GroupCard
import io.github.nongfsq.isola.ui.components.GroupLabel
import io.github.nongfsq.isola.ui.components.IsolaBanner
import io.github.nongfsq.isola.ui.components.IsolaIcons
import io.github.nongfsq.isola.ui.components.IsolaLayout
import io.github.nongfsq.isola.ui.components.PillState
import io.github.nongfsq.isola.ui.components.StatusPill
import io.github.nongfsq.isola.ui.theme.IsolaShapes
import io.github.nongfsq.isola.ui.theme.IsolaTheme
import java.util.UUID

/** The S5 edits, each one [RuleEdit] through [RulesController] (2.1 messages). */
object ExportEdits {
    fun setEnabled(
        rule: ExportRule,
        on: Boolean,
        message: String,
    ): RuleEdit = RuleEdit(setOf(rule.name), message) { Exports.withEnabled(it, rule.id, on) }

    fun remove(
        rule: ExportRule,
        message: String,
    ): RuleEdit = RuleEdit(setOf(rule.name), message) { Exports.without(it, rule.id) }

    fun add(
        name: String,
        from: String,
        to: String,
        message: String,
        id: String = UUID.randomUUID().toString(),
    ): RuleEdit = RuleEdit(setOf(name), message) { Exports.withNew(it, name, from, to, id) }
}

/** S5 for [pkg], wired to the app's shared objects. [folders] feeds S6's pickers. */
@Composable
fun ExportsScreen(
    container: AppContainer,
    pkg: String,
    onBack: () -> Unit,
    folders: FolderSource = FolderSource.None,
) {
    val res = LocalResources.current
    val state by container.rules.state.collectAsStateWithLifecycle()
    val apps by container.packages.apps.collectAsStateWithLifecycle()
    val app = apps.orEmpty().firstOrNull { it.pkg == pkg }
    val name = app?.ruleName ?: pkg
    val label = AppList.ruleLabel(name, apps.orEmpty())
    val members =
        apps
            .orEmpty()
            .filter { it.ruleName == name }
            .map { it.pkg }
            .ifEmpty { listOf(pkg) }
    val file = state.file
    var editing by remember { mutableStateOf(false) }
    val ui =
        ExportsUi(
            rules = file?.let { Exports.of(it, name) }.orEmpty(),
            pill = state.pill,
            engine = state.engineBackend,
            exportsPaused = state.engineBackend && state.backend?.condition == BackendCondition.STOPPED,
        )
    val rules = container.rules
    ExportsContent(
        ui,
        ExportsActions(
            onBack = onBack,
            onToggle = { r, on ->
                rules.edit(
                    ExportEdits.setEnabled(
                        r,
                        on,
                        res.getString(if (on) R.string.msg_export_on else R.string.msg_export_off, r.source),
                    ),
                )
            },
            onDelete = { r -> rules.edit(ExportEdits.remove(r, res.getString(R.string.msg_export_removed, r.source))) },
            onNew = { editing = true },
            onStart = { rules.restartBackend() },
            onOpenServer = LocalOpenServer.current,
        ),
    )
    if (editing && file != null) {
        ExportEditorSheet(
            EditorInput(file, name, label, ExportEditor.privateRoots(file, name, members), folders),
            onDismiss = { editing = false },
            onSave = { from, to ->
                editing = false
                rules.edit(ExportEdits.add(name, from, to, res.getString(R.string.msg_export_added, from)))
            },
        )
    }
}

data class ExportsUi(
    val rules: List<ExportRule>,
    val pill: PillState? = null,
    val engine: Boolean = false,
    /** The engine is stopped: its banner says exports are paused (addendum G5). */
    val exportsPaused: Boolean = false,
)

data class ExportsActions(
    val onBack: () -> Unit = {},
    val onToggle: (ExportRule, Boolean) -> Unit = { _, _ -> },
    val onDelete: (ExportRule) -> Unit = {},
    val onNew: () -> Unit = {},
    val onStart: () -> Unit = {},
    val onOpenServer: (() -> Unit)? = null,
)

/** S5 from an [ExportsUi] (addendum G5): stateless, so the Compose tests drive it. */
@Composable
fun ExportsContent(
    ui: ExportsUi,
    actions: ExportsActions,
) {
    Scaffold(
        containerColor = IsolaTheme.colors.page,
        topBar = { ExportsTopBar(ui, actions) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                verticalArrangement = Arrangement.spacedBy(IsolaLayout.Tight),
                modifier =
                    Modifier
                        .widthIn(max = IsolaLayout.MaxContentWidth)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = IsolaLayout.Gutter)
                        .padding(bottom = IsolaLayout.GroupGap),
            ) { ExportsBody(ui, actions) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExportsTopBar(
    ui: ExportsUi,
    actions: ExportsActions,
) {
    val page = IsolaTheme.colors.page
    TopAppBar(
        title = { Text(stringResource(R.string.exports_title)) },
        navigationIcon = {
            IconButton(onClick = actions.onBack) { Icon(IsolaIcons.Back, stringResource(R.string.cd_back)) }
        },
        actions = {
            ui.pill?.let {
                val backend = stringResource(if (ui.engine) R.string.backend_engine else R.string.backend_server)
                StatusPill(it, backend, onClick = actions.onOpenServer, modifier = Modifier.padding(end = 12.dp))
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = page, scrolledContainerColor = page),
    )
}

/** The explainer, the paused banner, the rules group (or "No exports yet."), then **New export**. */
@Composable
private fun ExportsBody(
    ui: ExportsUi,
    actions: ExportsActions,
) {
    Text(
        stringResource(R.string.exports_explainer),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = IsolaLayout.Gutter),
    )
    if (ui.exportsPaused) {
        IsolaBanner(
            kind = BannerKind.Caution,
            title = stringResource(R.string.banner_engine_stopped_title),
            subtitle = stringResource(R.string.banner_engine_stopped_sub),
            action = BannerAction(stringResource(R.string.action_start), actions.onStart),
        )
    }
    Spacer(Modifier.size(IsolaLayout.Tight))
    GroupLabel(stringResource(R.string.exports_label, ui.rules.size))
    if (ui.rules.isEmpty()) {
        Text(
            stringResource(R.string.exports_none),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = IsolaLayout.Gutter),
        )
    } else {
        GroupCard { ui.rules.forEach { ExportRow(it, actions) } }
    }
    Spacer(Modifier.size(IsolaLayout.Tight))
    FilledTonalButton(
        onClick = actions.onNew,
        shape = IsolaShapes.Full,
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = IsolaTheme.colors.field),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Icon(ExportIcons.Plus, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(8.dp))
        Text(stringResource(R.string.action_new_export))
    }
}

/** One rule (addendum E1 S5 row): From and To in code style, a stock switch, and delete. */
@Composable
private fun ExportRow(
    rule: ExportRule,
    actions: ExportsActions,
) {
    val mono = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(
                    min = IsolaLayout.RowMinHeight,
                ).padding(start = IsolaLayout.Gutter, end = 4.dp),
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(rule.source, style = mono)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    ExportIcons.Arrow,
                    null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.size(4.dp))
                Text(rule.target, style = mono, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.size(8.dp))
        val cd = stringResource(R.string.cd_export, rule.source)
        Switch(
            checked = rule.enabled,
            onCheckedChange = { actions.onToggle(rule, it) },
            colors = SwitchDefaults.colors(uncheckedBorderColor = Color.Transparent),
            modifier = Modifier.semantics { contentDescription = cd },
        )
        Spacer(Modifier.size(8.dp))
        IconButton(onClick = { actions.onDelete(rule) }) {
            Icon(ExportIcons.Trash, stringResource(R.string.cd_delete_export, rule.source))
        }
    }
}

/** The WebUI's line icons this screen needs, on the same 24 dp grid as `IsolaIcons`. */
internal object ExportIcons {
    val Plus: ImageVector by lazy { line("plus", "M12 5v14M5 12h14") }
    val Arrow: ImageVector by lazy { line("arrow", "M5 12h14M13 6l6 6-6 6") }
    val Trash: ImageVector by lazy { line("trash", "M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3") }
    val Folder: ImageVector by lazy {
        line("folder", "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z")
    }

    private const val VIEWPORT = 24f

    private fun line(
        name: String,
        path: String,
    ): ImageVector =
        ImageVector
            .Builder(name, 24.dp, 24.dp, VIEWPORT, VIEWPORT)
            .addPath(
                pathData = addPathNodes(path),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ).build()
}
