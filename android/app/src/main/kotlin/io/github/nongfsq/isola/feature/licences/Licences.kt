package io.github.nongfsq.isola.feature.licences

import android.content.res.AssetManager
import java.io.IOException

/**
 * One dependency on S9: a Maven group that ships in the APK, its licence, and its modules as
 * `module version`. The build writes them from the resolved runtime classpath
 * (`generate<Variant>Licences`, which fails on a group without a licence entry).
 */
data class LicenceGroup(
    val group: String,
    val licence: String,
    val modules: List<String>,
)

/** What S9 shows: the groups in order, then each licence's text once. */
sealed interface LicencesUi {
    data object Loading : LicencesUi

    data class Ready(
        val groups: List<LicenceGroup>,
        /** Licence id (`Apache-2.0`) to its full text. */
        val texts: Map<String, String>,
    ) : LicencesUi
}

/** Reads and parses the generated `assets/licences/`. */
object Licences {
    const val DIR: String = "licences"

    /** `index.tsv`: one line per group, tab-separated: group, licence, then `module version` pairs. */
    fun parse(index: String): List<LicenceGroup> =
        index
            .lineSequence()
            .filter { it.isNotBlank() }
            .map { line ->
                val parts = line.split('\t')
                LicenceGroup(parts[0], parts.getOrElse(1) { "" }, parts.drop(2))
            }.toList()

    /** Off the main thread. An APK built without the task shows an empty screen, not a crash. */
    fun load(assets: AssetManager): LicencesUi.Ready {
        val groups =
            try {
                parse(assets.open("$DIR/index.tsv").bufferedReader().use { it.readText() })
            } catch (_: IOException) {
                emptyList()
            }
        val texts =
            groups
                .map { it.licence }
                .distinct()
                .mapNotNull { id ->
                    try {
                        id to
                            assets
                                .open("$DIR/$id.txt")
                                .bufferedReader()
                                .use { it.readText() }
                                .trim('\n')
                    } catch (_: IOException) {
                        null
                    }
                }.toMap()
        return LicencesUi.Ready(groups, texts)
    }
}
