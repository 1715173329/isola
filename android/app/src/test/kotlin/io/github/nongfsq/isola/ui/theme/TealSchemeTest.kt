package io.github.nongfsq.isola.ui.theme

import androidx.compose.ui.graphics.toArgb
import io.github.nongfsq.isola.core.json.JsonDocument
import io.github.nongfsq.isola.core.json.JsonObject
import io.github.nongfsq.isola.core.json.JsonString
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** NA-A1's host half: the fallback scheme matches `design/native/teal-scheme.json` role for role. */
class TealSchemeTest {
    private val json =
        JsonDocument.parse(File(requireNotNull(System.getProperty("isola.tealScheme"))).readBytes()).root as JsonObject

    private fun roles(mode: String): Map<String, Long> =
        (json[mode] as JsonObject).entries.associate { (role, value) ->
            role to (0xFF000000L or (value as JsonString).value.removePrefix("#").toLong(16))
        }

    private fun Long.hex() = "#%08X".format(this)

    @Test
    fun `the generated tables are the design file`() {
        assertEquals(roles("light").mapValues { it.value.hex() }, TealLight.mapValues { it.value.hex() })
        assertEquals(roles("dark").mapValues { it.value.hex() }, TealDark.mapValues { it.value.hex() })
    }

    @Test
    fun `the Material scheme and the semantic roles resolve to the design's values`() {
        for (dark in listOf(false, true)) {
            val want = roles(if (dark) "dark" else "light")
            val scheme = tealColorScheme(dark)
            val semantic = semanticColors(scheme, dark)
            val got =
                mapOf(
                    "primary" to scheme.primary,
                    "onPrimary" to scheme.onPrimary,
                    "primaryContainer" to scheme.primaryContainer,
                    "onPrimaryContainer" to scheme.onPrimaryContainer,
                    "inversePrimary" to scheme.inversePrimary,
                    "error" to scheme.error,
                    "errorContainer" to scheme.errorContainer,
                    "onErrorContainer" to scheme.onErrorContainer,
                    "surface" to scheme.surface,
                    "onSurface" to scheme.onSurface,
                    "onSurfaceVariant" to scheme.onSurfaceVariant,
                    "outline" to scheme.outline,
                    "inverseSurface" to scheme.inverseSurface,
                    "inverseOnSurface" to scheme.inverseOnSurface,
                    "surfaceContainerLowest" to scheme.surfaceContainerLowest,
                    "surfaceContainerLow" to scheme.surfaceContainerLow,
                    "surfaceContainer" to scheme.surfaceContainer,
                    "surfaceContainerHigh" to scheme.surfaceContainerHigh,
                    "surfaceContainerHighest" to scheme.surfaceContainerHighest,
                    "page" to semantic.page,
                    "group" to semantic.group,
                    "field" to semantic.field,
                    "track" to semantic.track,
                    "caution" to semantic.caution,
                    "onCaution" to semantic.onCaution,
                    "cautionContainer" to semantic.cautionContainer,
                    "onCautionContainer" to semantic.onCautionContainer,
                )
            for ((role, color) in got) {
                assertEquals(
                    want.getValue(role).hex(),
                    (color.toArgb().toLong() and 0xFFFFFFFFL).hex(),
                    "$role dark=$dark",
                )
            }
        }
    }
}
