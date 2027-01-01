package org.dueattendant149.kwhale.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Handles actions tapped from the persistent batch download notification.
 */
class DownloadActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_CANCEL_ALL) {
            Downloads.cancelAllPending(context.applicationContext)
        }
    }

    companion object {
        const val ACTION_CANCEL_ALL = "org.dueattendant149.kwhale.action.CANCEL_DOWNLOADS"
    }
}
