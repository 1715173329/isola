package io.github.nongfsq.isola.ui.components

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The two sizes of [IsolationSwitch] (addendum F1). */
enum class IsolationSwitchSize(
    val trackWidth: Dp,
    val trackHeight: Dp,
    val knobOff: Dp,
    val knobOn: Dp,
    val shield: Dp,
) {
    /** S1 rows: 56 × 32 track, knob 16 → 24, shield 15. */
    List(56.dp, 32.dp, 16.dp, 24.dp, 15.dp),

    /** S2's isolation card: 64 × 38 track, knob 18 → 28, shield 17. */
    Page(64.dp, 38.dp, 18.dp, 28.dp, 17.dp),
}
