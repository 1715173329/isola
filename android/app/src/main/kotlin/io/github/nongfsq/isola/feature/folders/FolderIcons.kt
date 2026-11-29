package io.github.nongfsq.isola.feature.folders

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The line icons S2–S4 use, from the 2.1 WebUI's `IC` set (ours, MIT), drawn like
 * `IsolaIcons` (24 dp grid, 2 dp round stroke). Kept in this package so the three NA3
 * branches don't edit one icon list; the control centre may fold them into `IsolaIcons`.
 */
object FolderIcons {
    val Folder: ImageVector by lazy {
        line("folder", "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z")
    }
    val Eye: ImageVector by lazy {
        line("eye", "M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12zM12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z")
    }
    val EyeOff: ImageVector by lazy {
        line(
            "eyeOff",
            "M3 3l18 18M10.6 5.1A10 10 0 0 1 12 5c6.4 0 10 7 10 7a17 17 0 0 1-3.1 4.1M6.5 6.5C3.8 8.3 2 12 2 12" +
                "s3.6 7 10 7c1.9 0 3.6-.6 5-1.4M9.9 9.9a3 3 0 0 0 4.2 4.2",
        )
    }
    val Lock: ImageVector by lazy { line("lock", "M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 7 0v3") }
    val Photo: ImageVector by lazy { line("photo", "M4 5h16v14H4zM4 16l5-5 4 4 2-2 5 5M15.5 9.5h.01") }
    val Music: ImageVector by lazy {
        line("music", "M9 18V5l11-2v13M9 18a3 3 0 1 1-6 0 3 3 0 0 1 6 0zM20 16a3 3 0 1 1-6 0 3 3 0 0 1 6 0z")
    }
    val Download: ImageVector by lazy { line("download", "M12 4v11M7 10l5 5 5-5M5 20h14") }
    val Export: ImageVector by lazy {
        line("export", "M14 4h6v6M20 4l-9 9M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5")
    }
    val Layers: ImageVector by lazy { line("layers", "M12 3l9 5-9 5-9-5zM3 13l9 5 9-5") }
    val Plus: ImageVector by lazy { line("plus", "M12 5v14M5 12h14") }
    val Trash: ImageVector by lazy { line("trash", "M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3") }

    private const val VIEWPORT = 24f

    private fun line(
        name: String,
        path: String,
    ): ImageVector =
        ImageVector
            .Builder(name, 24.dp, 24.dp, VIEWPORT, VIEWPORT)
            .addPath(
                pathData = addPathNodes(path),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ).build()
}
