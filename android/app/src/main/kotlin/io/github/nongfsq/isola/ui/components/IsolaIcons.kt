package io.github.nongfsq.isola.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Isola's own line icons (addendum B10): the 2.x WebUI's SVG paths (MIT, ours) on a 24 dp
 * grid with a 2 dp round stroke. `Icon` tints them. NA3 adds the rest of the set the
 * same way, from `module/webroot/app.js` `IC`.
 */
object IsolaIcons {
    val Back: ImageVector by lazy { line("back", "M15 18l-6-6 6-6") }
    val Search: ImageVector by lazy { line("search", "M11 18a7 7 0 1 1 0-14 7 7 0 0 1 0 14zM20 20l-4-4") }
    val Close: ImageVector by lazy { line("close", "M6 6l12 12M18 6L6 18") }
    val Tune: ImageVector by lazy { line("tune", "M4 7h9M17 7h3M15 5v4M4 17h3M11 17h9M9 15v4") }
    val Chevron: ImageVector by lazy { line("chev", "M9 6l6 6-6 6") }
    val Shield: ImageVector by lazy { line("shield", SHIELD) }

    /** The shield inside the switch knob, with the draft's heavier 2.4 stroke. */
    val ShieldKnob: ImageVector by lazy { line("shield-knob", SHIELD, stroke = 2.4f) }
    val Check: ImageVector by lazy { line("check", "M5 12.5l4.5 4.5L19 7") }
    val Warning: ImageVector by lazy { line("warn", "M12 4l9 16H3zM12 10v4M12 17h.01") }
    val Info: ImageVector by lazy { line("info", "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 11v5M12 8h.01") }
    val Server: ImageVector by lazy { line("server", "M4 5h16v6H4zM4 13h16v6H4zM8 8h.01M8 16h.01") }
    val Restart: ImageVector by lazy { line("restart", "M20 11a8 8 0 1 0-2.3 5.7M20 5v6h-6") }

    /** Logo A, "Room" (`docs/images/logo.svg`, its 48-unit inner group): one tint for both squares. */
    val Mark: ImageVector by lazy {
        ImageVector
            .Builder("mark", 24.dp, 24.dp, MARK_VIEWPORT, MARK_VIEWPORT)
            .addPath(
                pathData =
                    addPathNodes(
                        "M17 5h14a12 12 0 0 1 12 12v14a12 12 0 0 1-12 12H17A12 12 0 0 1 5 31V17A12 12 0 0 1 17 5z",
                    ),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 4f,
            ).addPath(
                pathData = addPathNodes("M26 21h5a5 5 0 0 1 5 5v5a5 5 0 0 1-5 5h-5a5 5 0 0 1-5-5v-5a5 5 0 0 1 5-5z"),
                fill = SolidColor(Color.Black),
            ).build()
    }

    /** The WebUI's SVG grid. */
    private const val VIEWPORT = 24f

    /** logo.svg's inner group. */
    private const val MARK_VIEWPORT = 48f

    private const val SHIELD = "M12 3l7 3v5c0 4.6-3 8.2-7 10-4-1.8-7-5.4-7-10V6z"

    private fun line(
        name: String,
        path: String,
        stroke: Float = 2f,
    ): ImageVector =
        ImageVector
            .Builder(name, 24.dp, 24.dp, VIEWPORT, VIEWPORT)
            .addPath(
                pathData = addPathNodes(path),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = stroke,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ).build()
}
