package org.lsposed.lspatch.config

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.lsposed.lspatch.lspApp
import java.io.File

/**
 * Manager for custom APK signing keystore.
 *
 * LSPatch can use either a default embedded keystore or a user-provided
 * custom keystore for signing patched APKs. This object manages the custom
 * keystore file and provides reactive state for the UI.
 *
 * ## Keystore Workflow
 * 1. User selects a .bks/.jks file via file picker
 * 2. File is copied to [tmpFile] during selection
 * 3. User enters password/alias and calls [setCustom]
 * 4. [tmpFile] is renamed to [file] and settings are saved
 *
 * @see Configs for keystore password/alias storage
 */
object MyKeyStore {

    /** Path to the custom keystore file (BKS format). */
    val file = File("${lspApp.filesDir}/keystore.bks")

    /** Temporary file for keystore during import process. */
    val tmpFile = File("${lspApp.filesDir}/keystore.bks.tmp")

    /**
     * Whether to use the default embedded keystore.
     * True if no custom keystore file exists.
     */
    var useDefault by mutableStateOf(!file.exists())
        private set

    /**
     * Resets to using the default keystore.
     *
     * Deletes the custom keystore file and resets all keystore
     * settings to their defaults.
     */
    suspend fun reset() {
        withContext(Dispatchers.IO) {
            file.delete()
            Configs.keyStorePassword = "123456"
            Configs.keyStoreAlias = "key0"
            Configs.keyStoreAliasPassword = "123456"
            useDefault = true
        }
    }

    /**
     * Activates a custom keystore for APK signing.
     *
     * Moves the temporary keystore file to the permanent location
     * and saves the provided credentials.
     *
     * @param password Keystore password
     * @param alias Key alias within the keystore
     * @param aliasPassword Password for the key alias
     */
    suspend fun setCustom(password: String, alias: String, aliasPassword: String) {
        withContext(Dispatchers.IO) {
            tmpFile.renameTo(file)
            Configs.keyStorePassword = password
            Configs.keyStoreAlias = alias
            Configs.keyStoreAliasPassword = aliasPassword
            useDefault = false
        }
    }
}
