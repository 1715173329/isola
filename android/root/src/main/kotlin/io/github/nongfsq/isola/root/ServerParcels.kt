package io.github.nongfsq.isola.root

import io.github.nongfsq.isola.core.backup.BackupEntry
import io.github.nongfsq.isola.core.backup.BackupList

// The version 2 parcelables to :core's types (Parcels.kt has version 1's).

internal fun BackupsBlob.toList(): BackupList =
    BackupList(
        entries.orEmpty().map { BackupEntry(it.path ?: "", it.size, it.mtime, it.bytes) },
        total,
        error,
    )
