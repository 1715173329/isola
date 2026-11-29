package io.github.nongfsq.isola.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * The app theme (addendum B1, C1): dynamic colour on Android 12+, the fixed teal scheme
 * on Android 11. Light or dark follows the system; there is no in-app setting.
 *
 * Isolated means `colorScheme.primary`, caution means [IsolaColors.caution], failure means
 * `colorScheme.error`. Everything else is neutral.
 */
@Composable
fun IsolaTheme(
    dark: Boolean = isSystemInDarkTheme(),
    dynamic: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
    reducedMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scheme =
        remember(dark, dynamic) {
            when {
                dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                    if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                }

                else -> {
                    tealColorScheme(dark)
                }
            }
        }
    val semantic = remember(scheme, dark) { semanticColors(scheme, dark) }
    CompositionLocalProvider(LocalIsolaColors provides semantic, LocalReducedMotion provides reducedMotion) {
        MaterialTheme(
            colorScheme = scheme,
            typography = remember { isolaTypography() },
            shapes = IsolaMaterialShapes,
            content = content,
        )
    }
}

/** Isola's theme values beside [MaterialTheme]: `IsolaTheme.colors.page`, `IsolaTheme.reducedMotion`. */
object IsolaTheme {
    val colors: IsolaColors
        @Composable @ReadOnlyComposable
        get() = LocalIsolaColors.current

    val reducedMotion: Boolean
        @Composable @ReadOnlyComposable
        get() = LocalReducedMotion.current
}
