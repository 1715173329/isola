package io.github.nongfsq.isola.ui.components

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.ui.theme.IsolaMotion
import io.github.nongfsq.isola.ui.theme.IsolaShapes
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/** Layout tokens from addendum E. */
object IsolaLayout {
    /** Page gutter, and where text starts inside a group. */
    val Gutter: Dp = 16.dp

    /** Between stacked banners, and between a group label and its group. */
    val Tight: Dp = 8.dp

    /** Between groups. */
    val GroupGap: Dp = 24.dp

    /** App and folder rows. */
    val RowMinHeight: Dp = 64.dp

    /** Content is capped at this width and centred on wide screens. */
    val MaxContentWidth: Dp = 600.dp
}

/**
 * A group: one rounded `group` card whose rows are separated by spacing only, never by
 * divider lines (design "Lists", addendum A). Rows inside have transparent containers.
 */
@Composable
fun GroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(shape = IsolaShapes.Group, color = IsolaTheme.colors.group, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 4.dp), content = content)
    }
}

/** A group label ("Isolated · 2", "Apps"): `titleSmall`, lined up with the text inside the group. */
@Composable
fun GroupLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = IsolaLayout.Gutter, end = IsolaLayout.Gutter, bottom = IsolaLayout.Tight)
                .semantics { heading() },
    )
}

/**
 * A loading row (addendum F, `SkeletonRow`): a 40 dp icon block, two text bars and a
 * 56 × 32 switch block in `field`, with a slow `track` shimmer. Static under reduced motion.
 */
@Composable
fun SkeletonRow(
    titleFraction: Float,
    subtitleFraction: Float,
    modifier: Modifier = Modifier,
) {
    val isola = IsolaTheme.colors
    val shimmer =
        if (IsolaTheme.reducedMotion) {
            0f
        } else {
            rememberInfiniteTransition(
                label = "skeleton",
            ).animateFloat(0f, 1f, IsolaMotion.shimmer(), label = "shimmer").value
        }
    val fill = lerp(isola.field, isola.track, shimmer)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(
                    min = IsolaLayout.RowMinHeight,
                ).padding(horizontal = IsolaLayout.Gutter),
    ) {
        Box(Modifier.size(40.dp).clip(IsolaShapes.Small).background(fill))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier
                    .fillMaxWidth(titleFraction)
                    .height(14.dp)
                    .clip(IsolaShapes.Full)
                    .background(fill),
            )
            Box(
                Modifier
                    .fillMaxWidth(subtitleFraction)
                    .height(10.dp)
                    .clip(IsolaShapes.Full)
                    .background(fill),
            )
        }
        Box(Modifier.size(56.dp, 32.dp).clip(IsolaShapes.Full).background(fill))
    }
}

/** Where a row sits in its group, for a group drawn one lazy item at a time. */
enum class GroupPosition {
    Only,
    First,
    Middle,
    Last,
    ;

    companion object {
        fun of(
            index: Int,
            size: Int,
        ): GroupPosition =
            when {
                size <= 1 -> Only
                index == 0 -> First
                index == size - 1 -> Last
                else -> Middle
            }
    }
}

private val GroupRadius = 24.dp
private val GroupInset = 4.dp

/**
 * Draws one row's slice of a [GroupCard] (same shape, colour and 4 dp inner padding), so a
 * long group stays virtualized in a `LazyColumn`. No dividers: rows meet edge to edge.
 */
@Composable
fun Modifier.groupItem(position: GroupPosition): Modifier {
    val top = position == GroupPosition.First || position == GroupPosition.Only
    val bottom = position == GroupPosition.Last || position == GroupPosition.Only
    val shape =
        RoundedCornerShape(
            topStart = if (top) GroupRadius else 0.dp,
            topEnd = if (top) GroupRadius else 0.dp,
            bottomStart = if (bottom) GroupRadius else 0.dp,
            bottomEnd = if (bottom) GroupRadius else 0.dp,
        )
    return this
        .clip(shape)
        .background(IsolaTheme.colors.group)
        .padding(top = if (top) GroupInset else 0.dp, bottom = if (bottom) GroupInset else 0.dp)
}
