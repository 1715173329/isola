package io.github.nongfsq.isola.feature.exports

/**
 * The folders S6 offers: `listDirs(rel, depth)` on the root side (NA3.b's call), as paths
 * relative to [rel]; null when [rel] doesn't exist. The control centre wires the real one in
 * once `listDirs` is merged; until then [None] lists nothing and the pickers say "No folders."
 */
fun interface FolderSource {
    suspend fun list(
        rel: String,
        depth: Int,
    ): List<String>?

    companion object {
        val None: FolderSource = FolderSource { _, _ -> emptyList() }
    }
}
