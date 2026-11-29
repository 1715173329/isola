package io.github.nongfsq.isola.core.access

import io.github.nongfsq.isola.core.engine.EngineSnapshot
import io.github.nongfsq.isola.core.engine.MediaStoreInfo
import io.github.nongfsq.isola.core.engine.MediaStoreState
import io.github.nongfsq.isola.core.sirm.BackendKind

/**
 * Why the engine's MediaStore filter doesn't apply an app's *Isolated* setting yet
 * (CONTROL-API §3a). [NONE] when it does, or when nothing asks it to.
 */
public enum class FilterNote {
    NONE,

    /** `off`, `pending`: it loads at the next MediaProvider start, such as the next boot. */
    NEXT_START,

    /** `off`, `install-failed`: MediaProvider runs unchanged. */
    FAILED,

    /** `disabled`, `kill-switch`: someone turned the filter off. */
    KILL_SWITCH,

    /** `disabled`, `crash-loop`: MediaProvider died twice with it; off until reboot or reset. */
    CRASH_LOOP,

    /** `disabled`, `denylist`: MediaProvider is on Magisk's enforced DenyList. */
    DENYLIST,

    /** A state or reason this app doesn't know: not applied, shown as such. */
    UNKNOWN,
}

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

    /**
     * The filter's note for an app whose setting is [mode], on the engine. Only an app the
     * filter should cover gets one: [ProviderMode.ISOLATED], or [ProviderMode.DEFAULT] while
     * the global switch is on. `off` with `not-enabled` can't hold for such an app once the
     * engine has re-read the file, so it reads as [FilterNote.NEXT_START].
     */
    public fun note(
        media: MediaStoreInfo?,
        mode: ProviderMode,
    ): FilterNote {
        val wanted = mode == ProviderMode.ISOLATED || (mode == ProviderMode.DEFAULT && media?.switch == true)
        if (media == null || !wanted) return FilterNote.NONE
        return when (media.state) {
            MediaStoreState.ON -> FilterNote.NONE
            MediaStoreState.OFF -> offNote(media.reason)
            MediaStoreState.DISABLED -> disabledNote(media.reason)
            MediaStoreState.UNKNOWN -> FilterNote.UNKNOWN
        }
    }

    private fun offNote(reason: String?): FilterNote =
        when (reason) {
            MediaStoreInfo.PENDING, MediaStoreInfo.NOT_ENABLED -> FilterNote.NEXT_START
            MediaStoreInfo.INSTALL_FAILED -> FilterNote.FAILED
            else -> FilterNote.UNKNOWN
        }

    private fun disabledNote(reason: String?): FilterNote =
        when (reason) {
            MediaStoreInfo.KILL_SWITCH -> FilterNote.KILL_SWITCH
            MediaStoreInfo.CRASH_LOOP -> FilterNote.CRASH_LOOP
            MediaStoreInfo.DENYLIST -> FilterNote.DENYLIST
            else -> FilterNote.UNKNOWN
        }
}
