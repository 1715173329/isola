package io.github.nongfsq.isola.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.ui.theme.IsolaMotion
import io.github.nongfsq.isola.ui.theme.IsolaShapes
import io.github.nongfsq.isola.ui.theme.IsolaTheme

private val TouchHeight = 48.dp
private val PressGrowth = 4.dp
private val OnKnobInset = 4.dp

/**
 * Isola's own isolation switch (design "Rules for every control", addendum B2, F1).
 *
 * Off: a small `outline` knob on the quiet `track`. On: the track fills with `primary`,
 * and the knob grows, moves to the end and carries a shield. A press grows the knob by
 * 4 dp. It flips in the frame of the tap; the caller owns the state, so a failed apply
 * keeps the new position. Under reduced motion it jumps to the end state.
 *
 * TalkBack reads it as a switch named [label] ("Isolate WeChat"), on or off.
 */
@Composable
fun IsolationSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    size: IsolationSwitchSize = IsolationSwitchSize.List,
) {
    val reduced = IsolaTheme.reducedMotion
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val baseKnob = if (checked) size.knobOn else size.knobOff
    val knob by animateDpAsState(
        targetValue = if (pressed && !reduced) baseKnob + PressGrowth else baseKnob,
        animationSpec = IsolaMotion.knobFor(reduced),
        label = "knob size",
    )
    val center by animateDpAsState(
        targetValue = if (checked) size.trackWidth - size.knobOn / 2 - OnKnobInset else size.trackHeight / 2,
        animationSpec = IsolaMotion.knobFor(reduced),
        label = "knob position",
    )

    Box(
        contentAlignment = Alignment.CenterStart,
        modifier =
            modifier
                .size(size.trackWidth, TouchHeight)
                .semantics { contentDescription = label }
                .toggleable(
                    value = checked,
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Switch,
                ) { next ->
                    haptics.performHapticFeedback(
                        if (next) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff,
                    )
                    onCheckedChange(next)
                },
    ) {
        SwitchTrack(size, checked, knob, center, reduced)
    }
}

/** The drawn part: the track, and the knob with its shield. */
@Composable
private fun SwitchTrack(
    size: IsolationSwitchSize,
    checked: Boolean,
    knob: Dp,
    center: Dp,
    reduced: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val track by animateColorAsState(
        if (checked) colors.primary else IsolaTheme.colors.track,
        IsolaMotion.effectFor(reduced),
        label = "track",
    )
    val knobColor by animateColorAsState(
        if (checked) colors.onPrimary else colors.outline,
        IsolaMotion.effectFor(reduced),
        label = "knob",
    )
    val shieldAlpha by animateFloatAsState(if (checked) 1f else 0f, IsolaMotion.effectFor(reduced), label = "shield")
    Box(
        Modifier
            .size(size.trackWidth, size.trackHeight)
            .clip(IsolaShapes.Full)
            .background(track),
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            Modifier
                .offset(x = center - knob / 2)
                .size(knob)
                .clip(IsolaShapes.Full)
                .background(knobColor),
    ) {
        Icon(
            imageVector = IsolaIcons.ShieldKnob,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(size.shield).alpha(shieldAlpha),
        )
    }
}
