package io.github.nongfsq.isola.feature.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.sirm.BackendCondition
import io.github.nongfsq.isola.data.RulesState
import io.github.nongfsq.isola.ui.components.BannerAction
import io.github.nongfsq.isola.ui.components.BannerKind
import io.github.nongfsq.isola.ui.components.IsolaBanner
import io.github.nongfsq.isola.ui.components.IsolaLayout
import io.github.nongfsq.isola.ui.components.PillState

/** The rules' state as S2 and S3 show it: the pill and what the page banners need. */
data class PageStatus(
    val pill: PillState? = null,
    val engine: Boolean = false,
    val changedElsewhere: Boolean = false,
    /** Set when the live backend can't apply rules now: the backend banner. */
    val backend: BackendCondition? = null,
    /** The engine is turned off and stops at the next reboot, but still isolates (engine 0.2.0). */
    val enginePending: Boolean = false,
) {
    companion object {
        fun of(s: RulesState): PageStatus =
            PageStatus(
                pill = s.pill,
                engine = s.engineBackend,
                changedElsewhere = s.changedElsewhere,
                backend = s.backend?.takeIf { s.live && !it.running }?.condition,
                enginePending = s.live && s.engineBackend && s.backend?.pending != null,
            )
    }
}

/** One in-page notice, before it is drawn (addendum F3). */
data class PageBanner(
    val kind: BannerKind,
    val title: Int,
    val subtitle: Int? = null,
    val action: Int? = null,
    val onAction: (() -> Unit)? = null,
)

/**
 * The page-level banners in the addendum's order (changed elsewhere, then the backend), for
 * S2 and S3. Screens add their own after these; [PageBannerStack] shows the first two.
 */
fun pageBanners(
    status: PageStatus,
    onReload: () -> Unit,
    onStart: () -> Unit,
): List<PageBanner> =
    buildList {
        if (status.changedElsewhere) {
            add(
                PageBanner(
                    BannerKind.Caution,
                    R.string.banner_changed_title,
                    R.string.banner_changed_sub,
                    R.string.action_reload,
                    onReload,
                ),
            )
        }
        backendBanner(status.backend, status.engine, onStart)?.let(::add)
        if (status.enginePending && status.backend == null) {
            add(PageBanner(BannerKind.Info, R.string.banner_engine_pending_title, R.string.banner_engine_pending_sub))
        }
    }

private fun backendBanner(
    backend: BackendCondition?,
    engine: Boolean,
    onStart: () -> Unit,
): PageBanner? =
    when (backend) {
        null, BackendCondition.RUNNING -> {
            null
        }

        BackendCondition.STOPPED -> {
            val title = if (engine) R.string.banner_engine_stopped_title else R.string.banner_server_stopped_title
            val sub = if (engine) R.string.banner_engine_stopped_sub else R.string.banner_server_stopped_sub
            PageBanner(BannerKind.Caution, title, sub, R.string.action_start, onStart)
        }

        BackendCondition.REFUSED -> {
            PageBanner(BannerKind.Caution, R.string.banner_engine_refused_title, R.string.banner_engine_refused_sub)
        }

        BackendCondition.UNSUPPORTED -> {
            PageBanner(
                BannerKind.Caution,
                R.string.banner_engine_unsupported_title,
                R.string.banner_engine_unsupported_sub,
            )
        }

        BackendCondition.NOT_RESPONDING -> {
            PageBanner(
                BannerKind.Caution,
                R.string.banner_engine_not_responding_title,
                R.string.banner_engine_not_responding_sub,
            )
        }

        BackendCondition.STANDBY -> {
            PageBanner(BannerKind.Info, R.string.banner_engine_standby_title, R.string.banner_engine_standby_sub)
        }
    }

/** At most two banners at once (addendum F3), stacked 8 dp apart. */
@Composable
fun PageBannerStack(
    banners: List<PageBanner>,
    modifier: Modifier = Modifier,
) {
    if (banners.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(IsolaLayout.Tight)) {
        for (b in banners.take(MAX_BANNERS)) {
            val label = b.action?.let { stringResource(it) }
            IsolaBanner(
                kind = b.kind,
                title = stringResource(b.title),
                subtitle = b.subtitle?.let { stringResource(it) },
                action = if (label != null && b.onAction != null) BannerAction(label, b.onAction) else null,
            )
        }
    }
}

private const val MAX_BANNERS = 2
