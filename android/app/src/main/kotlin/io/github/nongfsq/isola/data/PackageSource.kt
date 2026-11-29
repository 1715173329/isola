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
 * [load] publishes twice: first with the labels it already knows (from the snapshot,
 * keyed by package and last update), then with every label loaded. NA3.a adds the
 * changed-packages refresh, the runtime receiver and the disk label cache.
 */
class PackageSource(
    private val pm: PackageManager,
) {
    private val mutableApps = MutableStateFlow<List<InstalledApp>?>(null)

    /** Null until the first load or [seed]. */
    val apps: StateFlow<List<InstalledApp>?> = mutableApps.asStateFlow()

    /** The snapshot's table, shown until [load] answers. */
    fun seed(cached: List<InstalledApp>) {
        mutableApps.compareAndSet(null, cached)
    }

    suspend fun load() {
        val known = mutableApps.value.orEmpty().associateBy { it.pkg }
        val packages = withContext(Dispatchers.IO) { installed() }
        val first =
            packages.map { info ->
                val label = known[info.packageName]?.takeIf { it.lastUpdate == info.lastUpdateTime }?.label
                toApp(info, label ?: info.packageName)
            }
        mutableApps.value = first
        if (first.none { it.label == it.pkg }) return
        mutableApps.value =
            withContext(Dispatchers.IO) {
                packages.zip(first) { info, app ->
                    if (app.label !=
                        app.pkg
                    ) {
                        app
                    } else {
                        app.copy(label = info.applicationInfo?.loadLabel(pm)?.toString() ?: app.pkg)
                    }
                }
            }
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
