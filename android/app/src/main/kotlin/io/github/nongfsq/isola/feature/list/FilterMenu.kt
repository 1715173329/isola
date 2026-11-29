package io.github.nongfsq.isola.feature.list

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.ui.components.IsolaIcons
import io.github.nongfsq.isola.ui.theme.IsolaShapes
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/**
 * The filter icon in the search field and its menu (addendum F "Filter menu", A5, N1):
 * which apps show, as rows with a stock `Switch` (no track border), then the sort orders,
 * the chosen one shown by its fill alone, with no check mark, then **Refresh**. Switches
 * keep the menu open, so several can change at once; a sort or **Refresh** closes it. The
 * icon takes `primary` while the choices differ from the defaults, so hidden rows are never
 * a surprise.
 */
@Composable
fun FilterButton(
    options: ListOptions,
    onOptions: (ListOptions) -> Unit,
    onRefresh: () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box {
        IconButton(onClick = { open = true }) {
            Icon(
                IsolaIcons.Tune,
                contentDescription = stringResource(R.string.cd_filter),
                tint = if (options.changed) colors.primary else colors.onSurfaceVariant,
            )
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = IsolaShapes.Group,
            containerColor = IsolaTheme.colors.group,
            modifier = Modifier.widthIn(min = MenuMinWidth),
        ) {
            FilterItems(
                options = options,
                onOptions = onOptions,
                onSort = { sort ->
                    open = false
                    onOptions(options.copy(sort = sort))
                },
                onRefresh = {
                    open = false
                    onRefresh()
                },
            )
        }
    }
}

/** The menu's rows on their own, so the Compose tests and the screenshots can render them flat. */
@Composable
fun FilterItems(
    options: ListOptions,
    onOptions: (ListOptions) -> Unit,
    onSort: (SortOrder) -> Unit,
    onRefresh: () -> Unit,
) {
    Column {
        MenuLabel(stringResource(R.string.filter_show))
        SwitchItem(R.string.filter_user, options.userApps) { onOptions(options.copy(userApps = it)) }
        SwitchItem(R.string.filter_system, options.systemApps) { onOptions(options.copy(systemApps = it)) }
        SwitchItem(R.string.filter_isolated, options.isolated) { onOptions(options.copy(isolated = it)) }
        SwitchItem(R.string.filter_not_isolated, options.notIsolated) { onOptions(options.copy(notIsolated = it)) }
        SwitchItem(R.string.filter_disabled, options.disabledApps) { onOptions(options.copy(disabledApps = it)) }
        SwitchItem(R.string.filter_no_permission, options.noPermission) { onOptions(options.copy(noPermission = it)) }
        SwitchItem(R.string.filter_scoped, options.scopedApps) { onOptions(options.copy(scopedApps = it)) }
        Spacer(Modifier.height(8.dp))
        MenuLabel(stringResource(R.string.sort_by))
        Column(Modifier.selectableGroup()) {
            SortOrder.entries.forEach { sort ->
                SortItem(stringResource(sortLabel(sort)), selected = options.sort == sort) { onSort(sort) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = ItemHeight)
                    .clickable(role = Role.Button, onClick = onRefresh)
                    .padding(horizontal = 16.dp),
        ) {
            Icon(IsolaIcons.Restart, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(stringResource(R.string.action_refresh), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

fun sortLabel(sort: SortOrder): Int =
    when (sort) {
        SortOrder.NAME -> R.string.sort_name
        SortOrder.INSTALLED -> R.string.sort_installed
        SortOrder.UPDATED -> R.string.sort_updated
        SortOrder.ISOLATED_FIRST -> R.string.sort_isolated_first
    }

@Composable
private fun MenuLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchItem(
    label: Int,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = ItemHeight)
                .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
                .padding(horizontal = 16.dp),
    ) {
        Text(stringResource(label), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Spacer(Modifier.size(16.dp))
        // Display only: the row is the target, so TalkBack reads one switch.
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(uncheckedBorderColor = Color.Transparent),
        )
    }
}

/** A sort order: the chosen one is filled (`primaryContainer`), with no check mark (addendum A). */
@Composable
private fun SortItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.padding(horizontal = 8.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) colors.onPrimaryContainer else colors.onSurface,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = ItemHeight)
                    .clip(IsolaShapes.Full)
                    .background(if (selected) colors.primaryContainer else Color.Transparent)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                    .wrapCenter(),
        )
    }
}

/** Text in a 48 dp row, vertically centred, 8 dp in from the fill's edge (16 dp from the menu's). */
private fun Modifier.wrapCenter(): Modifier = this.padding(horizontal = 8.dp, vertical = 14.dp)

private val ItemHeight = 48.dp
private val MenuMinWidth = 264.dp
