package io.github.nongfsq.isola.core.apps

/** Storage access an app holds, from its granted permissions (ADR-0001 "App list"). */
public enum class StorageGrant(
    public val letter: Char,
) {
    /** `READ_EXTERNAL_STORAGE`. */
    READ('R'),

    /** `WRITE_EXTERNAL_STORAGE`. */
    WRITE('W'),

    /** Any `READ_MEDIA_*`. */
    MEDIA('M'),

    /** All files access (`MANAGE_EXTERNAL_STORAGE` app-op allowed). */
    ALL_FILES('A'),
}

/** What the permission label says (S2) and whether the row warns (S1). */
public enum class StorageKind {
    ALL,
    READ_WRITE,
    READ,
    MEDIA,
    NONE,
}

/**
 * One installed package for user 0, as PackageManager reports it in the app process.
 * [label] can be the package name until the real label has loaded. [enabled] is false for
 * a package the user or the system disabled (`ApplicationInfo.enabled`).
 */
public data class InstalledApp(
    val pkg: String,
    val label: String,
    val uid: Int,
    val sharedUserId: String?,
    val system: Boolean,
    val targetSdk: Int,
    val grants: Set<StorageGrant>,
    val firstInstall: Long,
    val lastUpdate: Long,
    val enabled: Boolean = true,
) {
    /** The rule's `package_name`: `shared-<sharedUserId>` for a shared-UID app (A3). */
    val ruleName: String get() = sharedUserId?.let { "$SHARED_PREFIX$it" } ?: pkg

    /** The 2.1 WebUI's `permKind`. */
    val storageKind: StorageKind
        get() =
            when {
                StorageGrant.ALL_FILES in grants -> {
                    StorageKind.ALL
                }

                StorageGrant.READ in grants && (StorageGrant.WRITE in grants || targetSdk < SCOPED_STORAGE_SDK) -> {
                    StorageKind.READ_WRITE
                }

                StorageGrant.READ in grants -> {
                    StorageKind.READ
                }

                StorageGrant.MEDIA in grants -> {
                    StorageKind.MEDIA
                }

                else -> {
                    StorageKind.NONE
                }
            }

    /** A system package that isolating would likely break (the 2.1 list, plus core uids). */
    val critical: Boolean get() = pkg in CRITICAL || (system && uid < FIRST_APPLICATION_UID)

    public companion object {
        public const val SHARED_PREFIX: String = "shared-"
        private const val SCOPED_STORAGE_SDK = 30
        private const val FIRST_APPLICATION_UID = 10_000

        /** Packages the 2.1 WebUI marks as core system apps. */
        public val CRITICAL: Set<String> =
            setOf(
                "android",
                "com.android.systemui",
                "com.android.phone",
                "com.android.shell",
                "com.android.settings",
                "com.google.android.gms",
                "com.google.android.gsf",
                "com.android.vending",
                "com.android.providers.media",
                "com.android.providers.media.module",
                "com.google.android.providers.media.module",
                "com.android.providers.downloads",
                "com.android.externalstorage",
                "com.android.mtp",
                "com.google.android.documentsui",
                "com.android.documentsui",
            )
    }
}
