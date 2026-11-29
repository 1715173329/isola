package io.github.nongfsq.isola.core.root

/**
 * One folder from [RootGateway.listDirs]. [path] is relative to the folder that was listed
 * (`Pictures/WeiXin` under `""`, or `WeiXin` under `Pictures`), as `sirm.sh dirs` prints it.
 */
public data class DirEntry(
    val path: String,
    /** The folder has at least one subfolder that isn't hidden. */
    val hasChildren: Boolean,
)

/** [RootGateway.listDirs]: the `sirm.sh dirs` reply, typed (sirm-contract §5). */
public sealed interface DirListing {
    /** The folders, sorted as `sirm.sh dirs` sorts them (byte order). Hidden folders are left out. */
    public data class Ok(
        val entries: List<DirEntry>,
    ) : DirListing

    /** `MISSING=1`: the folder isn't there. */
    public data object Missing : DirListing

    /** The path or the depth was refused before anything was read (`ERROR=`). */
    public data class Refused(
        val reason: String,
    ) : DirListing
}

/**
 * The `MANAGE_EXTERNAL_STORAGE` app-op mode, with the words `appops` prints (`sirm.sh
 * appinfo`'s `MANAGE=<pkg> <mode>`). Only [ALLOW] means All files access.
 */
public enum class ManageMode(
    public val wire: String,
) {
    ALLOW("allow"),
    IGNORE("ignore"),
    DENY("deny"),
    DEFAULT("default"),
    FOREGROUND("foreground"),

    /** A word a later Android may print; not All files access. */
    UNKNOWN(""),
    ;

    public companion object {
        public fun of(wire: String?): ManageMode = entries.firstOrNull { it != UNKNOWN && it.wire == wire } ?: UNKNOWN
    }
}
