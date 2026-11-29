package io.github.nongfsq.isola.feature.folders

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.ui.components.GroupCard
import io.github.nongfsq.isola.ui.components.IsolaIcons
import io.github.nongfsq.isola.ui.components.IsolaLayout
import io.github.nongfsq.isola.ui.components.SkeletonRow
import io.github.nongfsq.isola.ui.theme.IsolaMotion
import io.github.nongfsq.isola.ui.theme.IsolaShapes
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/**
 * Choose / Preview (addendum B7): a `field` track with a `group` fill sliding under the
 * selected tab. No borders, no underline, no check mark.
 */
@Composable
fun PillTabs(
    selected: FoldersTab,
    onSelect: (FoldersTab) -> Unit,
) {
    val tabs = listOf(FoldersTab.CHOOSE to R.string.tab_choose, FoldersTab.PREVIEW to R.string.tab_preview)
    Surface(
        shape = IsolaShapes.Full,
        color = IsolaTheme.colors.field,
        modifier = Modifier.fillMaxWidth().height(48.dp),
    ) {
        BoxWithConstraints(Modifier.padding(4.dp)) {
            val width = maxWidth / tabs.size
            val offset by animateDpAsState(
                width * tabs.indexOfFirst { it.first == selected },
                IsolaMotion.spatialFor(IsolaTheme.reducedMotion),
                label = "tab",
            )
            Surface(
                shape = IsolaShapes.Full,
                color = IsolaTheme.colors.group,
                modifier = Modifier.offset { IntOffset(offset.roundToPx(), 0) }.width(width).fillMaxHeight(),
            ) {}
            Row(Modifier.fillMaxWidth().fillMaxHeight()) {
                for ((tab, label) in tabs) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier =
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .selectable(selected = tab == selected, role = Role.Tab, onClick = { onSelect(tab) }),
                    ) { Text(stringResource(label), style = MaterialTheme.typography.labelLarge) }
                }
            }
        }
    }
}

/** The quick-pick tiles [B1], three to a row, equal widths; a picked tile is filled, with no check mark. */
@Composable
fun QuickPicks(
    tiles: List<TileUi>,
    onToggle: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in tiles.chunked(TILES_PER_ROW)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                for (t in row) {
                    Surface(
                        shape = IsolaShapes.Tile,
                        color = if (t.on) colors.primaryContainer else IsolaTheme.colors.field,
                        contentColor = if (t.on) colors.onPrimaryContainer else colors.onSurface,
                        modifier =
                            Modifier
                                .weight(1f)
                                .toggleable(value = t.on, role = Role.Checkbox, onValueChange = { onToggle(t.id) }),
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.heightIn(min = 80.dp).padding(14.dp),
                        ) {
                            Icon(tileIcon(t.id), contentDescription = null, modifier = Modifier.size(24.dp))
                            Text(t.title, style = MaterialTheme.typography.labelLarge, maxLines = 2)
                        }
                    }
                }
                // Keep the widths equal on a short last row.
                repeat(TILES_PER_ROW - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

private const val TILES_PER_ROW = 3

private fun tileIcon(id: String): ImageVector =
    when (id) {
        "BUILT_IN_PHOTOS" -> FolderIcons.Photo
        "BUILT_IN_MUSIC" -> FolderIcons.Music
        "BUILT_IN_DOWNLOADS" -> FolderIcons.Download
        else -> FolderIcons.Folder
    }

/** The crumbs: "Real storage" and each parent are buttons; the current folder is plain text. It scrolls to the end. */
@Composable
fun Crumbs(
    crumbs: List<String>,
    onOpen: (String) -> Unit,
) {
    val scroll = rememberScrollState()
    LaunchedEffect(crumbs) { scroll.scrollTo(scroll.maxValue) }
    val label = stringResource(R.string.cd_folder_path)
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(scroll)
                .padding(bottom = IsolaLayout.Tight)
                .semantics { contentDescription = label },
    ) {
        Crumb(stringResource(R.string.real_storage)) { onOpen("") }
        crumbs.forEachIndexed { i, name ->
            Icon(
                IsolaIcons.Chevron,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            if (i == crumbs.lastIndex) {
                Text(name, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 8.dp))
            } else {
                Crumb(name) { onOpen(crumbs.take(i + 1).joinToString("/")) }
            }
        }
    }
}

@Composable
private fun Crumb(
    text: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = IsolaShapes.Full,
        color = IsolaTheme.colors.field,
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 14.dp).heightIn(min = 36.dp),
        ) {
            Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** The tree's group in each of its states (addendum G3). */
@Composable
fun TreeGroup(
    tree: TreeUi,
    actions: FoldersActions,
) {
    when (tree) {
        TreeUi.Loading -> {
            SkeletonGroup()
        }

        TreeUi.Empty -> {
            MessageGroup(stringResource(R.string.folders_empty))
        }

        TreeUi.Failed -> {
            FailedGroup(actions.onRetry)
        }

        is TreeUi.Rows -> {
            GroupCard {
                for (row in tree.rows) {
                    FolderRow(
                        row,
                        onToggle = { actions.onToggleFolder(row.path) },
                        onOpen = { actions.onOpen(row.path) },
                    )
                }
            }
        }
    }
}

/** Title and subtitle bar widths of the three skeleton rows. */
private val SkeletonBars = listOf(0.5f to 0.3f, 0.4f to 0.45f, 0.6f to 0.35f)

/** Three skeleton rows inside the group (addendum G3, G4). */
@Composable
fun SkeletonGroup() {
    GroupCard {
        for ((title, sub) in SkeletonBars) SkeletonRow(title, sub)
    }
}

@Composable
internal fun MessageGroup(text: String) {
    GroupCard {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = IsolaLayout.Gutter, vertical = 20.dp),
        )
    }
}

/** "Couldn't read this folder." with **Retry** (addendum G3). */
@Composable
fun FailedGroup(onRetry: () -> Unit) {
    GroupCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier.fillMaxWidth().padding(
                    start = IsolaLayout.Gutter,
                    end = 6.dp,
                    top = 6.dp,
                    bottom = 6.dp,
                ),
        ) {
            Text(
                stringResource(R.string.folders_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
        }
    }
}
