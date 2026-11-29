package io.github.nongfsq.isola.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Isola's semantic colour layer (addendum C3, C4). Screens use these names, never raw
 * surface roles: each points at a Material role, so it follows dynamic colour too.
 *
 * - [page]: screen background and sheet container.
 * - [group]: group cards, the isolation card when off.
 * - [field]: search field, tags, tonal buttons, the *Loading* and *Applying* pill.
 * - [track]: switch track when off, skeleton highlight.
 * - caution roles: fixed amber in every mode, so *Stopped* always reads as amber.
 */
@Immutable
data class IsolaColors(
    val page: Color,
    val group: Color,
    val field: Color,
    val track: Color,
    val caution: Color,
    val onCaution: Color,
    val cautionContainer: Color,
    val onCautionContainer: Color,
)

internal val LocalIsolaColors = staticCompositionLocalOf { semanticColors(tealColorScheme(dark = false), dark = false) }

/** Maps a Material scheme (dynamic or teal) to Isola's semantic roles, per addendum C3. */
internal fun semanticColors(
    scheme: ColorScheme,
    dark: Boolean,
): IsolaColors {
    val caution = if (dark) TealDark else TealLight
    return IsolaColors(
        page = if (dark) scheme.surface else scheme.surfaceContainerLow,
        group = if (dark) scheme.surfaceContainer else scheme.surfaceContainerLowest,
        field = scheme.surfaceContainerHigh,
        track = scheme.surfaceContainerHighest,
        caution = caution.color("caution"),
        onCaution = caution.color("onCaution"),
        cautionContainer = caution.color("cautionContainer"),
        onCautionContainer = caution.color("onCautionContainer"),
    )
}

/**
 * The fixed teal scheme: the fallback below Android 12 (addendum B1). Material's
 * `background` pair takes the surface tones, as in the M3 baseline.
 */
internal fun tealColorScheme(dark: Boolean): ColorScheme {
    val r = if (dark) TealDark else TealLight
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = r.color("primary"),
        onPrimary = r.color("onPrimary"),
        primaryContainer = r.color("primaryContainer"),
        onPrimaryContainer = r.color("onPrimaryContainer"),
        inversePrimary = r.color("inversePrimary"),
        secondary = r.color("secondary"),
        onSecondary = r.color("onSecondary"),
        secondaryContainer = r.color("secondaryContainer"),
        onSecondaryContainer = r.color("onSecondaryContainer"),
        tertiary = r.color("tertiary"),
        onTertiary = r.color("onTertiary"),
        tertiaryContainer = r.color("tertiaryContainer"),
        onTertiaryContainer = r.color("onTertiaryContainer"),
        surface = r.color("surface"),
        onSurface = r.color("onSurface"),
        surfaceVariant = r.color("surfaceVariant"),
        onSurfaceVariant = r.color("onSurfaceVariant"),
        surfaceTint = r.color("surfaceTint"),
        inverseSurface = r.color("inverseSurface"),
        inverseOnSurface = r.color("inverseOnSurface"),
        error = r.color("error"),
        onError = r.color("onError"),
        errorContainer = r.color("errorContainer"),
        onErrorContainer = r.color("onErrorContainer"),
        outline = r.color("outline"),
        outlineVariant = r.color("outlineVariant"),
        scrim = r.color("scrim"),
        surfaceBright = r.color("surfaceBright"),
        surfaceContainer = r.color("surfaceContainer"),
        surfaceContainerHigh = r.color("surfaceContainerHigh"),
        surfaceContainerHighest = r.color("surfaceContainerHighest"),
        surfaceContainerLow = r.color("surfaceContainerLow"),
        surfaceContainerLowest = r.color("surfaceContainerLowest"),
        surfaceDim = r.color("surfaceDim"),
        background = r.color("surface"),
        onBackground = r.color("onSurface"),
    )
}

private fun Map<String, Long>.color(role: String): Color = Color(getValue(role))
