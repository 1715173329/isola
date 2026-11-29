package io.github.nongfsq.isola.core.access

import io.github.nongfsq.isola.core.sirm.SirmReply

/**
 * The running processes of a rule's apps, and how many of them are isolated: the S2 status
 * line [G1], from a `sirm.sh mounts` reply (`MOUNT=` lines, sirm-contract §5).
 */
public data class MountCount(
    val processes: Int,
    val isolated: Int,
) {
    public companion object {
        private const val STATE_FIELD = 3
        private const val ROOT_FIELD = 2

        /**
         * As the 2.1 WebUI's `refreshLive` reads it: one process per `MOUNT=` line; on the engine
         * (`<pkg> <pid> <root> <state>`) a process is isolated when its state is `isolated`; on
         * Storage Isolation (`<pkg> <pid> <source>`) when the source is under `/Android/data/`.
         * Null when the call failed.
         */
        public fun of(reply: SirmReply): MountCount? {
            if (!reply.succeeded) return null
            val records = reply.all("MOUNT").map { it.split(' ') }
            val isolated =
                records.count { r ->
                    r.getOrNull(STATE_FIELD)?.let { it == "isolated" }
                        ?: r.drop(ROOT_FIELD).joinToString(" ").contains("/Android/data/")
                }
            return MountCount(records.size, isolated)
        }
    }
}
