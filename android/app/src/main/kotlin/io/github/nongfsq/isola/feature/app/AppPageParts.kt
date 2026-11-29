package io.github.nongfsq.isola.feature.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.access.ProviderMode
import io.github.nongfsq.isola.ui.components.GroupCard
import io.github.nongfsq.isola.ui.components.IsolaIcons
import io.github.nongfsq.isola.ui.components.IsolaLayout
import io.github.nongfsq.isola.ui.theme.IsolaShapes
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/** A 40 dp icon well, as on folder and access rows (addendum G3). */
@Composable
fun IconWell(
    icon: ImageVector,
    container: Color,
    content: Color,
) {
    Surface(shape = IsolaShapes.Small, color = container, contentColor = content, modifier = Modifier.size(40.dp)) {
        Box(
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp)) }
    }
}

/** One Access row: icon, name, current value, and a chevron when it opens something. */
@Composable
fun AccessRow(
    icon: ImageVector,
    title: String,
    value: String,
    onClick: (() -> Unit)?,
    accent: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val click = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    ListItem(
        supportingContent = { Text(value, maxLines = 1) },
        leadingContent = {
            if (accent) {
                IconWell(icon, colors.primaryContainer, colors.onPrimaryContainer)
            } else {
                IconWell(icon, IsolaTheme.colors.field, colors.onSurfaceVariant)
            }
        },
        trailingContent = {
            if (onClick != null) Icon(IsolaIcons.Chevron, contentDescription = null, tint = colors.onSurfaceVariant)
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.heightIn(min = 56.dp).then(click),
    ) { Text(title) }
}

/**
 * The system-providers sheet [F1] (addendum F4): three options selected by fill alone, no
 * check mark. Choosing one applies it and closes the sheet. [engine] uses the engine wording
 * (engine ADR-0008 D2).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProvidersSheet(
    current: ProviderMode,
    engine: Boolean,
    onPick: (ProviderMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val options =
        listOf(
            Triple(
                ProviderMode.DEFAULT,
                R.string.prov_default,
                if (engine) R.string.prov_default_sub_engine else R.string.prov_default_sub_server,
            ),
            Triple(ProviderMode.SHARED, R.string.prov_shared, R.string.prov_shared_sub),
            Triple(
                ProviderMode.ISOLATED,
                R.string.prov_isolated,
                if (engine) R.string.prov_isolated_sub_engine else R.string.prov_isolated_sub_server,
            ),
        )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden),
        containerColor = IsolaTheme.colors.page,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(IsolaLayout.Tight),
            modifier =
                Modifier
                    .padding(
                        horizontal = IsolaLayout.Gutter,
                    ).padding(bottom = IsolaLayout.GroupGap)
                    .navigationBarsPadding(),
        ) {
            Text(
                stringResource(R.string.access_providers),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
            )
            GroupCard(Modifier.selectableGroup()) {
                for ((mode, title, sub) in options) {
                    ProviderOption(stringResource(title), stringResource(sub), mode == current) { onPick(mode) }
                }
            }
        }
    }
}

@Composable
private fun ProviderOption(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // Selected by fill alone (addendum A): the picked row takes `primaryContainer`.
    Surface(
        color = if (selected) colors.primaryContainer else Color.Transparent,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
        shape = IsolaShapes.Tile,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Column(Modifier.heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
            )
        }
    }
}
