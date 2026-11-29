package io.github.nongfsq.isola.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.ui.theme.IsolaMotion
import io.github.nongfsq.isola.ui.theme.IsolaShapes
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/**
 * The status pill: 32 dp, fully rounded, a leading mark and one `labelLarge` line. Tapping
 * it opens S7 ([onClick] is null until S7 exists, NA3.c). TalkBack reads
 * "<[backend]>: <state>" as a polite live region.
 *
 * @param backend "Server" or "Engine", for the spoken label.
 */
@Composable
fun StatusPill(
    state: PillState,
    backend: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val reduced = IsolaTheme.reducedMotion
    val colors = MaterialTheme.colorScheme
    val isola = IsolaTheme.colors
    val (container, content) =
        when (state) {
            PillState.Loading, PillState.Applying -> isola.field to colors.onSurface
            PillState.Applied -> colors.primaryContainer to colors.onPrimaryContainer
            PillState.Stopped -> isola.cautionContainer to isola.onCautionContainer
            PillState.NotApplied -> colors.errorContainer to colors.onErrorContainer
        }
    val containerColor by animateColorAsState(container, IsolaMotion.effectFor(reduced), label = "pill")
    val contentColor by animateColorAsState(content, IsolaMotion.effectFor(reduced), label = "pill text")
    val text = stringResource(state.label())
    val spoken = stringResource(R.string.pill_spoken, backend, text)
    Surface(
        shape = IsolaShapes.Full,
        color = containerColor,
        contentColor = contentColor,
        modifier =
            modifier
                .clip(IsolaShapes.Full)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .heightIn(min = 32.dp)
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = spoken
                },
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .animateContentSize(IsolaMotion.spatialFor(reduced)),
        ) {
            PillMark(state, reduced)
            AnimatedContent(
                targetState = text,
                transitionSpec = {
                    fadeIn(IsolaMotion.effectFor(reduced)) togetherWith
                        fadeOut(IsolaMotion.effectFor(reduced))
                },
                label = "pill label",
            ) { Text(it, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
        }
    }
}

@Composable
private fun PillMark(
    state: PillState,
    reduced: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    when (state) {
        PillState.Applying -> {
            if (reduced) {
                // A static ring: the label carries the meaning (addendum I3).
                Canvas(Modifier.size(12.dp)) { drawCircle(colors.primary, style = Stroke(2.dp.toPx())) }
            } else {
                CircularProgressIndicator(Modifier.size(12.dp), color = colors.primary, strokeWidth = 2.dp)
            }
        }

        PillState.Applied -> {
            Icon(IsolaIcons.Check, contentDescription = null, modifier = Modifier.size(16.dp))
        }

        PillState.Loading -> {
            Dot(colors.outline)
        }

        PillState.Stopped -> {
            Dot(IsolaTheme.colors.caution)
        }

        PillState.NotApplied -> {
            Dot(colors.error)
        }
    }
}

@Composable
private fun Dot(color: Color) {
    Canvas(Modifier.size(8.dp)) { drawCircle(color) }
}

private fun PillState.label(): Int =
    when (this) {
        PillState.Loading -> R.string.pill_loading
        PillState.Applying -> R.string.pill_applying
        PillState.Applied -> R.string.pill_applied
        PillState.Stopped -> R.string.pill_stopped
        PillState.NotApplied -> R.string.pill_not_applied
    }
