package org.lsposed.lspatch.config

import android.content.pm.PackageManager
import android.util.Log
import androidx.room.Room
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import org.lsposed.lspatch.database.LSPDatabase
import org.lsposed.lspatch.database.entity.Module
import org.lsposed.lspatch.database.entity.Scope
import org.lsposed.lspatch.lspApp
import org.lsposed.lspatch.util.ModuleLoader
import java.io.File

/**
 * Central manager for module configuration and scope assignments.
 *
 * This object manages the relationship between Xposed modules and target apps
 * (scopes) using a Room database. It handles:
 * - Module registration and updates
 * - Scope activation/deactivation (which modules apply to which apps)
 * - Module file loading and caching
 *
 * All database operations are serialized through a single-threaded dispatcher
 * to ensure consistency.
 *
 * @see LSPDatabase for database schema
 * @see Module for module entity
 * @see Scope for scope entity
 */
object ConfigManager {

    private const val TAG = "ConfigManager"

    /**
     * Single-threaded dispatcher for serialized database access.
     * Ensures consistent state when multiple coroutines access the database.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val dispatcher = Dispatchers.Default.limitedParallelism(1)

    /** Room database instance for module/scope persistence. */
    private val db: LSPDatabase = Room.databaseBuilder(
        lspApp, LSPDatabase::class.java, "modules_config.db"
    ).build()

    /** DAO for module CRUD operations. */
    private val moduleDao = db.moduleDao()

    /** DAO for scope (module-app relationship) operations. */
    private val scopeDao = db.scopeDao()

    /** Cache of loaded module files to avoid repeated DEX loading. */
    private val loadedModules = mutableMapOf<Module, org.lsposed.lspd.models.Module>()

    /**
     * Updates the module database with the current installed modules.
     *
     * Synchronizes the database with the provided module map:
     * - Removes modules that are no longer installed
     * - Updates APK paths for modules that have been updated
     * - Inserts new modules
     *
     * @param newModules Map of package name to APK path for all installed Xposed modules
     */
    suspend fun updateModules(newModules: Map<String, String>) =
        withContext(dispatcher) {
            for (module in moduleDao.getAll()) {
                val apkPath = newModules[module.pkgName]
                if (apkPath == null) {
                    moduleDao.delete(module)
                    loadedModules.remove(module)
                } else if (module.apkPath != apkPath) {
                    module.apkPath = apkPath
                    loadedModules.remove(module)
                }
            }
            for ((pkgName, apkPath) in newModules) {
                moduleDao.insert(Module(pkgName, apkPath))
            }
        }

    /**
     * Activates a module for a specific app.
     *
     * Creates a scope entry linking the module to the target app.
     * The module will be loaded when the app starts (in manager mode).
     *
     * @param pkgName Target app's package name
     * @param module Module to activate
     */
    suspend fun activateModule(pkgName: String, module: Module) =
        withContext(dispatcher) {
            scopeDao.insert(Scope(appPkgName = pkgName, modulePkgName = module.pkgName))
        }

    /**
     * Deactivates a module for a specific app.
     *
     * Removes the scope entry, so the module will no longer load for that app.
     *
     * @param pkgName Target app's package name
     * @param module Module to deactivate
     */
    suspend fun deactivateModule(pkgName: String, module: Module) =
        withContext(dispatcher) {
            scopeDao.delete(Scope(appPkgName = pkgName, modulePkgName = module.pkgName))
        }

    /**
     * Gets all modules activated for a specific app.
     *
     * @param pkgName Target app's package name
     * @return List of [Module] entities activated for the app
     */
    suspend fun getModulesForApp(pkgName: String): List<Module> =
        withContext(dispatcher) {
            return@withContext scopeDao.getModulesForApp(pkgName)
        }

    /**
     * Gets loaded module files for a specific app (for runtime injection).
     *
     * This method returns fully loaded [org.lsposed.lspd.models.Module] objects
     * with DEX files ready for injection. It handles:
     * - APK path updates if the module was reinstalled
     * - Module removal if uninstalled
     * - Caching to avoid repeated DEX loading
     *
     * @param pkgName Target app's package name
     * @return List of loaded module files, ready for injection
     */
    suspend fun getModuleFilesForApp(pkgName: String): List<org.lsposed.lspd.models.Module> =
        withContext(dispatcher) {
            val modules = scopeDao.getModulesForApp(pkgName)
            return@withContext modules.mapNotNull {
                if (!File(it.apkPath).exists()) {
                    loadedModules.remove(it)
                    try {
                        it.apkPath = lspApp.packageManager.getApplicationInfo(it.pkgName, 0).sourceDir
                    } catch (e: PackageManager.NameNotFoundException) {
                        moduleDao.delete(moduleDao.getModule(it.pkgName))
                        Log.w(TAG, "Module may be uninstalled: ${it.pkgName}")
                        return@mapNotNull null
                    }
                    Log.i(TAG, "Module apk path updated: ${it.pkgName}")
                }
                loadedModules.getOrPut(it) {
                    org.lsposed.lspd.models.Module().apply {
                        packageName = it.pkgName
                        apkPath = it.apkPath
                        file = ModuleLoader.loadModule(it.apkPath)
                    }
                }
            }
        }
}
