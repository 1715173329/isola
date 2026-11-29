package io.github.nongfsq.isola.feature.backup

import io.github.nongfsq.isola.core.backup.BackupRow

/** S7's backups: loading, none yet, or the newest rows with what each one changed. */
sealed interface BackupsUi {
    data object Loading : BackupsUi

    data class Rows(
        val rows: List<BackupRow>,
    ) : BackupsUi
}
