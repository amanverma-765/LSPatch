package org.lsposed.lspatch.manager

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import kotlinx.coroutines.launch
import org.lsposed.lspatch.lspApp
import org.lsposed.lspatch.util.LSPPackageManager

/**
 * Broadcast receiver for package installation/removal events.
 *
 * This receiver listens for package changes (install, update, remove) and
 * triggers a refresh of the app list in [LSPPackageManager]. This keeps
 * the Manager UI up-to-date when apps are installed or removed.
 *
 * @see LSPPackageManager.fetchAppList
 */
class AppBroadcastReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "AppBroadcastReceiver"

        /** Package-related broadcast actions we listen for. */
        private val actions = setOf(
            Intent.ACTION_PACKAGE_ADDED,
            Intent.ACTION_PACKAGE_REMOVED,
            Intent.ACTION_PACKAGE_REPLACED
        )

        /**
         * Registers this receiver to listen for package events.
         * Called during [LSPApplication.onCreate].
         *
         * @param context Application context for receiver registration
         */
        fun register(context: Context) {
            val filter = IntentFilter().apply {
                actions.forEach(::addAction)
                addDataScheme("package")
            }
            context.registerReceiver(AppBroadcastReceiver(), filter)
        }
    }

    /**
     * Handles package broadcast events.
     * Refreshes the app list on any package change.
     */
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in actions) {
            lspApp.globalScope.launch {
                Log.i(TAG, "Received intent: $intent")
                LSPPackageManager.fetchAppList()
            }
        }
    }
}
