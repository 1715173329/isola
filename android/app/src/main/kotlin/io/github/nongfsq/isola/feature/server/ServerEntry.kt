package io.github.nongfsq.isola.feature.server

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.ui.components.IsolaIcons
import io.github.nongfsq.isola.ui.components.PillState
import io.github.nongfsq.isola.ui.components.StatusPill

/**
 * S1's way into S7 (design S1, "Status pill"): the pill while something needs attention,
 * otherwise the server icon, both opening the sheet. Without [onOpen] only the pill shows.
 */
@Composable
fun ServerEntry(
    pill: PillState?,
    engine: Boolean,
    onOpen: (() -> Unit)?,
) {
    val name = stringResource(if (engine) R.string.backend_engine else R.string.backend_server)
    when {
        pill != null -> {
            StatusPill(pill, name, onClick = onOpen, modifier = Modifier.padding(end = 12.dp))
        }

        onOpen != null -> {
            IconButton(onClick = onOpen) {
                Icon(
                    IsolaIcons.Server,
                    stringResource(if (engine) R.string.cd_engine_sheet else R.string.cd_server_sheet),
                )
            }
        }
    }
}
