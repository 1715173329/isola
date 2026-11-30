package io.github.nongfsq.isola.feature.list

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.apps.AppRow
import io.github.nongfsq.isola.core.apps.RowNote
import io.github.nongfsq.isola.core.sirm.BackendCondition
import io.github.nongfsq.isola.ui.components.AppIcon
import io.github.nongfsq.isola.ui.components.BannerAction
import io.github.nongfsq.isola.ui.components.BannerKind
import io.github.nongfsq.isola.ui.components.IsolaBanner
import io.github.nongfsq.isola.ui.components.IsolaLayout
import io.github.nongfsq.isola.ui.components.IsolationSwitch
import io.github.nongfsq.isola.ui.englishPlural
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/**
 * One S1 row (addendum G1): icon, name (up to two lines), one subtitle line and the
 * isolation switch. The switch is its own target; a tap anywhere else opens S2.
 */
@Composable
fun AppListRow(
    row: AppRow,
    onToggle: (Boolean) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val note = noteText(row.note)
    val dim = !row.installed
    val colors = MaterialTheme.colorScheme
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = modifier.heightIn(min = IsolaLayout.RowMinHeight).clickable(onClick = onOpen),
        leadingContent = { AppIcon(row.key, row.label, installed = row.installed) },
        supportingContent =
            note?.let { text ->
                {
                    Text(
                        text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color =
                            if (row.note ==
                                RowNote.CoreSystemApp
                            ) {
                                IsolaTheme.colors.caution
                            } else {
                                colors.onSurfaceVariant
                            },
                    )
                }
            },
        trailingContent = {
            IsolationSwitch(
                checked = row.isolated,
                onCheckedChange = onToggle,
                label = stringResource(R.string.isolate_cd, row.label),
            )
        },
    ) {
        Text(
            row.label,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = if (dim) colors.onSurfaceVariant else colors.onSurface,
        )
    }
}

/** The 2.1 subtitles: "Photos, Books + 2 folders · 1 export", "Own storage only", and the warnings. */
@Composable
fun noteText(note: RowNote): String? =
    when (note) {
        is RowNote.Sees -> seesText(note)
        RowNote.NotInstalled -> stringResource(R.string.note_not_installed)
        RowNote.CoreSystemApp -> stringResource(R.string.note_core)
        RowNote.NoStoragePermission -> stringResource(R.string.note_no_permission)
        RowNote.None -> null
    }

@Composable
private fun seesText(note: RowNote.Sees): String {
    val dirs =
        when (note.customDirs.size) {
            0 -> null
            1 -> note.customDirs.first()
            else -> englishPlural(R.plurals.note_folders, note.customDirs.size, note.customDirs.size)
        }
    val templates = note.templates.joinToString(", ").ifEmpty { null }
    val sees =
        if (templates != null && dirs != null) {
            stringResource(R.string.note_sees_plus, templates, dirs)
        } else {
            templates ?: dirs ?: stringResource(R.string.note_own_storage)
        }
    return if (note.exports ==
        0
    ) {
        sees
    } else {
        englishPlural(R.plurals.note_exports, note.exports, sees, note.exports)
    }
}

/**
 * The backend banner (addendum F3). *Details* opens S7; outside S7's host the refused,
 * unsupported and not-responding banners have no action.
 */
@Composable
fun BackendBanner(
    condition: BackendCondition,
    engine: Boolean,
    actions: ListActions,
    modifier: Modifier = Modifier,
) {
    val start = BannerAction(stringResource(R.string.action_start), actions.onStart)
    val details = actions.onOpenServer?.let { BannerAction(stringResource(R.string.action_details), it) }
    val (title, subtitle, action) =
        when (condition) {
            BackendCondition.RUNNING -> {
                return
            }

            BackendCondition.STOPPED -> {
                if (engine) {
                    Triple(R.string.banner_engine_stopped_title, R.string.banner_engine_stopped_sub, start)
                } else {
                    Triple(R.string.banner_server_stopped_title, R.string.banner_server_stopped_sub, start)
                }
            }

            BackendCondition.REFUSED -> {
                Triple(R.string.banner_engine_refused_title, R.string.banner_engine_refused_sub, details)
            }

            BackendCondition.UNSUPPORTED -> {
                Triple(R.string.banner_engine_unsupported_title, R.string.banner_engine_unsupported_sub, details)
            }

            BackendCondition.NOT_RESPONDING -> {
                Triple(R.string.banner_engine_not_responding_title, R.string.banner_engine_not_responding_sub, details)
            }

            BackendCondition.STANDBY -> {
                Triple(R.string.banner_engine_standby_title, R.string.banner_engine_standby_sub, details)
            }
        }
    // Standby is the engine's own, deliberate choice: an Info banner, not a Caution one.
    val kind = if (condition == BackendCondition.STANDBY) BannerKind.Info else BannerKind.Caution
    IsolaBanner(kind, stringResource(title), modifier, stringResource(subtitle), action)
}
