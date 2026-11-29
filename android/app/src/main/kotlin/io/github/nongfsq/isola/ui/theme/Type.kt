package io.github.nongfsq.isola.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Addendum D1: the system font (B9), sizes in sp so they follow the font scale.
// Titles use weight 600; a device without it falls back to the nearest weight.

private val Title = FontWeight.SemiBold

internal fun isolaTypography(): Typography {
    val base = Typography()
    return base.copy(
        // "Isola" on S1.
        headlineMedium = base.headlineMedium.copy(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = Title),
        // Top bar titles, app name on S2, isolation card title, sheet titles.
        titleLarge = base.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = Title),
        // Row titles.
        bodyLarge = base.bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Normal),
        // Row subtitles: every one-line status and value.
        bodyMedium = base.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
        // Group labels.
        titleSmall = base.titleSmall.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
        // Buttons, pill, crumbs, tiles.
        labelLarge = base.labelLarge.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
        // Tags and the permission label.
        labelMedium = base.labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    )
}

/** Package names, folder paths, versions (addendum D1 "Code"). */
val CodeTextStyle: TextStyle =
    TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal)
