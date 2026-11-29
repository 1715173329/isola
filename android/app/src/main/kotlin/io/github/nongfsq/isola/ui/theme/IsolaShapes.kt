package io.github.nongfsq.isola.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/** Isola's shape tokens (addendum D2), beyond Material's own [Shapes]. */
object IsolaShapes {
    /** Group cards, S7's status card. */
    val Group: Shape = RoundedCornerShape(24.dp)

    /** Quick-pick tiles, banners. */
    val Tile: Shape = RoundedCornerShape(20.dp)

    /** Hint lines with a fill (S6, S7). */
    val Note: Shape = RoundedCornerShape(16.dp)

    /** App icon at 56 dp on S2. */
    val AppIconLarge: Shape = RoundedCornerShape(18.dp)

    /** App icons at 40 dp, folder-icon wells, tags: Material's `medium`. */
    val Small: Shape = RoundedCornerShape(12.dp)

    /** Pill, buttons, search field, crumbs, pill tabs, switches. */
    val Full: Shape = CircleShape
}

/** Material's own slots, so stock menus, snackbars and sheets match the tokens above. */
internal val IsolaMaterialShapes: Shapes =
    Shapes(
        extraSmall = RoundedCornerShape(4.dp),
        small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(12.dp),
        large = RoundedCornerShape(16.dp),
        // The isolation card and sheet top corners.
        extraLarge = RoundedCornerShape(28.dp),
    )
