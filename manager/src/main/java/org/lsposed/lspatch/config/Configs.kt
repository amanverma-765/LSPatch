package org.lsposed.lspatch.config

import org.lsposed.lspatch.lspApp
import org.lsposed.lspatch.ui.util.delegateStateOf
import org.lsposed.lspatch.ui.util.getValue
import org.lsposed.lspatch.ui.util.setValue

/**
 * User configuration settings for the LSPatch Manager.
 *
 * This object provides reactive configuration properties that are automatically
 * persisted to SharedPreferences. Each property uses [delegateStateOf] to provide
 * Compose-compatible state that triggers recomposition when values change.
 *
 * ## Settings
 * - **Keystore settings**: Password, alias, and alias password for APK signing
 * - **Storage directory**: Output location for patched APKs (SAF URI)
 * - **Detail patch logs**: Whether to show verbose patching output
 *
 * @see MyKeyStore for keystore file management
 * @see delegateStateOf for the reactive property delegate implementation
 */
object Configs {

    // SharedPreferences keys
    private const val PREFS_KEYSTORE_PASSWORD = "keystore_password"
    private const val PREFS_KEYSTORE_ALIAS = "keystore_alias"
    private const val PREFS_KEYSTORE_ALIAS_PASSWORD = "keystore_alias_password"
    private const val PREFS_STORAGE_DIRECTORY = "storage_directory"
    private const val PREFS_DETAIL_PATCH_LOGS = "detail_patch_logs"

    /** Password for the signing keystore. Default: "123456" */
    var keyStorePassword by delegateStateOf(lspApp.prefs.getString(PREFS_KEYSTORE_PASSWORD, "123456")!!) {
        lspApp.prefs.edit().putString(PREFS_KEYSTORE_PASSWORD, it).apply()
    }

    /** Key alias name within the keystore. Default: "key0" */
    var keyStoreAlias by delegateStateOf(lspApp.prefs.getString(PREFS_KEYSTORE_ALIAS, "key0")!!) {
        lspApp.prefs.edit().putString(PREFS_KEYSTORE_ALIAS, it).apply()
    }

    /** Password for the key alias (may differ from keystore password). Default: "123456" */
    var keyStoreAliasPassword by delegateStateOf(lspApp.prefs.getString(PREFS_KEYSTORE_ALIAS_PASSWORD, "123456")!!) {
        lspApp.prefs.edit().putString(PREFS_KEYSTORE_ALIAS_PASSWORD, it).apply()
    }

    /** SAF URI string for the output directory where patched APKs are saved. Null if not set. */
    var storageDirectory by delegateStateOf(lspApp.prefs.getString(PREFS_STORAGE_DIRECTORY, null)) {
        lspApp.prefs.edit().putString(PREFS_STORAGE_DIRECTORY, it).apply()
    }

    /** Whether to show detailed/verbose logs during patching. Default: true */
    var detailPatchLogs by delegateStateOf(lspApp.prefs.getBoolean(PREFS_DETAIL_PATCH_LOGS, true)) {
        lspApp.prefs.edit().putBoolean(PREFS_DETAIL_PATCH_LOGS, it).apply()
    }
}
