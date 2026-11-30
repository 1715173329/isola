package io.github.nongfsq.isola.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.ui.components.GroupCard
import io.github.nongfsq.isola.ui.components.GroupLabel
import io.github.nongfsq.isola.ui.components.IsolaIcons

/** S7's Settings group (addendum G7 item 3). Built by [SettingsRows]; the Compose tests build it directly. */
data class SettingsUi(
    /** "Ask about new apps": the module's notify setting; null until read, and the switch waits. */
    val notify: Boolean?,
    /** A `sirm.sh notify` call is running. */
    val notifyBusy: Boolean = false,
    /** Isola can't post notifications (Android 13+ `POST_NOTIFICATIONS`, or turned off in Settings). */
    val notificationsBlocked: Boolean = false,
    /** Null until read from the preferences. */
    val showSystemApps: Boolean? = null,
    val restartApps: Boolean? = null,
)

data class SettingsActions(
    val onNotify: (Boolean) -> Unit = {},
    val onNotificationSettings: () -> Unit = {},
    val onShowSystemApps: (Boolean) -> Unit = {},
    val onRestartApps: (Boolean) -> Unit = {},
)

/**
 * "Ask about new apps", "Show system apps", "Restart apps after a change", each a stock
 * `Switch` (addendum B3) on a row that toggles as a whole. While the notify setting is on and
 * notifications are blocked, its row says so, with **Settings** (G7 state table).
 */
@Composable
fun SettingsSection(
    ui: SettingsUi,
    actions: SettingsActions,
) {
    Column {
        GroupLabel(stringResource(R.string.label_settings))
        GroupCard {
            val blocked = ui.notify == true && ui.notificationsBlocked
            SwitchRow(
                title = stringResource(R.string.setting_notify),
                checked = ui.notify == true,
                enabled = ui.notify != null && !ui.notifyBusy,
                onChange = actions.onNotify,
                supporting =
                    if (blocked) {
                        { Blocked(actions.onNotificationSettings) }
                    } else {
                        null
                    },
            )
            SwitchRow(
                title = stringResource(R.string.setting_system_apps),
                checked = ui.showSystemApps == true,
                enabled = ui.showSystemApps != null,
                onChange = actions.onShowSystemApps,
            )
            SwitchRow(
                title = stringResource(R.string.setting_restart_apps),
                checked = ui.restartApps == true,
                enabled = ui.restartApps != null,
                onChange = actions.onRestartApps,
            )
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
    supporting: (@Composable () -> Unit)? = null,
) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        supportingContent = supporting,
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
    ) { Text(title) }
}

@Composable
private fun Blocked(onSettings: () -> Unit) {
    Column {
        Text(stringResource(R.string.setting_notify_blocked))
        // The button's text lines up with the subtitle above it.
        TextButton(
            onClick = onSettings,
            contentPadding = PaddingValues(horizontal = 12.dp),
            modifier = Modifier.offset(x = (-12).dp).heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.action_notification_settings)) }
    }
}

/** G7 item 6: a text row that opens S9. */
@Composable
fun LicencesRow(onOpen: () -> Unit) {
    GroupCard {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            trailingContent = {
                Icon(IsolaIcons.Chevron, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onOpen),
        ) { Text(stringResource(R.string.licences_title)) }
    }
}
