package io.github.nongfsq.isola.feature.folders

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.access.PreviewEntry
import io.github.nongfsq.isola.core.access.PreviewTag
import io.github.nongfsq.isola.core.rules.FolderState
import io.github.nongfsq.isola.feature.app.IconWell
import io.github.nongfsq.isola.ui.components.GroupCard
import io.github.nongfsq.isola.ui.components.IsolaIcons
import io.github.nongfsq.isola.ui.components.IsolaLayout
import io.github.nongfsq.isola.ui.englishResources
import io.github.nongfsq.isola.ui.theme.CodeTextStyle
import io.github.nongfsq.isola.ui.theme.IsolaShapes
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/**
 * A folder row (design "Folder rows"): the whole row shows or hides the folder; the leading
 * icon is the state; the chevron, its own target, opens the subfolders.
 */
@Composable
internal fun FolderRow(
    row: FolderRowUi,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
) {
    val res = englishResources()
    val colors = MaterialTheme.colorScheme
    val isola = IsolaTheme.colors
    val reason = FolderText.reason(res, row.path, row.state)
    val spoken = FolderText.spoken(res, row.name, row.path, row.state)
    val locked = row.state == FolderState.Locked
    ListItem(
        supportingContent = reason?.let { { Text(it, maxLines = 1) } },
        leadingContent = {
            when (row.state) {
                FolderState.Visible -> {
                    IconWell(FolderIcons.Eye, colors.primary, colors.onPrimary)
                }

                is FolderState.ViaTemplate, is FolderState.Inherited -> {
                    IconWell(FolderIcons.Eye, colors.primaryContainer, colors.onPrimaryContainer)
                }

                FolderState.Locked -> {
                    IconWell(FolderIcons.Lock, isola.field, colors.outline)
                }

                is FolderState.Partial, FolderState.Hidden -> {
                    IconWell(FolderIcons.EyeOff, isola.field, colors.onSurfaceVariant)
                }
            }
        },
        trailingContent = {
            if (row.hasChildren && !locked) {
                IconButton(onClick = onOpen) {
                    Icon(IsolaIcons.Chevron, contentDescription = stringResource(R.string.cd_open_folder, row.name))
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier =
            Modifier
                .heightIn(min = IsolaLayout.RowMinHeight)
                .clickable(onClick = onToggle)
                .semantics {
                    contentDescription = spoken
                    stateDescription = spoken
                },
    ) { Text(row.name, maxLines = 2) }
}

/** The listed custom folders, each with rename (the row) and remove; a conflict shows as its subtitle (N6). */
@Composable
fun CustomGroup(
    rows: List<CustomRowUi>,
    onRename: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    val res = LocalResources.current
    val isola = IsolaTheme.colors
    GroupCard {
        for (row in rows) {
            val rename = stringResource(R.string.cd_rename_folder, row.path)
            ListItem(
                supportingContent =
                    row.conflict?.let { c ->
                        { Text(FolderText.conflict(res, c), color = isola.caution) }
                    },
                trailingContent = {
                    IconButton(onClick = { onRemove(row.path) }) {
                        Icon(
                            FolderIcons.Trash,
                            contentDescription = stringResource(R.string.cd_remove_folder, row.path),
                        )
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.heightIn(min = 56.dp).clickable(onClickLabel = rename) { onRename(row.path) },
            ) { Text(row.path, style = CodeTextStyle) }
        }
    }
}

/** S4's rows: each top-level folder with its fixed-width tag. */
@Composable
fun PreviewGroup(entries: List<PreviewEntry>) {
    if (entries.isEmpty()) {
        MessageGroup(stringResource(R.string.preview_nothing))
        return
    }
    val colors = MaterialTheme.colorScheme
    val isola = IsolaTheme.colors
    GroupCard {
        for (e in entries) {
            val (well, onWell) =
                when (e.tag) {
                    PreviewTag.REAL -> colors.primary to colors.onPrimary
                    PreviewTag.MIXED -> colors.primaryContainer to colors.onPrimaryContainer
                    PreviewTag.PRIVATE -> isola.field to colors.onSurfaceVariant
                }
            ListItem(
                supportingContent =
                    e.realInside.takeIf { it.isNotEmpty() }?.let { inside ->
                        {
                            Text(
                                stringResource(
                                    R.string.preview_real_inside,
                                    inside.joinToString(stringResource(R.string.list_join)),
                                ),
                            )
                        }
                    },
                leadingContent = { IconWell(FolderIcons.Folder, well, onWell) },
                trailingContent = { StateTag(e.tag) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.heightIn(min = IsolaLayout.RowMinHeight),
            ) { Text(e.name) }
        }
    }
}

/** Real, Private, Mixed: one fixed width for all three (design "Equal widths"). */
@Composable
fun StateTag(tag: PreviewTag) {
    val colors = MaterialTheme.colorScheme
    val isola = IsolaTheme.colors
    val (fill, text, label) =
        when (tag) {
            PreviewTag.REAL -> Triple(colors.primary, colors.onPrimary, R.string.tag_real)
            PreviewTag.MIXED -> Triple(colors.primaryContainer, colors.onPrimaryContainer, R.string.tag_mixed)
            PreviewTag.PRIVATE -> Triple(isola.field, colors.onSurfaceVariant, R.string.tag_private)
        }
    Surface(shape = IsolaShapes.Small, color = fill, contentColor = text, modifier = Modifier.widthIn(min = 68.dp)) {
        Text(
            stringResource(label),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
