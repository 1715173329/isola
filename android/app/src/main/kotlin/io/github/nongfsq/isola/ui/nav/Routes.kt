package io.github.nongfsq.isola.ui.nav

import android.net.Uri

/**
 * The routes (addendum G). Sheets and the filter menu are state on their screen, not
 * routes; S8 replaces the whole content in `IsolaApp`.
 *
 * NA3 adds its destinations in [IsolaNavHost], one `composable` block per feature package:
 * NA3.b `app/{pkg}` (replacing the slice's page) and `app/{pkg}/folders`, NA3.c
 * `app/{pkg}/exports`, NA3.d `licences` (opened from S7's Licences row).
 */
object Routes {
    const val LIST: String = "list"
    const val ARG_PKG: String = "pkg"
    const val APP: String = "app/{$ARG_PKG}"
    const val FOLDERS: String = "app/{$ARG_PKG}/folders"
    const val EXPORTS: String = "app/{$ARG_PKG}/exports"
    const val LICENCES: String = "licences"

    fun app(pkg: String): String = "app/${Uri.encode(pkg)}"

    fun folders(pkg: String): String = "app/${Uri.encode(pkg)}/folders"

    /** S5 for [pkg] (NA3.c); S2's *Exports* row navigates here. */
    fun exports(pkg: String): String = "app/${Uri.encode(pkg)}/exports"
}
