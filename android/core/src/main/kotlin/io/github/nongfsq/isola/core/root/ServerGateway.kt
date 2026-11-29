package io.github.nongfsq.isola.core.root

import io.github.nongfsq.isola.core.backup.BackupList
import io.github.nongfsq.isola.core.sirm.CommitOutcome

/**
 * The root calls of the server sheet, backups and diagnostics (S7, H1, G4/N7), next to
 * [RootGateway]. `:root` implements both over the libsu RootService (AIDL version 2).
 * Same rules as [RootGateway]: suspend calls off the main thread, [RootUnavailableException]
 * when the root process can't be reached, anything it ran comes back as a value.
 */
public interface ServerGateway {
    /**
     * Storage Isolation's server facts: `sirm.sh status` then `sirm.sh loaded`, their
     * `KEY=value` lines one after the other (sirm-contract §5; `LOADED_SOURCE` says whether
     * the loaded count came from logcat, the cache or nowhere).
     */
    public suspend fun legacy(): ExecOutput

    /** The newest backups with their bytes, as `sirm.sh backups` lists them. */
    public suspend fun backups(): BackupList

    /**
     * `sirm.sh restore` semantics through the root side's `RuleWriter`: [path] must be a
     * backup from [backups]; the current file must still have [expectedSha]; the current file
     * is backed up first. A [CommitOutcome.Saved] names that new backup, for Undo.
     */
    public suspend fun restore(
        path: String,
        expectedSha: String,
    ): CommitOutcome

    /**
     * `sirm.sh mounts` semantics: `MOUNT=<pkg> <pid> <root> <state>` from isolad's primary
     * mount records on the engine, else `MOUNT=<pkg> <pid> <source>` from `/proc`; `SKIP=` for
     * names that are not package names.
     */
    public suspend fun mounts(pkgs: List<String>): ExecOutput

    /** N7's report body, assembled in the root process (`DiagnosticsReport`). */
    public suspend fun diagnostics(): String
}
