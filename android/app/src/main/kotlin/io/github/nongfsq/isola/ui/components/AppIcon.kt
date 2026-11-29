package io.github.nongfsq.isola.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.ui.theme.IsolaShapes
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/** The 2.x WebUI's letter-tile colours (ours); each keeps white text above 4.5:1. */
private val TileColors =
    listOf(
        Color(0xFF17803D),
        Color(0xFF3A56C9),
        Color(0xFFB0215A),
        Color(0xFFB84300),
        Color(0xFF5847B8),
        Color(0xFF1B6FA0),
        Color(0xFF2E7D32),
        Color(0xFF1468C7),
        Color(0xFF455A64),
        Color(0xFF8A4FB8),
    )

/**
 * An app's icon. In this slice it is a letter tile, as in the design; NA3.a replaces the
 * body with the cached icon loader (ADR-0001 "Icons") and keeps this signature. A rule
 * whose app isn't installed gets a grey tile.
 */
@Composable
fun AppIcon(
    pkg: String,
    label: String,
    modifier: Modifier = Modifier,
    installed: Boolean = true,
    large: Boolean = false,
) {
    // 40 dp with 12 dp corners in rows; 56 dp with 18 dp corners on S2 (addendum D2).
    val size = if (large) 56.dp else 40.dp
    val shape = if (large) IsolaShapes.AppIconLarge else IsolaShapes.Small
    val color = if (installed) TileColors[Math.floorMod(pkg.hashCode(), TileColors.size)] else IsolaTheme.colors.track
    val letter =
        label
            .firstOrNull { it.isLetterOrDigit() }
            ?.uppercaseChar()
            ?.toString()
            .orEmpty()
    Box(contentAlignment = Alignment.Center, modifier = modifier.size(size).clip(shape).background(color)) {
        Text(
            letter,
            style = MaterialTheme.typography.titleLarge,
            color = if (installed) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
