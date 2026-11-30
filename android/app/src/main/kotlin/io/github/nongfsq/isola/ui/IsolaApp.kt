package io.github.nongfsq.isola.ui

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.rememberNavController
import io.github.nongfsq.isola.R
import io.github.nongfsq.isola.core.sirm.BackendKind
import io.github.nongfsq.isola.data.AppContainer
import io.github.nongfsq.isola.data.RulesController
import io.github.nongfsq.isola.data.RulesEvent
import io.github.nongfsq.isola.data.RulesPhase
import io.github.nongfsq.isola.feature.server.NoRuleFileScreen
import io.github.nongfsq.isola.feature.server.ServerSheetHost
import io.github.nongfsq.isola.ui.components.FullScreenState
import io.github.nongfsq.isola.ui.components.IsolaSnackbarHost
import io.github.nongfsq.isola.ui.components.IsolaSnackbarState
import io.github.nongfsq.isola.ui.components.LocalIconSource
import io.github.nongfsq.isola.ui.components.LocalIsolaSnackbar
import io.github.nongfsq.isola.ui.components.SnackbarMessage
import io.github.nongfsq.isola.ui.nav.IsolaNavHost
import io.github.nongfsq.isola.ui.nav.Routes
import io.github.nongfsq.isola.ui.theme.IsolaTheme
import kotlinx.coroutines.launch

/**
 * The app's root: S8 or S8b when they apply (they replace the whole content, addendum G),
 * otherwise the navigation host. The one snackbar host lives here, above the navigation
 * bar and the IME, so feedback survives moving between screens.
 */
@Composable
fun IsolaApp(container: AppContainer) {
    val state by container.rules.state.collectAsStateWithLifecycle()
    val snackbar = remember { IsolaSnackbarState() }
    val resources = LocalResources.current
    LaunchedEffect(container.rules) {
        container.rules.events.collect { event -> snackbar.show(feedback(event, resources, container.rules)) }
    }
    Box(Modifier.fillMaxSize().background(IsolaTheme.colors.page)) {
        when (val phase = state.phase) {
            // Roadmap S4: the engine runs without a rule file, so offer to create one.
            RulesPhase.NoFile if state.engineBackend -> {
                NoRuleFileScreen(container)
            }

            RulesPhase.NoFile -> {
                CheckAgain(container, R.string.missing_title, stringResource(R.string.missing_line))
            }

            is RulesPhase.Invalid -> {
                CheckAgain(container, R.string.missing_title, stringResource(R.string.invalid_line, phase.reason))
            }

            is RulesPhase.NoRoot -> {
                CheckAgain(container, R.string.noroot_title, stringResource(R.string.noroot_line))
            }

            else -> {
                CompositionLocalProvider(
                    LocalIconSource provides container.icons,
                    LocalIsolaSnackbar provides snackbar,
                ) {
                    // One controller for both, so the sheet's Licences row can open S9 (NA3.d).
                    val nav = rememberNavController()
                    ServerSheetHost(container, onOpenLicences = { nav.navigate(Routes.LICENCES) }) {
                        IsolaNavHost(container, nav = nav)
                    }
                }
            }
        }
        IsolaSnackbarHost(
            snackbar,
            Modifier
                .align(
                    Alignment.BottomCenter,
                ).windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
        )
    }
}

@Composable
private fun CheckAgain(
    container: AppContainer,
    title: Int,
    line: String,
) {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    FullScreenState(
        title = stringResource(title),
        line = line,
        checking = checking,
        onButton = {
            checking = true
            scope.launch {
                container.checkAgain().join()
                checking = false
            }
        },
    )
}

/** The 2.1 snackbar texts for each event, with **Undo** or **Retry** where the design asks. */
private fun feedback(
    event: RulesEvent,
    res: Resources,
    rules: RulesController,
): SnackbarMessage =
    when (event) {
        is RulesEvent.Changed -> {
            val text =
                when (event.savedOnly) {
                    null -> event.message
                    BackendKind.ENGINE -> res.getString(R.string.msg_saved_engine, event.message)
                    BackendKind.STORAGE_ISOLATION -> res.getString(R.string.msg_saved_server, event.message)
                }
            SnackbarMessage(text, res.getString(R.string.action_undo), rules::undo)
        }

        RulesEvent.Undone -> {
            SnackbarMessage(res.getString(R.string.msg_undone))
        }

        RulesEvent.Conflict -> {
            SnackbarMessage(res.getString(R.string.msg_conflict))
        }

        is RulesEvent.Notice -> {
            SnackbarMessage(event.text, event.action, event.onAction)
        }

        is RulesEvent.Failed -> {
            SnackbarMessage(
                res.getString(R.string.msg_failed, event.reason),
                res.getString(R.string.action_retry),
                rules::retry,
            )
        }
    }
