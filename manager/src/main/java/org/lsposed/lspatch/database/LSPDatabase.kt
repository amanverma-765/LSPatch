package org.lsposed.lspatch.database

import androidx.room.Database
import androidx.room.RoomDatabase
import org.lsposed.lspatch.database.dao.ModuleDao
import org.lsposed.lspatch.database.dao.ScopeDao

import org.lsposed.lspatch.database.entity.Module
import org.lsposed.lspatch.database.entity.Scope

/**
 * Room database for LSPatch module configuration.
 *
 * This database stores:
 * - [Module]: Registered Xposed modules with their APK paths
 * - [Scope]: Module-to-app assignments (which modules apply to which apps)
 *
 * The database is used in manager mode to track which modules should be
 * loaded for each patched application.
 *
 * @see ConfigManager for database access patterns
 */
@Database(entities = [Module::class, Scope::class], version = 1)
abstract class LSPDatabase : RoomDatabase() {
    /** DAO for module CRUD operations. */
    abstract fun moduleDao(): ModuleDao

    /** DAO for scope (module-app assignment) operations. */
    abstract fun scopeDao(): ScopeDao
}
