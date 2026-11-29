package io.github.nongfsq.isola.data

import android.Manifest
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.core.apps.StorageGrant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * The installed apps for user 0, from PackageManager in the app process (ADR-0001 "App
 * list"): unprivileged, so the list never waits for root. `QUERY_ALL_PACKAGES` makes every
 * package visible.
 *
 * Labels are known from the shown table (the snapshot's) and from [labels], the disk
 * cache, both keyed by package and last update. [load] publishes at once when every label
 * is known; otherwise it loads the missing ones first and publishes once, so rows never
 * re-sort because a package name turned into its label.
 */
class PackageSource(
    private val pm: PackageManager,
    private val labels: LabelCache? = null,
) {
    private val mutableApps = MutableStateFlow<List<InstalledApp>?>(null)

    /** Null until the first load or [seed]. */
    val apps: StateFlow<List<InstalledApp>?> = mutableApps.asStateFlow()

    /** The snapshot's table, shown until [load] answers. */
    fun seed(cached: List<InstalledApp>) {
        mutableApps.compareAndSet(null, cached)
    }

    suspend fun load() {
        val shown = mutableApps.value.orEmpty()
        val apps =
            withContext(Dispatchers.IO) {
                val cache = cached ?: labels?.load().orEmpty().also { cached = it }
                val known = HashMap<String, LabelCache.Entry>(cache.size + shown.size)
                known.putAll(cache)
                for (app in shown) {
                    if (app.label !=
                        app.pkg
                    ) {
                        known[app.pkg] = LabelCache.Entry(app.lastUpdate, app.label)
                    }
                }
                var missing = false
                val list =
                    installed().map { info ->
                        val hit = known[info.packageName]?.takeIf { it.lastUpdate == info.lastUpdateTime }?.label
                        if (hit == null) missing = true
                        toApp(info, hit ?: info.applicationInfo?.loadLabel(pm)?.toString() ?: info.packageName)
                    }
                if (missing || list.size != cache.size) keepLabels(list)
                list
            }
        mutableApps.value = apps
    }

    /** The disk cache as last loaded or saved; read once per process. */
    @Volatile private var cached: Map<String, LabelCache.Entry>? = null

    private fun keepLabels(apps: List<InstalledApp>) {
        val store = labels ?: return
        val entries = apps.associate { it.pkg to LabelCache.Entry(it.lastUpdate, it.label) }
        cached = entries
        store.save(entries)
    }

    private fun installed(): List<PackageInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
        } else {
            @Suppress("DEPRECATION") // The flags overload is API 33+.
            pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        }

    private fun toApp(
        info: PackageInfo,
        label: String,
    ): InstalledApp {
        val app = info.applicationInfo
        return InstalledApp(
            pkg = info.packageName,
            label = label,
            uid = app?.uid ?: -1,
            // No replacement exists for reading it; the rule name depends on it (A3).
            sharedUserId = @Suppress("DEPRECATION") info.sharedUserId,
            system = app != null && app.flags and ApplicationInfo.FLAG_SYSTEM != 0,
            targetSdk = app?.targetSdkVersion ?: 0,
            grants = grants(info),
            firstInstall = info.firstInstallTime,
            lastUpdate = info.lastUpdateTime,
            enabled = app?.enabled != false,
        )
    }

    private fun grants(info: PackageInfo): Set<StorageGrant> {
        val names = info.requestedPermissions ?: return emptySet()
        val flags = info.requestedPermissionsFlags ?: return emptySet()
        val out = HashSet<StorageGrant>()
        for (i in names.indices) {
            if (flags.getOrElse(i) { 0 } and PackageInfo.REQUESTED_PERMISSION_GRANTED == 0) continue
            when (names[i]) {
                Manifest.permission.READ_EXTERNAL_STORAGE -> out += StorageGrant.READ
                Manifest.permission.WRITE_EXTERNAL_STORAGE -> out += StorageGrant.WRITE
                in MEDIA -> out += StorageGrant.MEDIA
            }
        }
        // All files access (A) is an app-op; it comes from the root service in NA3 (ADR-0001).
        return out
    }

    private companion object {
        val MEDIA =
            setOf(
                "android.permission.READ_MEDIA_IMAGES",
                "android.permission.READ_MEDIA_VIDEO",
                "android.permission.READ_MEDIA_AUDIO",
                "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",
            )
    }
}
