package io.github.nongfsq.isola.feature.exports

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.root.RootUnavailableException
import io.github.nongfsq.isola.core.rules.ExportEditor
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.ui.components.IsolaLayout
import io.github.nongfsq.isola.ui.theme.IsolaShapes
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/** Which picker is open under its field. */
private enum class Pick { FROM, TO }

/**
 * S6 (addendum F4, G6): From (private) and To (real) fields, each opening a folder list under
 * it; one hint line in `caution`; Cancel and Save, equal width. Save is disabled until both are
 * chosen and the source isn't exported yet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportEditorSheet(
    input: EditorInput,
    onDismiss: () -> Unit,
    onSave: (from: String, to: String) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = IsolaTheme.colors.page) {
        ExportEditorContent(input, onDismiss, onSave)
    }
}

/** The editor's content, without the sheet, for the Compose tests. */
@Composable
fun ExportEditorContent(
    input: EditorInput,
    onCancel: () -> Unit,
    onSave: (from: String, to: String) -> Unit,
) {
    var from by remember { mutableStateOf<String?>(null) }
    var to by remember { mutableStateOf<String?>(null) }
    var pick by remember { mutableStateOf<Pick?>(null) }
    Column(
        verticalArrangement = Arrangement.spacedBy(IsolaLayout.Tight),
        modifier =
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = IsolaLayout.Gutter)
                .padding(bottom = IsolaLayout.GroupGap)
                .navigationBarsPadding()
                .imePadding(),
    ) {
        Text(
            stringResource(R.string.action_new_export),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp).semantics { heading() },
        )
        Field(stringResource(R.string.export_from), from) { pick = if (pick == Pick.FROM) null else Pick.FROM }
        if (pick == Pick.FROM) {
            FolderList(from, load = { privateFolders(input.folders, input.roots) }) {
                from = it
                pick = null
            }
        }
        Field(stringResource(R.string.export_to), to) { pick = if (pick == Pick.TO) null else Pick.TO }
        if (pick == Pick.TO) {
            FolderList(to, load = {
                input.folders
                    .list("", 2)
                    ?.let(ExportEditor::pickable)
                    .orEmpty()
            }) {
                to = it
                pick = null
            }
        }
        HintLine(ExportEditor.hint(input.file, input.name, from, to), input.label)
        Buttons(ExportEditor.canSave(input.file, input.name, from, to), onCancel) {
            val f = from
            val t = to
            if (f != null && t != null) onSave(f, t)
        }
    }
}

@Composable
private fun HintLine(
    hint: ExportEditor.Hint?,
    label: String,
) {
    val text =
        when (hint) {
            is ExportEditor.Hint.Duplicate -> stringResource(R.string.export_hint_duplicate, hint.from)
            is ExportEditor.Hint.AlreadyVisible -> stringResource(R.string.export_hint_visible, label, hint.to)
            null -> return
        }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = IsolaTheme.colors.caution,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

/** Cancel (tonal) and Save (filled), equal width (design "Equal widths"). */
@Composable
private fun Buttons(
    canSave: Boolean,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        FilledTonalButton(
            onClick = onCancel,
            shape = IsolaShapes.Full,
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = IsolaTheme.colors.field),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.action_cancel)) }
        Button(
            onClick = onSave,
            enabled = canSave,
            shape = IsolaShapes.Full,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.action_save)) }
    }
}

/** The first of [roots] that exists, at depth 2, without `Android` (the 2.1 WebUI's `privDirsNow`). */
private suspend fun privateFolders(
    folders: FolderSource,
    roots: List<String>,
): List<String> {
    for (root in roots) {
        val listed = folders.list(root, 2) ?: continue
        return ExportEditor.pickable(listed)
    }
    return emptyList()
}

/** A `field`-coloured 56 dp field with a small label and the value or "Choose a folder" (addendum G6). */
@Composable
private fun Field(
    label: String,
    value: String?,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = IsolaShapes.Tile,
        color = IsolaTheme.colors.field,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(role = Role.Button, onClick = onClick),
    ) {
        Column(Modifier.padding(horizontal = IsolaLayout.Gutter, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Text(
                value ?: stringResource(R.string.export_choose),
                style =
                    MaterialTheme.typography.bodyLarge.copy(
                        fontFamily = if (value != null) FontFamily.Monospace else FontFamily.Default,
                    ),
                color = if (value != null) colors.onSurface else colors.onSurfaceVariant,
            )
        }
    }
}

/** The folder list under a field: "Loading…", "No folders.", or the folders, the chosen one filled. */
@Composable
private fun FolderList(
    selected: String?,
    load: suspend () -> List<String>,
    onPick: (String) -> Unit,
) {
    var items by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(Unit) {
        // A lost root process reads as no folders; the sheet stays usable and can be closed.
        items =
            try {
                load()
            } catch (_: RootUnavailableException) {
                emptyList()
            }
    }
    val list = items
    Surface(shape = IsolaShapes.Tile, color = IsolaTheme.colors.group, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 4.dp)) {
            when {
                list == null -> Message(stringResource(R.string.export_loading))
                list.isEmpty() -> Message(stringResource(R.string.export_no_folders))
                else -> list.forEach { FolderOption(it, it == selected, onPick) }
            }
        }
    }
}

@Composable
private fun FolderOption(
    path: String,
    on: Boolean,
    onPick: (String) -> Unit,
) {
    Surface(
        color = if (on) MaterialTheme.colorScheme.primaryContainer else IsolaTheme.colors.group,
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(path) },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = IsolaLayout.Gutter),
        ) {
            Icon(ExportIcons.Folder, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(12.dp))
            Text(path, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace))
        }
    }
}

@Composable
private fun Message(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = IsolaLayout.Gutter, vertical = 12.dp),
    )
}
