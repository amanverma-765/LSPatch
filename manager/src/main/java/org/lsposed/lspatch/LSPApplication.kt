package org.lsposed.lspatch

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.lsposed.hiddenapibypass.HiddenApiBypass
import org.lsposed.lspatch.manager.AppBroadcastReceiver
import org.lsposed.lspatch.util.LSPPackageManager
import org.lsposed.lspatch.util.ShizukuApi
import java.io.File

/**
 * Global reference to the LSPApplication instance.
 *
 * Initialized during [LSPApplication.onCreate] and available throughout the app lifecycle.
 * Use this to access application context, preferences, and global scope from anywhere.
 */
lateinit var lspApp: LSPApplication

/**
 * Main Application class for the LSPatch Manager app.
 *
 * This class handles application-wide initialization including:
 * - Hidden API bypass for accessing restricted Android APIs
 * - SharedPreferences setup for user settings
 * - Temporary directory creation for APK patching operations
 * - Shizuku API initialization for privileged operations
 * - App broadcast receiver registration for package changes
 * - Initial app list loading
 *
 * @see Patcher for APK patching operations
 * @see ShizukuApi for privileged package management
 */
class LSPApplication : Application() {

    /** SharedPreferences for storing user settings and configuration. */
    lateinit var prefs: SharedPreferences

    /** Temporary directory for storing APKs during patching operations. */
    lateinit var tmpApkDir: File

    /**
     * Global coroutine scope for background operations.
     * Uses [Dispatchers.Default] for CPU-intensive work.
     */
    val globalScope = CoroutineScope(Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        HiddenApiBypass.addHiddenApiExemptions("")
        lspApp = this
        filesDir.mkdir()
        tmpApkDir = cacheDir.resolve("apk").also { it.mkdir() }
        prefs = lspApp.getSharedPreferences("settings", Context.MODE_PRIVATE)
        ShizukuApi.init()
        AppBroadcastReceiver.register(this)
        globalScope.launch { LSPPackageManager.fetchAppList() }
    }
}
