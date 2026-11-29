package io.github.nongfsq.isola.core.sirm

/** The result of `sirm.sh commit`, read as ADR-0002 "Consequences" says. */
public sealed interface CommitOutcome {
    /** `OK=1`: the file on disk is the bytes sent, and its sha256 is [newSha]. */
    public data class Saved(
        val newSha: String,
        /** `BACKUP=`: the copy of the previous file, or null when there was none. */
        val backup: String?,
    ) : CommitOutcome

    /** `CONFLICT=1`: the file changed since it was read. Nothing was backed up or written. */
    public data object Conflict : CommitOutcome

    /**
     * Any other failure. [written] is true when the reply already had `NEW_SHA=`, the
     * one case where the file did change (sirm-contract §2, exit 1).
     */
    public data class Failed(
        val reason: String,
        val written: Boolean,
    ) : CommitOutcome

    public companion object {
        public fun from(reply: SirmReply): CommitOutcome {
            val newSha = reply["NEW_SHA"]?.takeIf { it.isNotEmpty() }
            return when {
                reply["CONFLICT"] == "1" -> Conflict
                reply.ok && newSha != null -> Saved(newSha, reply["BACKUP"]?.takeIf { it.isNotEmpty() })
                else -> Failed(reply.error ?: "sirm.sh exited with ${reply.exit}", written = newSha != null)
            }
        }
    }
}
