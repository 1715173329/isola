package io.github.nongfsq.isola.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.nongfsq.isola.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * A new-app notification (F4, NA4.a) opening S2 for [pkg]: its body opens the page, and
 * **Isolate** also turns isolation on there, with the usual snackbar and Undo.
 */
data class OpenRequest(
    val pkg: String,
    val isolate: Boolean,
    /** The navigation host has opened the page; only the Isolate part is left. */
    val opened: Boolean = false,
) {
    /** The activity intent for a notification's content or its **Isolate** action. */
    fun intent(context: Context): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(if (isolate) ACTION_ISOLATE else ACTION_OPEN)
            // The data keeps each app's PendingIntents apart; extras don't.
            .setData(Uri.fromParts("package", pkg, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

    companion object {
        const val ACTION_OPEN: String = "io.github.nongfsq.isola.action.OPEN_APP"
        const val ACTION_ISOLATE: String = "io.github.nongfsq.isola.action.ISOLATE_APP"
        private val PACKAGE = Regex("[A-Za-z0-9._]+")

        /** The request in [intent], or null when it isn't one or names no valid package. */
        fun from(intent: Intent?): OpenRequest? {
            val isolate =
                when (intent?.action) {
                    ACTION_OPEN -> false
                    ACTION_ISOLATE -> true
                    else -> return null
                }
            val pkg = intent.data?.takeIf { it.scheme == "package" }?.schemeSpecificPart
            return pkg?.takeIf { PACKAGE.matches(it) }?.let { OpenRequest(it, isolate) }
        }
    }
}

/**
 * The one [OpenRequest] in flight: the activity sets it, the navigation host opens the page,
 * and S2 takes the **Isolate** part once its live file shows.
 */
class OpenRequests {
    private val current = MutableStateFlow<OpenRequest?>(null)
    val state: StateFlow<OpenRequest?> = current

    fun open(request: OpenRequest) {
        current.value = request
    }

    /** The navigation host opened [request]'s page; only its Isolate part stays. */
    fun opened(request: OpenRequest) {
        current.compareAndSet(request, request.takeIf { it.isolate }?.copy(opened = true))
    }

    /** S2 for [pkg] takes the request's **Isolate**, once: true when there was one. */
    fun takeIsolate(pkg: String): Boolean {
        val request = current.value?.takeIf { it.pkg == pkg && it.isolate } ?: return false
        return current.compareAndSet(request, null)
    }
}
