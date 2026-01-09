package org.lsposed.lspatch.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import org.lsposed.lspatch.database.entity.Module
import org.lsposed.lspatch.database.entity.Scope

/**
 * Data Access Object for [Scope] entities.
 *
 * Provides operations for managing module-to-app assignments.
 * Scopes determine which Xposed modules are active for each target app.
 */
@Dao
interface ScopeDao {

    /**
     * Gets all modules assigned to a specific app.
     *
     * Performs a JOIN query to return full [Module] entities
     * for all modules scoped to the target app.
     *
     * @param appPkgName Target app's package name
     * @return List of [Module] entities active for the app
     */
    @Query("SELECT * FROM module INNER JOIN scope ON module.pkgName = scope.modulePkgName WHERE scope.appPkgName = :appPkgName")
    suspend fun getModulesForApp(appPkgName: String): List<Module>

    /**
     * Creates a new scope (activates a module for an app).
     * @param scope The scope to insert
     */
    @Insert
    suspend fun insert(scope: Scope)

    /**
     * Removes a scope (deactivates a module for an app).
     * @param scope The scope to delete
     */
    @Delete
    suspend fun delete(scope: Scope)
}
