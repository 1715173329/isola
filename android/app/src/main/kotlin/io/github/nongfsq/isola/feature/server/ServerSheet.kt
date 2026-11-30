package io.github.nongfsq.isola.feature.server

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.sirm.ServerFacts
import io.github.nongfsq.isola.data.AppContainer
import io.github.nongfsq.isola.feature.backup.BackupsSection
import io.github.nongfsq.isola.feature.backup.BackupsUi
import io.github.nongfsq.isola.feature.settings.LicencesRow
import io.github.nongfsq.isola.feature.settings.SettingsRows
import io.github.nongfsq.isola.ui.components.GroupCard
import io.github.nongfsq.isola.ui.components.GroupLabel
import io.github.nongfsq.isola.ui.components.IsolaIcons
import io.github.nongfsq.isola.ui.components.IsolaLayout
import io.github.nongfsq.isola.ui.components.PillState
import io.github.nongfsq.isola.ui.components.StatusPill
import io.github.nongfsq.isola.ui.theme.IsolaShapes
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/**
 * Opens S7 from anywhere below [ServerSheetHost]: the S1 server icon and pill, a banner's
 * **Details**, the pill on other screens. Null outside the host (previews and tests).
 */
val LocalOpenServer = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * Holds S7 for the whole app (addendum F4: a sheet, not a route), above the navigation host,
 * so every screen opens the same sheet through [LocalOpenServer].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerSheetHost(
    container: AppContainer,
    onOpenLicences: () -> Unit = {},
    content: @Composable () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    CompositionLocalProvider(LocalOpenServer provides { open = true }) { content() }
    if (!open) return
    val app = LocalContext.current.applicationContext as Application
    val vm: ServerViewModel =
        viewModel(
            factory =
                viewModelFactory {
                    initializer {
                        ServerViewModel(
                            app,
                            container.rules,
                            container.packages,
                            container.root,
                            container.root,
                            container.root,
                        )
                    }
                },
        )
    LaunchedEffect(vm) { vm.load() }
    val ui by vm.ui.collectAsStateWithLifecycle()
    ModalBottomSheet(
        onDismissRequest = {
            open = false
            vm.closed()
        },
        containerColor = IsolaTheme.colors.page,
    ) {
        ServerSheetContent(
            ui,
            ServerActions(
                onAction = vm::runAction,
                onRestore = vm::restore,
                onCopyDiagnostics = vm::copyDiagnostics,
                onOpenLicences = {
                    open = false
                    vm.closed()
                    onOpenLicences()
                },
            ),
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding(),
            settings = { SettingsRows(ui.notify, ui.notifyBusy, vm::setNotify) },
        )
    }
}

/** What S7 shows (addendum G7). Built by [ServerViewModel]; the Compose tests build it directly. */
data class ServerUi(
    val engine: Boolean,
    val pill: PillState?,
    /** The status card; null until the backend is known. */
    val facts: ServerFacts?,
    /** A change, restore or restart is applying: the button and Restore are disabled. */
    val applying: Boolean,
    val backups: BackupsUi,
    /** The last text Copy diagnostics put on the clipboard, shown as it was copied (N7). */
    val copied: String? = null,
    val collecting: Boolean = false,
    /** "Ask about new apps" (NA3.d): the module's notify setting; null until read. */
    val notify: Boolean? = null,
    val notifyBusy: Boolean = false,
)

data class ServerActions(
    val onAction: () -> Unit = {},
    val onRestore: (String) -> Unit = {},
    val onCopyDiagnostics: () -> Unit = {},
    /** G7 item 6; null leaves the Licences row out. */
    val onOpenLicences: (() -> Unit)? = null,
)

/**
 * S7's content in addendum G7's order: title and pill, the status card, protections, the
 * [settings] group (NA3.d's `SettingsRows`), backups, Copy diagnostics, then Licences.
 */
@Composable
fun ServerSheetContent(
    ui: ServerUi,
    actions: ServerActions,
    modifier: Modifier = Modifier,
    settings: @Composable () -> Unit = {},
) {
    val name = stringResource(if (ui.engine) R.string.backend_engine else R.string.backend_server)
    Column(
        verticalArrangement = Arrangement.spacedBy(IsolaLayout.GroupGap),
        modifier =
            modifier
                .fillMaxWidth()
                .padding(
                    horizontal = IsolaLayout.Gutter,
                ).padding(bottom = IsolaLayout.GroupGap),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.heightIn(min = 48.dp).padding(start = 4.dp),
        ) {
            Text(
                name,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            ui.pill?.let { StatusPill(it, name, onClick = null) }
        }
        ui.facts?.let { facts ->
            StatusCard(facts, ui.applying, actions.onAction)
            Column {
                GroupLabel(stringResource(R.string.label_protections))
                GroupCard {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = {
                            Icon(
                                IsolaIcons.Check,
                                null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        },
                        supportingContent = { Text(facts.protections) },
                    ) { Text(stringResource(R.string.protections_always_on)) }
                }
            }
        }
        settings()
        BackupsSection(ui.backups, enabled = !ui.applying, onRestore = actions.onRestore)
        Diagnostics(ui, actions.onCopyDiagnostics)
        actions.onOpenLicences?.let { LicencesRow(it) }
    }
}

@Composable
private fun StatusCard(
    facts: ServerFacts,
    applying: Boolean,
    onAction: () -> Unit,
) {
    GroupCard {
        Column(
            Modifier.padding(horizontal = IsolaLayout.Gutter, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            facts.rows.forEach { (key, value) ->
                Row {
                    Text(
                        key,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.width(KeyWidth),
                    )
                    Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
            }
            facts.hint?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = IsolaTheme.colors.caution) }
            FilledTonalButton(
                onClick = onAction,
                enabled = !applying && !facts.actionBlocked,
                shape = IsolaShapes.Full,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = IsolaTheme.colors.field),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 4.dp),
            ) {
                Icon(IsolaIcons.Restart, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(facts.action.label)
            }
        }
    }
}

@Composable
private fun Diagnostics(
    ui: ServerUi,
    onCopy: () -> Unit,
) {
    Column {
        Box(Modifier.fillMaxWidth()) {
            TextButton(onClick = onCopy, enabled = !ui.collecting, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_copy_diagnostics))
            }
        }
        val copied = ui.copied ?: return
        Spacer(Modifier.size(IsolaLayout.Tight))
        GroupLabel(stringResource(R.string.label_copied))
        GroupCard {
            SelectionContainer {
                Text(
                    copied,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.padding(horizontal = IsolaLayout.Gutter, vertical = 12.dp),
                )
            }
        }
    }
}

/** Addendum E1: the key column of S7's key/value rows. */
private val KeyWidth = 112.dp
