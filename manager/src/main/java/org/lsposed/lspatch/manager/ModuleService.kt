package org.lsposed.lspatch.manager

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log

/**
 * Android Service that exposes [ManagerService] to patched applications.
 *
 * When a patched app runs in manager mode, it binds to this service to
 * retrieve its assigned Xposed modules. The patched app sends its package
 * name in the binding intent, and this service returns the [ManagerService]
 * binder which implements [org.lsposed.lspd.service.ILSPApplicationService].
 *
 * This service is declared in the manifest and must be exported to allow
 * patched apps from other processes to bind to it.
 *
 * @see ManagerService for the AIDL implementation
 */
class ModuleService : Service() {

    companion object {
        private const val TAG = "ModuleService"
    }

    /**
     * Handles bind requests from patched applications.
     *
     * Extracts the calling app's package name from the intent and returns
     * the [ManagerService] binder. The package name is used for logging;
     * actual caller identification uses [android.os.Binder.getCallingUid].
     *
     * @param intent Must contain "packageName" extra identifying the caller
     * @return [ManagerService] binder, or null if package name is missing
     */
    override fun onBind(intent: Intent): IBinder? {
        val packageName = intent.getStringExtra("packageName") ?: return null
        // TODO: Authentication
        Log.i(TAG, "$packageName requests binder")
        return ManagerService.asBinder()
    }
}
