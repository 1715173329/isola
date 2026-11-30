package io.github.nongfsq.isola.feature.list

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.nongfsq.isola.core.apps.InstalledApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * The filter menu's choices, kept across restarts (2.1 kept them in its prefs) in the app's
 * private shared preferences, which never leave the phone (`res/xml`). Call off the main thread.
 */
class ListPrefs(
    context: Context,
) {
    private val prefs = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun load(): ListOptions {
        val d = ListOptions()
        return ListOptions(
            userApps = prefs.getBoolean(USER, d.userApps),
            systemApps = prefs.getBoolean(SYSTEM, d.systemApps),
            isolated = prefs.getBoolean(ISOLATED, d.isolated),
            notIsolated = prefs.getBoolean(NOT_ISOLATED, d.notIsolated),
            disabledApps = prefs.getBoolean(DISABLED, d.disabledApps),
            noPermission = prefs.getBoolean(NO_PERMISSION, d.noPermission),
            scopedApps = prefs.getBoolean(SCOPED, d.scopedApps),
            sort = SortOrder.entries.firstOrNull { it.name == prefs.getString(SORT, null) } ?: d.sort,
        )
    }

    fun save(options: ListOptions) {
        prefs.edit {
            putBoolean(USER, options.userApps)
            putBoolean(SYSTEM, options.systemApps)
            putBoolean(ISOLATED, options.isolated)
            putBoolean(NOT_ISOLATED, options.notIsolated)
            putBoolean(DISABLED, options.disabledApps)
            putBoolean(NO_PERMISSION, options.noPermission)
            putBoolean(SCOPED, options.scopedApps)
            putString(SORT, options.sort.name)
        }
    }

    /**
     * "Show system apps": the filter menu's *System apps* and S7's switch (NA3.d) are this one
     * preference, so changing either shows in the other.
     */
    var systemApps: Boolean
        get() = prefs.getBoolean(SYSTEM, ListOptions().systemApps)
        set(value) = prefs.edit { putBoolean(SYSTEM, value) }

    /**
     * Calls [onChange] on the main thread whenever [systemApps] changes, until closed. The
     * returned object holds the listener (preferences keep only a weak reference to it).
     */
    fun watchSystemApps(onChange: (Boolean) -> Unit): AutoCloseable {
        val listener =
            SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
                if (key == SYSTEM) onChange(p.getBoolean(SYSTEM, ListOptions().systemApps))
            }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return AutoCloseable { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private companion object {
        const val NAME = "list"
        const val USER = "user_apps"
        const val SYSTEM = "system_apps"
        const val ISOLATED = "isolated"
        const val NOT_ISOLATED = "not_isolated"
        const val DISABLED = "disabled_apps"
        const val NO_PERMISSION = "no_permission"
        const val SCOPED = "scoped_apps"
        const val SORT = "sort"
    }
}

/**
 * The known user apps for [NewApps]: one package per line in app-private `filesDir`,
 * written by temp file and rename. Null means never recorded. Call off the main thread.
 */
class KnownApps(
    dir: File,
) {
    private val file = File(dir, FILE_NAME)
    private val temp = File(dir, "$FILE_NAME.tmp")

    fun load(): Set<String>? =
        try {
            if (file.isFile) file.readLines().filterTo(HashSet()) { it.isNotBlank() } else null
        } catch (_: IOException) {
            null
        }

    fun save(known: Set<String>) {
        try {
            temp.writeText(known.sorted().joinToString("\n", postfix = "\n"))
            if (!temp.renameTo(file)) temp.delete()
        } catch (_: IOException) {
            temp.delete()
        }
    }

    private companion object {
        const val FILE_NAME = "known-apps-v1.txt"
    }
}

/**
 * The known-app set behind S1's *New* group, kept in step with the app table and the rules
 * ([NewApps]) and saved off the main thread. [known] stays null until the disk read is
 * done; then it is the stored set, or null when none was ever recorded, until the first
 * app table records one.
 */
class NewAppTracker(
    private val store: KnownApps,
    private val scope: CoroutineScope,
) {
    private val mutableKnown = MutableStateFlow<Set<String>?>(null)
    val known: StateFlow<Set<String>?> = mutableKnown.asStateFlow()
    private val loaded = MutableStateFlow(false)

    /** Reads the stored set; call once. [track] waits for it. */
    suspend fun load() {
        mutableKnown.value = withContext(Dispatchers.IO) { store.load() }
        loaded.value = true
    }

    /** Records the known apps (and prunes removed ones) whenever the app table or the rule names change. */
    fun track(
        apps: Flow<List<InstalledApp>>,
        ruleNames: Flow<Set<String>?>,
    ) {
        combine(apps, ruleNames.distinctUntilChanged(), loaded) { list, names, ready -> Triple(list, names, ready) }
            .onEach { (list, names, ready) ->
                // Wait for the disk read and for a rule file, so an app with a rule is never flagged.
                if (ready && names != null) save(NewApps.next(mutableKnown.value, list, names))
            }.launchIn(scope)
    }

    /** Dismissed or isolated: these packages are no longer new. */
    fun remember(pkgs: Collection<String>) {
        val current = mutableKnown.value ?: return
        if (!current.containsAll(pkgs)) save(current + pkgs)
    }

    private fun save(next: Set<String>) {
        if (next == mutableKnown.value) return
        mutableKnown.value = next
        scope.launch(Dispatchers.IO) { store.save(next) }
    }
}
