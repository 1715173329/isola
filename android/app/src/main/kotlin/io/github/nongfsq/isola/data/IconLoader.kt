package io.github.nongfsq.isola.data

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import io.github.nongfsq.isola.core.apps.InstalledApp
import io.github.nongfsq.isola.ui.components.IconSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * App icons for the rows (ADR-0001 "Icons"), in house and without a dependency:
 * `loadUnbadgedIcon` drawn at the row's pixel size on a small IO pool, kept in a memory
 * [LruCache] and in a disk cache keyed by (package, lastUpdateTime, size), so a cold start
 * decodes small WebP files instead of reaching into every APK. Requests for the same icon
 * share one load. [prefetch] warms the next screen of rows.
 *
 * The disk cache is in `cacheDir/icons`: the system may clear it, which costs only a reload.
 */
class IconLoader(
    private val pm: PackageManager,
    cacheDir: File,
    private val packages: PackageSource,
) : IconSource {
    private val dir = File(cacheDir, "icons")

    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(PARALLEL_LOADS))
    private val inflight = ConcurrentHashMap<String, Deferred<ImageBitmap?>>()
    private val memory =
        object : LruCache<String, ImageBitmap>(MEMORY_BYTES) {
            override fun sizeOf(
                key: String,
                value: ImageBitmap,
            ): Int = value.width * value.height * BYTES_PER_PIXEL
        }

    /** The last app table and its packages by name, rebuilt only when the table changes. */
    @Volatile private var versions: Pair<List<InstalledApp>?, Map<String, Long>> = null to emptyMap()

    override fun cached(
        pkg: String,
        px: Int,
    ): ImageBitmap? = memory.get(key(pkg, px) ?: return null)

    override suspend fun load(
        pkg: String,
        px: Int,
    ): ImageBitmap? {
        val key = key(pkg, px) ?: return null
        memory.get(key)?.let { return it }
        return request(pkg, px, key).await()
    }

    override fun prefetch(
        pkgs: List<String>,
        px: Int,
    ) {
        for (pkg in pkgs) {
            val key = key(pkg, px) ?: continue
            if (memory.get(key) == null) request(pkg, px, key)
        }
    }

    private fun request(
        pkg: String,
        px: Int,
        key: String,
    ): Deferred<ImageBitmap?> =
        // Lazy, then started: the job can't finish (and remove itself) before it is in the map.
        inflight
            .computeIfAbsent(key) {
                scope.async(start = CoroutineStart.LAZY) {
                    try {
                        (readDisk(key) ?: draw(pkg, px)?.also { writeDisk(pkg, key, it) })
                            ?.asImageBitmap()
                            ?.also { memory.put(key, it) }
                    } finally {
                        inflight.remove(key)
                    }
                }
            }.also { it.start() }

    /** `<pkg>@<lastUpdate>@<px>`, or null for a package the table doesn't have. */
    private fun key(
        pkg: String,
        px: Int,
    ): String? {
        val apps = packages.apps.value
        var current = versions
        if (current.first !== apps) {
            current = apps to apps.orEmpty().associate { it.pkg to it.lastUpdate }
            versions = current
        }
        val version = current.second[pkg] ?: return null
        return "$pkg@$version@$px"
    }

    private fun readDisk(key: String): Bitmap? {
        val file = File(dir, "$key.webp")
        return if (file.isFile) BitmapFactory.decodeFile(file.path) else null
    }

    private fun draw(
        pkg: String,
        px: Int,
    ): Bitmap? =
        try {
            val info = pm.getApplicationInfo(pkg, 0)
            info.loadUnbadgedIcon(pm).toBitmap(px, px)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

    /** Writes the icon and drops the package's files for older versions. */
    private fun writeDisk(
        pkg: String,
        key: String,
        bitmap: Bitmap,
    ) {
        try {
            if (!dir.isDirectory && !dir.mkdirs()) return
            val current = key.substringBeforeLast('@') + "@"
            dir.listFiles { f -> f.name.startsWith("$pkg@") && !f.name.startsWith(current) }?.forEach { it.delete() }
            val temp = File(dir, "$key.tmp")
            temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, QUALITY, it) }
            if (!temp.renameTo(File(dir, "$key.webp"))) temp.delete()
        } catch (_: IOException) {
            // A missed write only costs the next cold start this icon's loadUnbadgedIcon.
        }
    }

    private companion object {
        const val PARALLEL_LOADS = 4

        /** About 400 icons at 40 dp on a 3x screen (120 px, 57 KB each). */
        const val MEMORY_BYTES = 24 * 1024 * 1024
        const val BYTES_PER_PIXEL = 4
        const val QUALITY = 100
    }
}
