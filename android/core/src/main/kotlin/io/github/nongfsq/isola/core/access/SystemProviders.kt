package io.github.nongfsq.isola.core.access

import io.github.nongfsq.isola.core.engine.EngineSnapshot
import io.github.nongfsq.isola.core.sirm.BackendKind

/** Whether the per-app system-providers setting [F1] can apply, and with whose wording. */
public enum class ProvidersSupport {
    /** Storage Isolation (Enhanced mode) redirects the providers to the app's private storage. */
    STORAGE_ISOLATION,

    /** Isola Engine filters them (engine P7, ADR-0008 D2): "see only this app's files and allowed folders". */
    ENGINE,

    /** Isola Engine before P7: the setting is kept in the file but nothing applies it. */
    NOT_AVAILABLE,
}

public object SystemProviders {
    /**
     * The support for [kind]. The engine supports it only once its `status` carries the
     * `mediastore` record ([EngineSnapshot.mediastore]); until then, or while [engine] is
     * unknown, it is [ProvidersSupport.NOT_AVAILABLE]. An unknown backend counts as Storage
     * Isolation, the 2.x default.
     */
    public fun support(
        kind: BackendKind?,
        engine: EngineSnapshot?,
    ): ProvidersSupport =
        when {
            kind != BackendKind.ENGINE -> ProvidersSupport.STORAGE_ISOLATION
            engine?.mediastore != null -> ProvidersSupport.ENGINE
            else -> ProvidersSupport.NOT_AVAILABLE
        }
}
