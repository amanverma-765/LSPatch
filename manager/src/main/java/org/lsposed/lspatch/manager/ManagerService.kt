package org.lsposed.lspatch.manager

import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.util.Log
import kotlinx.coroutines.runBlocking
import org.lsposed.lspatch.config.ConfigManager
import org.lsposed.lspatch.lspApp
import org.lsposed.lspd.models.Module
import org.lsposed.lspd.service.ILSPApplicationService

/**
 * AIDL service implementation for ILSPApplicationService.
 *
 * This singleton provides the binder interface that patched apps use
 * to retrieve their assigned modules in manager mode. When a patched app
 * starts, it binds to [ModuleService] which returns this binder.
 *
 * The service identifies the calling app via [Binder.getCallingUid] and
 * returns the appropriate modules from [ConfigManager].
 *
 * @see ModuleService for the Android Service that exposes this binder
 * @see ConfigManager.getModuleFilesForApp for module retrieval
 */
object ManagerService : ILSPApplicationService.Stub() {

    private const val TAG = "ManagerService"

    /** {@inheritDoc} Log muting is not supported. */
    override fun isLogMuted(): Boolean {
        return false
    }

    override fun getLegacyModulesList(): List<Module> {
        val app = lspApp.packageManager.getNameForUid(Binder.getCallingUid())
        val list = app?.let {
            runBlocking { ConfigManager.getModuleFilesForApp(it) }
        }.orEmpty()
        Log.d(TAG, "$app calls getLegacyModulesList: $list")
        return list
    }

    override fun getModulesList(): List<Module> {
        return emptyList()
    }

    override fun getPrefsPath(packageName: String): String {
        TODO("Not yet implemented")
    }

    override fun requestInjectedManagerBinder(binder: List<IBinder>?): ParcelFileDescriptor? {
        return null
    }
}
