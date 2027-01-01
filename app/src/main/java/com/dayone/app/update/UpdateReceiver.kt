package com.dayone.app.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.dayone.app.DayOneApp
import kotlinx.coroutines.launch

/** What Android reports back while installing an update, and the overnight alarm. */
class UpdateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as DayOneApp
        when (intent.action) {
            ACTION_OVERNIGHT -> {
                val pending = goAsync()
                app.appScope.launch {
                    try { app.updates.installOvernight() } finally { pending.finish() }
                }
            }
            ACTION_RESULT -> onResult(app, intent)
        }
    }

    private fun onResult(app: DayOneApp, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                val onScreen = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                if (confirm != null && onScreen) {
                    app.updates.askAndroid(null, confirm)
                } else {
                    // Overnight, with nobody there to ask. It is offered again in the app instead.
                    val session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
                    runCatching { app.packageManager.packageInstaller.abandonSession(session) }
                    app.updates.declinedUnasked()
                }
            }
            // Normally never seen: this process is replaced before it can be told.
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> app.updates.installFinished(null)
            PackageInstaller.STATUS_FAILURE_STORAGE ->
                app.updates.installFinished("There isn't enough free space to install the update")
            PackageInstaller.STATUS_FAILURE_BLOCKED ->
                app.updates.installFinished("This phone blocked the update")
            else -> app.updates.installFinished(
                "The update couldn't be installed" +
                    (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.let { ": $it" } ?: "")
            )
        }
    }

    companion object {
        const val ACTION_RESULT = "com.dayone.app.UPDATE_RESULT"
        const val ACTION_OVERNIGHT = "com.dayone.app.UPDATE_OVERNIGHT"
    }
}
