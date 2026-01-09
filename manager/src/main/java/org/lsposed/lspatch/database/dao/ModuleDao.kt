package org.lsposed.lspatch.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import org.lsposed.lspatch.database.entity.Module

/**
 * Data Access Object for [Module] entities.
 *
 * Provides CRUD operations for managing registered Xposed modules
 * in the database.
 */
@Dao
interface ModuleDao {

    /**
     * Retrieves a module by its package name.
     * @param pkgName The module's package name
     * @return The [Module] entity
     */
    @Query("SELECT * FROM module WHERE pkgName = :pkgName")
    suspend fun getModule(pkgName: String): Module

    /**
     * Retrieves all registered modules.
     * @return List of all [Module] entities
     */
    @Query("SELECT * FROM module")
    suspend fun getAll(): List<Module>

    /**
     * Inserts a module, ignoring if it already exists.
     * @param module The module to insert
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(module: Module)

    /**
     * Deletes a module from the database.
     * @param module The module to delete
     */
    @Delete
    suspend fun delete(module: Module)
}
