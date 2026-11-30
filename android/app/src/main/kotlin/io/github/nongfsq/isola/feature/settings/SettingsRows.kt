package io.github.nongfsq.isola.feature.settings

import android.Manifest
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.nongfsq.isola.feature.list.ListPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The two app preferences of S7's Settings group; null until read from disk. */
data class AppPrefsUi(
    val showSystemApps: Boolean? = null,
    val restartApps: Boolean? = null,
)

/**
 * "Show system apps" ([ListPrefs.systemApps], S1's filter preference, so S1 follows at once)
 * and "Restart apps after a change" ([SettingsPrefs]). Reads and writes run off the main thread,
 * writes one at a time and in order.
 */
class SettingsViewModel(
    app: Application,
) : ViewModel() {
    private val list = ListPrefs(app)
    private val settings = SettingsPrefs(app)
    private val writes = Dispatchers.IO.limitedParallelism(1)
    private val mutable = MutableStateFlow(AppPrefsUi())
    val prefs: StateFlow<AppPrefsUi> = mutable.asStateFlow()

    init {
        viewModelScope.launch {
            mutable.value = withContext(writes) { AppPrefsUi(list.systemApps, settings.restartApps) }
        }
    }

    fun setShowSystemApps(on: Boolean) {
        mutable.update { it.copy(showSystemApps = on) }
        viewModelScope.launch(writes) { list.systemApps = on }
    }

    fun setRestartApps(on: Boolean) {
        mutable.update { it.copy(restartApps = on) }
        viewModelScope.launch(writes) { settings.restartApps = on }
    }
}

/**
 * S7's Settings group, wired: [notify] and [onSetNotify] are the module setting (the server
 * sheet reads and writes it); turning it on asks for `POST_NOTIFICATIONS` first on Android
 * 13+, and whatever the answer, the setting is turned on (the row then says notifications are
 * off, with **Settings**). Whether notifications are blocked is checked again on every resume.
 */
@Composable
fun SettingsRows(
    notify: Boolean?,
    notifyBusy: Boolean,
    onSetNotify: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val vm: SettingsViewModel = viewModel { SettingsViewModel(context.applicationContext as Application) }
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    var blocked by remember { mutableStateOf(notificationsBlocked(context)) }
    LifecycleResumeEffect(Unit) {
        blocked = notificationsBlocked(context)
        onPauseOrDispose {}
    }
    val ask =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            blocked = notificationsBlocked(context)
            onSetNotify(true)
        }
    SettingsSection(
        SettingsUi(notify, notifyBusy, blocked, prefs.showSystemApps, prefs.restartApps),
        SettingsActions(
            onNotify = { on ->
                if (on &&
                    needsPermission(context)
                ) {
                    ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    onSetNotify(on)
                }
            },
            onNotificationSettings = { openNotificationSettings(context) },
            onShowSystemApps = vm::setShowSystemApps,
            onRestartApps = vm::setRestartApps,
        ),
    )
}

private fun notificationsBlocked(context: Context): Boolean =
    !NotificationManagerCompat.from(context).areNotificationsEnabled()

private fun needsPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED

private fun openNotificationSettings(context: Context) {
    val intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No settings screen for it on this build: nothing to open.
    }
}
