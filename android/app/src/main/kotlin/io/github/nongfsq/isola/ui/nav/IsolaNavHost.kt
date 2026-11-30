package io.github.nongfsq.isola.ui.nav

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.nongfsq.isola.core.access.MountCount
import io.github.nongfsq.isola.core.root.DirListing
import io.github.nongfsq.isola.core.sirm.SirmReply
import io.github.nongfsq.isola.data.AppContainer
import io.github.nongfsq.isola.feature.app.AppPageNav
import io.github.nongfsq.isola.feature.app.AppPageScreen
import io.github.nongfsq.isola.feature.app.MountCheck
import io.github.nongfsq.isola.feature.app.ProcessCount
import io.github.nongfsq.isola.feature.exports.ExportsScreen
import io.github.nongfsq.isola.feature.exports.FolderSource
import io.github.nongfsq.isola.feature.folders.FoldersScreen
import io.github.nongfsq.isola.feature.licences.LicencesScreen
import io.github.nongfsq.isola.feature.list.ListScreen
import io.github.nongfsq.isola.ui.theme.IsolaMotion
import io.github.nongfsq.isola.ui.theme.IsolaTheme

/** One activity, Navigation Compose, with the addendum's screen motion (I2) and none under reduced motion (I3). */
@Composable
fun IsolaNavHost(
    container: AppContainer,
    modifier: Modifier = Modifier,
    nav: NavHostController = rememberNavController(),
) {
    val reduced = IsolaTheme.reducedMotion
    val slide = with(LocalDensity.current) { 16.dp.roundToPx() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val motion = ScreenMotion(reduced, if (rtl) -slide else slide)
    // A new-app notification's page (F4): open it over the list.
    val request by container.requests.state.collectAsStateWithLifecycle()
    LaunchedEffect(request) {
        val r = request?.takeIf { !it.opened } ?: return@LaunchedEffect
        nav.navigate(Routes.app(r.pkg)) { launchSingleTop = true }
        container.requests.opened(r)
    }
    NavHost(
        navController = nav,
        startDestination = Routes.LIST,
        modifier = modifier,
        enterTransition = { motion.enter(forward = true) },
        exitTransition = { motion.exit() },
        popEnterTransition = { motion.enter(forward = false) },
        popExitTransition = { motion.exit() },
    ) {
        composable(Routes.LIST) {
            ListScreen(container, onOpenApp = { nav.navigate(Routes.app(it)) })
        }
        appPage(container, nav)
        composable(
            Routes.FOLDERS,
            arguments = listOf(navArgument(Routes.ARG_PKG) { type = NavType.StringType }),
        ) { entry ->
            FoldersScreen(container, pkg = entry.pkgArg(), onBack = { nav.popBackStack() })
        }
        exportsPage(container, nav)
        composable(Routes.LICENCES) { LicencesScreen(onBack = { nav.popBackStack() }) }
    }
}

/** S2, with its mount check from the root service ([MountCount], `sirm.sh mounts`). */
private fun NavGraphBuilder.appPage(
    container: AppContainer,
    nav: NavHostController,
) {
    composable(Routes.APP, arguments = listOf(navArgument(Routes.ARG_PKG) { type = NavType.StringType })) { entry ->
        val pkg = entry.pkgArg()
        AppPageScreen(
            container,
            pkg = pkg,
            mounts =
                MountCheck { pkgs ->
                    MountCount
                        .of(
                            SirmReply.of(container.root.mounts(pkgs)),
                        )?.let { ProcessCount(it.processes, it.isolated) }
                },
            nav =
                AppPageNav(
                    onBack = { nav.popBackStack() },
                    onOpenFolders = { nav.navigate(Routes.folders(pkg)) },
                    onOpenExports = { nav.navigate(Routes.exports(pkg)) },
                ),
        )
    }
}

/** S5 and S6 (NA3.c), with S6's folder pickers over `listDirs` (NA3.c's `FolderSource` contract). */
private fun NavGraphBuilder.exportsPage(
    container: AppContainer,
    nav: NavHostController,
) {
    composable(
        Routes.EXPORTS,
        arguments = listOf(navArgument(Routes.ARG_PKG) { type = NavType.StringType }),
    ) { entry ->
        ExportsScreen(
            container,
            pkg = entry.pkgArg(),
            onBack = { nav.popBackStack() },
            folders =
                FolderSource { rel, depth ->
                    when (val l = container.root.listDirs(rel, depth)) {
                        is DirListing.Ok -> l.entries.map { it.path }
                        DirListing.Missing -> null
                        is DirListing.Refused -> emptyList()
                    }
                },
        )
    }
}

private fun NavBackStackEntry.pkgArg(): String = arguments?.getString(Routes.ARG_PKG).orEmpty()

/**
 * Forward: the new screen fades in with a 16 dp slide from the end (`enter`); the old one
 * fades out (`exit`) without moving. Back is the reverse, which predictive back drives.
 */
private class ScreenMotion(
    private val reduced: Boolean,
    private val slidePx: Int,
) {
    fun enter(forward: Boolean): EnterTransition =
        if (reduced) {
            fadeIn(tween(0))
        } else {
            fadeIn(IsolaMotion.enter()) +
                slideInHorizontally(IsolaMotion.enter()) { if (forward) slidePx else -slidePx }
        }

    fun exit(): ExitTransition = if (reduced) fadeOut(tween(0)) else fadeOut(IsolaMotion.exit())
}
