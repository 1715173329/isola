package io.github.nongfsq.isola.core.engine

/**
 * Engine versions, compared the way `sirm.sh`'s `ver_ge` compares them: the first three
 * dot-separated parts as numbers, a missing or non-numeric part as 0.
 */
public object EngineVersion {
    /** The first version with the `engine` record's `pending` key and `isolad start` (CONTROL-API §3). */
    public const val PENDING_AND_START: String = "0.2.0"

    private const val PARTS = 3

    /** True when [version] is [min] or later. A null [version] is never late enough. */
    public fun atLeast(
        version: String?,
        min: String,
    ): Boolean {
        if (version == null) return false
        val a = parts(version)
        val b = parts(min)
        val diff = a.indices.firstOrNull { a[it] != b[it] } ?: return true
        return a[diff] > b[diff]
    }

    private fun parts(version: String): List<Long> {
        val split = version.split('.')
        return List(PARTS) { i -> split.getOrNull(i)?.takeWhile(Char::isDigit)?.toLongOrNull() ?: 0L }
    }
}
