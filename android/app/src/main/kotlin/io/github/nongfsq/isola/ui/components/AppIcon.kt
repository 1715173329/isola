package io.github.nongfsq.isola.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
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
 * Where [AppIcon] gets real icons (`data/IconLoader`). Without one (previews, the Compose
 * tests) every icon is the letter tile.
 */
interface IconSource {
    /** The icon if it is already in memory: what the first frame of a row draws. */
    fun cached(
        pkg: String,
        px: Int,
    ): ImageBitmap?

    /** The icon, loaded off the main thread; null when the package has none to give. */
    suspend fun load(
        pkg: String,
        px: Int,
    ): ImageBitmap?

    /** Starts loading [pkgs] in the background, for rows about to scroll in. */
    fun prefetch(
        pkgs: List<String>,
        px: Int,
    )
}

val LocalIconSource = staticCompositionLocalOf<IconSource?> { null }

/** The row icon's size (addendum D2), for callers that prefetch. */
val AppIconSize: Dp = 40.dp

/**
 * An app's icon (ADR-0001 "Icons"): the cached real icon from [LocalIconSource], or the
 * letter tile until it arrives. The box has a fixed size, so the row never moves when the
 * icon lands. A rule whose app isn't installed gets a grey tile.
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
    val size = if (large) 56.dp else AppIconSize
    val shape = if (large) IsolaShapes.AppIconLarge else IsolaShapes.Small
    val source = if (installed) LocalIconSource.current else null
    val px = with(LocalDensity.current) { size.roundToPx() }
    var icon by remember(source, pkg, px) { mutableStateOf(source?.cached(pkg, px)) }
    if (source != null && icon == null) {
        LaunchedEffect(source, pkg, px) { icon = source.load(pkg, px) }
    }
    val image = icon
    if (image != null) {
        Box(modifier.size(size)) { Image(image, contentDescription = null, modifier = Modifier.fillMaxSize()) }
        return
    }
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
