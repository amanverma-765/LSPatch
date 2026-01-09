package org.lsposed.lspatch.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Room entity representing a registered Xposed module.
 *
 * Each module is identified by its package name and stores the path
 * to its APK file for loading at runtime.
 *
 * @property pkgName Module's package name (primary key)
 * @property apkPath Absolute path to the module's APK file
 */
@Entity
data class Module(
    @PrimaryKey val pkgName: String,
    var apkPath: String
)
