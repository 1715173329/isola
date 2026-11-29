package io.github.nongfsq.isola.feature.folders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.access.PathCheck
import io.github.nongfsq.isola.ui.components.IsolaLayout
import io.github.nongfsq.isola.ui.theme.CodeTextStyle
import io.github.nongfsq.isola.ui.theme.IsolaShapes
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/**
 * Add or rename a listed folder by its path (addendum F4 sheet rules): one `field`-coloured
 * field with no underline, one hint line that checks the path as it is typed (N6), and equal
 * Cancel and Save. Save is disabled while the path would be refused.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderPathSheet(
    renaming: String?,
    check: (String) -> PathCheck,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val res = LocalResources.current
    var text by rememberSaveable { mutableStateOf(renaming.orEmpty()) }
    val result = remember(text) { check(text) }
    val ok = result is PathCheck.Ok && result.path != renaming
    val hint = FolderText.check(res, result)
    val isola = IsolaTheme.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden),
        containerColor = isola.page,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier =
                Modifier
                    .padding(horizontal = IsolaLayout.Gutter)
                    .padding(bottom = IsolaLayout.GroupGap)
                    .navigationBarsPadding()
                    .imePadding(),
        ) {
            Text(
                stringResource(if (renaming == null) R.string.sheet_add_title else R.string.sheet_rename_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 4.dp),
            )
            PathField(text) { text = it }
            if (hint != null) HintLine(hint, warns = result is PathCheck.Refused)
            PairedButtons(saveEnabled = ok, onCancel = onDismiss, onSave = { onSave(text) })
        }
    }
}

/** The one hint line under the field: `caution` when it says why the path can't be saved. */
@Composable
private fun HintLine(
    text: String,
    warns: Boolean,
) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (warns) IsolaTheme.colors.caution else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** Cancel (tonal) and Save (filled), equal widths (design "Equal widths"). */
@Composable
private fun PairedButtons(
    saveEnabled: Boolean,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        FilledTonalButton(
            onClick = onCancel,
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = IsolaTheme.colors.field),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.action_cancel)) }
        Button(
            onClick = onSave,
            enabled = saveEnabled,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.action_save)) }
    }
}

/** The path field: `field`-coloured, no underline (no divider lines, addendum A), code style. */
@Composable
private fun PathField(
    value: String,
    onChange: (String) -> Unit,
) {
    TextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(R.string.field_folder)) },
        placeholder = { Text(stringResource(R.string.field_folder_hint), style = CodeTextStyle) },
        textStyle = CodeTextStyle,
        singleLine = true,
        shape = IsolaShapes.Note,
        keyboardOptions =
            KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done,
            ),
        colors =
            TextFieldDefaults.colors(
                focusedContainerColor = IsolaTheme.colors.field,
                unfocusedContainerColor = IsolaTheme.colors.field,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    )
}
