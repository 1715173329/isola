package io.github.nongfsq.isola.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

/**
 * Isola's text is English only, but Android picks a plural form by the rules of the system
 * locale. Under Chinese, which has only the form "other", the English strings read "1 apps"
 * and "Active in 1 processes" (found on the Pixel 7). These [Resources] have the same
 * configuration with an English locale, so a plural follows English rules. Use them for
 * plurals, and wherever a helper builds text with plurals in it.
 *
 * Revisit when Isola ships a translation: then the translated strings should take their
 * own locale's rules, and these resources would hide them.
 *
 * Lint's AppBundleLocaleChanges is about Play's per-language splits: Isola ships one APK
 * (ADR-0003), and English is its only language, so nothing is ever missing here.
 */
@SuppressLint("AppBundleLocaleChanges")
fun Context.englishResources(): Resources {
    val english = Configuration(resources.configuration).apply { setLocale(Locale.ENGLISH) }
    return createConfigurationContext(english).resources
}

/** `pluralStringResource`, with English plural rules whatever the system locale is. */
@Composable
fun englishPlural(
    @PluralsRes id: Int,
    count: Int,
    vararg formatArgs: Any,
): String = englishResources().getQuantityString(id, count, *formatArgs)

/** [Context.englishResources] for the current context and configuration. */
@Composable
fun englishResources(): Resources {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration) { context.englishResources() }
}
