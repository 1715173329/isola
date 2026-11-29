package io.github.nongfsq.isola.ui.components

import io.github.nongfsq.isola.ui.theme.IsolaMotion

/** What the status pill says (design "Status pill", addendum F2). Hidden when all is well. */
enum class PillState {
    Loading,
    Applying,

    /** Shown for [IsolaMotion.APPLIED_HOLD_MILLIS], then hidden by its owner. */
    Applied,

    /** Every backend that isn't running: stopped, refused, unsupported, not responding. */
    Stopped,
    NotApplied,
}
