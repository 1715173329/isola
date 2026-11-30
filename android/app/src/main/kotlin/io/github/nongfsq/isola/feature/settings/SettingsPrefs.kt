package io.github.nongfsq.isola.feature.settings

import android.content.Context
import androidx.core.content.edit

/**
 * The app's own S7 settings, in its private shared preferences (they never leave the phone,
 * `res/xml`). "Show system apps" is not here: it is S1's filter preference
 * (`ListPrefs.systemApps`). Call off the main thread.
 */
class SettingsPrefs(
    context: Context,
) {
    private val prefs = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    /** "Restart apps after a change"; on by default, as in 2.1. */
    var restartApps: Boolean
        get() = prefs.getBoolean(RESTART_APPS, true)
        set(value) = prefs.edit { putBoolean(RESTART_APPS, value) }

    private companion object {
        const val NAME = "settings"
        const val RESTART_APPS = "restart_apps"
    }
}
