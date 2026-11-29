package io.github.nongfsq.isola.feature.exports

/**
 * The folders S6 offers: NA3.b's `RootGateway.listDirs(path, depth): DirListing`
 * (sirm.sh `dirs`), as paths relative to [rel]; null when [rel] doesn't exist. Until that call
 * is merged, [None] lists nothing and the pickers say "No folders." After the merge the
 * control centre passes, in IsolaNavHost:
 *
 * ```
 * FolderSource { rel, depth ->
 *     when (val l = container.root.listDirs(rel, depth)) {
 *         is DirListing.Ok -> l.entries.map { it.path }
 *         DirListing.Missing -> null
 *         is DirListing.Refused -> emptyList()
 *     }
 * }
 * ```
 *
 * A [io.github.nongfsq.isola.core.root.RootUnavailableException] from it shows as no folders.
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
