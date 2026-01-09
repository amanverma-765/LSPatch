package org.lsposed.lspatch

import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.lsposed.lspatch.config.Configs
import org.lsposed.lspatch.config.MyKeyStore
import org.lsposed.lspatch.share.Constants
import org.lsposed.lspatch.share.PatchConfig
import org.lsposed.patch.LSPatch
import org.lsposed.patch.util.Logger
import java.io.IOException
import java.util.Collections.addAll

/**
 * Android interface for the LSPatch CLI patching tool.
 *
 * This object provides a coroutine-friendly wrapper around the CLI [LSPatch] tool,
 * handling file I/O operations and integrating with Android's Storage Access Framework.
 *
 * ## Patching Flow
 * 1. Build command-line arguments from [Options]
 * 2. Execute [LSPatch.doCommandLine] on IO dispatcher
 * 3. Clean up old patched files from output directory
 * 4. Copy new patched files (bundle or individual APKs) to output
 *
 * ## Output Formats
 * - Single APK apps: Individual `-lspatched.apk` files
 * - Split APK apps: Single `.apks` bundle containing all splits
 *
 * @see LSPatch CLI patching implementation
 * @see Options configuration class
 */
object Patcher {

    /**
     * Configuration options for a patching operation.
     *
     * Encapsulates all parameters needed to invoke the CLI patcher,
     * providing conversion to command-line argument format.
     *
     * @property injectDex If true, inject DEX as secondary; otherwise replace classes.dex
     * @property config Patch configuration (debuggable, signature bypass level, etc.)
     * @property apkPaths List of APK file paths to patch (base + splits for split APKs)
     * @property embeddedModules Optional list of module APK paths to embed (standalone mode)
     */
    class Options(
        private val injectDex: Boolean,
        private val config: PatchConfig,
        private val apkPaths: List<String>,
        private val embeddedModules: List<String>?
    ) {
        /**
         * Converts options to CLI argument array.
         *
         * Builds the complete command-line argument list for [LSPatch],
         * including APK paths, flags, module paths, and keystore configuration.
         *
         * @return Array of command-line arguments
         */
        fun toStringArray(): Array<String> {
            return buildList {
                addAll(apkPaths)
                add("-o"); add(lspApp.tmpApkDir.absolutePath)
                if (config.debuggable) add("-d")
                add("-l"); add(config.sigBypassLevel.toString())
                if (config.useManager) add("--manager")
                if (config.overrideVersionCode) add("-r")
                if (Configs.detailPatchLogs) add("-v")
                embeddedModules?.forEach {
                    add("-m"); add(it)
                }
                if(injectDex) add("--injectdex")
                if (!MyKeyStore.useDefault) {
                    addAll(arrayOf("-k", MyKeyStore.file.path, Configs.keyStorePassword, Configs.keyStoreAlias, Configs.keyStoreAliasPassword))
                }
            }.toTypedArray()
        }
    }

    /**
     * Executes the APK patching operation.
     *
     * This suspend function runs the patching on [Dispatchers.IO] and handles
     * the complete workflow: patching, cleanup of old files, and copying results
     * to the user-selected output directory via Storage Access Framework.
     *
     * @param logger Logger instance for progress and error messages
     * @param options Patching configuration options
     * @throws IOException If output directory is not configured or file operations fail
     */
    suspend fun patch(logger: Logger, options: Options) {
        withContext(Dispatchers.IO) {
            LSPatch(logger, *options.toStringArray()).doCommandLine()

            val uri = Configs.storageDirectory?.toUri()
                ?: throw IOException("Uri is null")
            val root = DocumentFile.fromTreeUri(lspApp, uri)
                ?: throw IOException("DocumentFile is null")

            // Delete old patched files (both bundles and individual APKs)
            root.listFiles().forEach {
                if (it.name?.endsWith(Constants.PATCH_FILE_SUFFIX) == true ||
                    it.name?.endsWith(Constants.PATCH_BUNDLE_SUFFIX) == true) {
                    it.delete()
                }
            }

            // Check for bundle file first (.apks), then individual APKs
            val bundleFile = lspApp.tmpApkDir.listFiles()
                ?.find { it.name.endsWith(Constants.PATCH_BUNDLE_SUFFIX) }

            if (bundleFile != null) {
                // Copy single bundle file (use octet-stream to avoid adding .zip extension)
                val file = root.createFile("application/octet-stream", bundleFile.name)
                    ?: throw IOException("Failed to create output bundle file")
                val output = lspApp.contentResolver.openOutputStream(file.uri)
                    ?: throw IOException("Failed to open output stream")
                output.use {
                    bundleFile.inputStream().use { input ->
                        input.copyTo(output)
                    }
                }
                logger.i("Bundle saved to ${root.uri.lastPathSegment}/${bundleFile.name}")
            } else {
                // Fallback: copy individual APK files (single APK case)
                lspApp.tmpApkDir.walk()
                    .filter { it.name.endsWith(Constants.PATCH_FILE_SUFFIX) }
                    .forEach { apk ->
                        val file = root.createFile("application/vnd.android.package-archive", apk.name)
                            ?: throw IOException("Failed to create output file")
                        val output = lspApp.contentResolver.openOutputStream(file.uri)
                            ?: throw IOException("Failed to open output stream")
                        output.use {
                            apk.inputStream().use { input ->
                                input.copyTo(output)
                            }
                        }
                    }
                logger.i("Patched files are saved to ${root.uri.lastPathSegment}")
            }
        }
    }
}
