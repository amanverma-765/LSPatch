package org.lsposed.lspatch.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey

/**
 * Room entity representing a module-to-app assignment (scope).
 *
 * A scope defines which Xposed modules are active for a specific target app.
 * When a patched app starts in manager mode, it queries for all scopes
 * matching its package name to determine which modules to load.
 *
 * The foreign key constraint ensures scopes are automatically deleted
 * when their associated module is removed (CASCADE delete).
 *
 * @property appPkgName Target app's package name
 * @property modulePkgName Module's package name (foreign key to [Module])
 */
@Entity(
    primaryKeys = ["appPkgName", "modulePkgName"],
    foreignKeys = [ForeignKey(entity = Module::class, parentColumns = ["pkgName"], childColumns = ["modulePkgName"], onDelete = ForeignKey.CASCADE)]
)
data class Scope(
    val appPkgName: String,
    val modulePkgName: String
)
