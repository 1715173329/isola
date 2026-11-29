package io.github.nongfsq.isola.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.ui.theme.IsolaShapes
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/** The four banner looks (addendum F3). */
enum class BannerKind {
    Caution,
    Error,
    Info,

    /** The first-run hint: a `group` surface, no icon. */
    Hint,
}

/** A banner's one text action. */
data class BannerAction(
    val label: String,
    val onClick: () -> Unit,
)

/**
 * Every in-page notice (addendum B5, F3): a 24 dp icon, a title, at most one subtitle line
 * and at most one text action. Banners sit at the top of the scrolling content and scroll
 * with it; at most two show at once (changed elsewhere, then the backend, then warnings).
 */
@Composable
fun IsolaBanner(
    kind: BannerKind,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: BannerAction? = null,
) {
    val colors = MaterialTheme.colorScheme
    val isola = IsolaTheme.colors
    val (container, content) =
        when (kind) {
            BannerKind.Caution -> isola.cautionContainer to isola.onCautionContainer
            BannerKind.Error -> colors.errorContainer to colors.onErrorContainer
            BannerKind.Info -> colors.primaryContainer to colors.onPrimaryContainer
            BannerKind.Hint -> isola.group to colors.onSurfaceVariant
        }
    val icon: ImageVector? =
        when (kind) {
            BannerKind.Caution, BannerKind.Error -> IsolaIcons.Warning
            BannerKind.Info -> IsolaIcons.Info
            BannerKind.Hint -> null
        }
    // A text action brings its own 12 dp padding, so the end inset shrinks to 6 dp (addendum F3).
    val endPadding = if (action == null) 16.dp else 6.dp
    Surface(
        shape = IsolaShapes.Tile,
        color = container,
        contentColor = content,
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, end = endPadding, top = 14.dp, bottom = 14.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium)
            }
            if (action != null) {
                TextButton(onClick = action.onClick) {
                    Text(action.label, color = if (kind == BannerKind.Hint) colors.primary else Color.Unspecified)
                }
            }
        }
    }
}
