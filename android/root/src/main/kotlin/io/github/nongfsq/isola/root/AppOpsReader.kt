package io.github.nongfsq.isola.root

import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager

/** The `MANAGE_EXTERNAL_STORAGE` app-op of one package, as an `appops` mode word. */
internal fun interface AppOpsReader {
    fun mode(pkg: String): String
}

/**
 * `cmd appops get <pkg> MANAGE_EXTERNAL_STORAGE`, read as `sirm.sh appinfo` reads `appops get`:
 * the first line starting `MANAGE_EXTERNAL_STORAGE: `, else `default`. One process per package.
 */
internal class CliAppOps(
    private val cmd: String = "/system/bin/cmd",
) : AppOpsReader {
    override fun mode(pkg: String): String {
        val out = ProcessRunner.run(listOf(cmd, "appops", "get", pkg, OP_NAME), timeoutMillis = TIMEOUT_MILLIS)
        return parse(out.stdout.decodeToString())
    }

    companion object {
        const val OP_NAME = "MANAGE_EXTERNAL_STORAGE"
        private const val TIMEOUT_MILLIS = 5_000L
        private val LINE = Regex("^$OP_NAME: ([a-z]*)")

        fun parse(text: String): String =
            text
                .lineSequence()
                .firstNotNullOfOrNull { LINE.find(it)?.groupValues?.get(1) }
                ?.ifEmpty { null } ?: "default"
    }
}

/**
 * AppOpsManager in the root process (ADR-0001 `manageStorageOps`), so no process per package.
 * It reads the raw mode the platform enforces: the uid mode when one is set (Settings' *All
 * files access* sets it), else the package mode. `sirm.sh appinfo` reads only the package
 * line, so the two can differ for an app granted through Settings; this one is right there.
 * Any failure falls back to [fallback] for that package.
 */
internal class PlatformAppOps(
    context: Context,
    private val fallback: AppOpsReader = CliAppOps(),
) : AppOpsReader {
    private val pm: PackageManager = context.packageManager
    private val ops: AppOpsManager? = context.getSystemService(AppOpsManager::class.java)

    override fun mode(pkg: String): String =
        try {
            val uid = pm.getPackageUid(pkg, 0)

            // Deprecated at API 37 for an AttributionSource form that minSdk 30 doesn't have.
            @Suppress("DEPRECATION")
            val raw = ops?.unsafeCheckOpRawNoThrow(OP, uid, pkg)
            raw?.let(::word) ?: fallback.mode(pkg)
        } catch (_: PackageManager.NameNotFoundException) {
            // As `appops get` on an unknown package: no mode line, so `default`.
            "default"
        } catch (_: RuntimeException) {
            fallback.mode(pkg)
        }

    private fun word(mode: Int): String =
        when (mode) {
            AppOpsManager.MODE_ALLOWED -> "allow"
            AppOpsManager.MODE_IGNORED -> "ignore"
            AppOpsManager.MODE_ERRORED -> "deny"
            AppOpsManager.MODE_DEFAULT -> "default"
            AppOpsManager.MODE_FOREGROUND -> "foreground"
            else -> "mode:$mode"
        }

    private companion object {
        /** `AppOpsManager.OPSTR_MANAGE_EXTERNAL_STORAGE`, which the SDK doesn't publish. */
        const val OP = "android:manage_external_storage"
    }
}
