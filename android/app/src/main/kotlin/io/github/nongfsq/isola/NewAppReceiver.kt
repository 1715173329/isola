package io.github.nongfsq.isola

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * F4 (NA4.a, ADR-0001 "New-app notifications"): the module's new-app watcher sends this
 * explicit broadcast as root (`sirm.sh` `app_notify`). It posts the notification and answers
 * [POSTED], or [NOT_POSTED] when Isola may not notify, so the watcher posts as the shell
 * instead. Not exported: only root and the system can reach it.
 */
class NewAppReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val pkg = intent.getStringExtra(EXTRA_PACKAGE)
        val posted = intent.action == ACTION_NEW_APP && pkg != null && NewAppNotifier.post(context, pkg)
        // `am broadcast` sends it ordered and prints the result; any other sender gets none.
        if (isOrderedBroadcast) resultCode = if (posted) POSTED else NOT_POSTED
    }

    companion object {
        const val ACTION_NEW_APP: String = "io.github.nongfsq.isola.action.NEW_APP"
        const val EXTRA_PACKAGE: String = "package"
        const val POSTED: Int = 1
        const val NOT_POSTED: Int = 0
    }
}
