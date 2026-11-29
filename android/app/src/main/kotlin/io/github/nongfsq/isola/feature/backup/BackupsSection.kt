package io.github.nongfsq.isola.feature.backup

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.backup.BackupRow
import io.github.nongfsq.isola.ui.components.GroupCard
import io.github.nongfsq.isola.ui.components.GroupLabel
import io.github.nongfsq.isola.ui.components.IsolaIcons
import io.github.nongfsq.isola.ui.components.IsolaLayout
import java.text.DateFormat
import java.util.Date

/**
 * The *Backups* section of S7 (addendum F4): a group of rows, each with the time, the change
 * ("+ Reader") and a **Restore** text button, then the footer line. Restore asks nothing: the
 * current rules are backed up first, and the snackbar offers Undo. [enabled] is false while a
 * change applies.
 */
@Composable
fun BackupsSection(
    ui: BackupsUi,
    enabled: Boolean,
    onRestore: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        GroupLabel(stringResource(R.string.label_backups))
        GroupCard {
            when (ui) {
                BackupsUi.Loading -> {
                    Message(stringResource(R.string.backups_loading))
                }

                is BackupsUi.Rows -> {
                    if (ui.rows.isEmpty()) Message(stringResource(R.string.backups_none))
                    ui.rows.forEach { BackupRowItem(it, enabled, onRestore) }
                }
            }
        }
        Text(
            stringResource(R.string.backups_foot),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = IsolaLayout.Gutter, end = IsolaLayout.Gutter, top = IsolaLayout.Tight),
        )
    }
}

@Composable
private fun Message(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = IsolaLayout.Gutter, vertical = 16.dp),
    )
}

@Composable
private fun BackupRowItem(
    row: BackupRow,
    enabled: Boolean,
    onRestore: (String) -> Unit,
) {
    val time = remember(row.whenMillis) { formatTime(row.whenMillis) }
    val restoreLabel = stringResource(R.string.cd_restore_backup, time)
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.heightIn(min = 56.dp),
        leadingContent = { Icon(IsolaIcons.Restart, contentDescription = null, modifier = Modifier.size(20.dp)) },
        supportingContent = {
            Text(
                row.change ?: stringResource(R.string.backup_unreadable),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = {
            TextButton(
                onClick = { onRestore(row.path) },
                enabled = enabled,
                modifier = Modifier.semantics { contentDescription = restoreLabel },
            ) { Text(stringResource(R.string.action_restore)) }
        },
    ) { Text(time) }
}

/** "Nov 29, 14:05" in the device's locale, as the 2.1 WebUI's short date and time. */
private fun formatTime(millis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))
