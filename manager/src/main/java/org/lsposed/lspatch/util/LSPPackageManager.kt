package org.lsposed.lspatch.util

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstallerHidden.SessionParamsHidden
import android.content.pm.PackageManager
import android.content.pm.PackageManagerHidden
import android.net.Uri
import android.os.Parcelable
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import dev.rikka.tools.refine.Refine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.appiconloader.AppIconLoader
import org.lsposed.lspatch.config.ConfigManager
import org.lsposed.lspatch.config.Configs
import org.lsposed.lspatch.lspApp
import org.lsposed.lspatch.share.ApksBundleHelper
import org.lsposed.lspatch.share.Constants
import java.io.File
import java.io.IOException
import java.text.Collator
import java.util.*
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

/**
 * Central package management utilities for LSPatch Manager.
 *
 * Handles all app-related operations including:
 * - Fetching and caching the installed app list
 * - Loading app icons
 * - Installing patched APKs via [ShizukuApi]
 * - Uninstalling packages
 * - Loading APK info from selected files
 * - Launching app activities
 *
 * App list state is exposed as observable Compose state via [appList].
 */
object LSPPackageManager {

    private const val TAG = "LSPPackageManager"
    /** Intent category for Xposed module settings activities. */
    private const val SETTINGS_CATEGORY = "de.robv.android.xposed.category.MODULE_SETTINGS"

    /** Custom status code indicating user cancelled the operation. */
    const val STATUS_USER_CANCELLED = -2

    /**
     * Wrapper for [ApplicationInfo] with additional computed properties.
     *
     * @property app The underlying Android application info
     * @property label Human-readable app name
     */
    @Parcelize
    class AppInfo(val app: ApplicationInfo, val label: String) : Parcelable {
        /** Whether this app is an Xposed module (has xposedminversion metadata). */
        val isXposedModule: Boolean
            get() = app.metaData?.get("xposedminversion") != null
    }

    /** Observable list of installed applications. Updated by [fetchAppList]. */
    var appList by mutableStateOf(listOf<AppInfo>())
        private set

    /** Icon loader configured for system app icon size. */
    @SuppressLint("StaticFieldLeak")
    private val iconLoader = AppIconLoader(lspApp.resources.getDimensionPixelSize(android.R.dimen.app_icon_size), false, lspApp)
    /** Cache of loaded app icons keyed by package name. */
    private val appIcon = mutableMapOf<String, ImageBitmap>()

    /**
     * Fetches all installed applications and updates [appList].
     *
     * Also detects Xposed modules and syncs them with [ConfigManager].
     * Runs on IO dispatcher. Icons are loaded and cached for later use.
     */
    suspend fun fetchAppList() {
        withContext(Dispatchers.IO) {
            val pm = lspApp.packageManager
            val collection = mutableListOf<AppInfo>()
            pm.getInstalledApplications(PackageManager.GET_META_DATA).forEach {
                val label = pm.getApplicationLabel(it)
                collection.add(AppInfo(it, label.toString()))
                appIcon[it.packageName] = iconLoader.loadIcon(it).asImageBitmap()
            }
            collection.sortWith(compareBy(Collator.getInstance(Locale.getDefault()), AppInfo::label))
            val modules = buildMap {
                collection.forEach { if (it.isXposedModule) put(it.app.packageName, it.app.sourceDir) }
            }
            ConfigManager.updateModules(modules)
            appList = collection
        }
    }

    /**
     * Gets the cached icon for an app.
     * @param appInfo App to get icon for (must have been loaded via [fetchAppList])
     * @return Cached [ImageBitmap] for the app
     */
    fun getIcon(appInfo: AppInfo) = appIcon[appInfo.app.packageName]!!

    /**
     * Removes all files from the temporary APK directory.
     * Called before/after patching operations to clean up.
     */
    suspend fun cleanTmpApkDir() {
        withContext(Dispatchers.IO) {
            lspApp.tmpApkDir.listFiles()?.forEach(File::delete)
        }
    }

    /**
     * Installs patched APKs from the configured storage directory.
     *
     * Looks for APK files in [Configs.storageDirectory]:
     * 1. First checks for `.apks` bundle files (split APK archives)
     * 2. Falls back to individual `-lspatched.apk` files
     *
     * Uses [ShizukuApi] for privileged installation without user confirmation.
     *
     * @return Pair of (status code, message) - status is [PackageInstaller] constant
     */
    suspend fun install(): Pair<Int, String?> {
        Log.i(TAG, "Perform install patched apks")
        var status = PackageInstaller.STATUS_FAILURE
        var message: String? = null
        withContext(Dispatchers.IO) {
            runCatching {
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                var flags = Refine.unsafeCast<SessionParamsHidden>(params).installFlags
                flags = flags or PackageManagerHidden.INSTALL_ALLOW_TEST or PackageManagerHidden.INSTALL_REPLACE_EXISTING
                Refine.unsafeCast<SessionParamsHidden>(params).installFlags = flags
                ShizukuApi.createPackageInstallerSession(params).use { session ->
                    val uri = Configs.storageDirectory?.toUri() ?: throw IOException("Uri is null")
                    val root = DocumentFile.fromTreeUri(lspApp, uri) ?: throw IOException("DocumentFile is null")

                    // Check for .apks bundle first
                    val bundleFile = root.listFiles().find {
                        it.name?.endsWith(Constants.PATCH_BUNDLE_SUFFIX) == true
                    }

                    if (bundleFile != null) {
                        // Extract APKs from bundle to temp dir, then add to session
                        Log.d(TAG, "Installing from bundle: ${bundleFile.name}")
                        val bundleInput = lspApp.contentResolver.openInputStream(bundleFile.uri)
                            ?: throw IOException("Cannot open bundle input stream")
                        val extractedPaths = bundleInput.use {
                            ApksBundleHelper.extractBundle(it, lspApp.tmpApkDir)
                        }
                        for (apkPath in extractedPaths) {
                            val apkFile = File(apkPath)
                            Log.d(TAG, "Adding from bundle: ${apkFile.name}")
                            apkFile.inputStream().use { input ->
                                session.openWrite(apkFile.name, 0, apkFile.length()).use { output ->
                                    input.copyTo(output)
                                    session.fsync(output)
                                }
                            }
                        }
                    } else {
                        // Fallback: install individual APK files
                        root.listFiles().forEach { file ->
                            if (file.name?.endsWith(Constants.PATCH_FILE_SUFFIX) != true) return@forEach
                            Log.d(TAG, "Add ${file.name}")
                            val input = lspApp.contentResolver.openInputStream(file.uri)
                                ?: throw IOException("Cannot open input stream")
                            input.use {
                                session.openWrite(file.name!!, 0, input.available().toLong()).use { output ->
                                    input.copyTo(output)
                                    session.fsync(output)
                                }
                            }
                        }
                    }

                    var result: Intent? = null
                    suspendCoroutine { cont ->
                        val adapter = IntentSenderHelper.IIntentSenderAdaptor { intent ->
                            result = intent
                            cont.resume(Unit)
                        }
                        val intentSender = IntentSenderHelper.newIntentSender(adapter)
                        session.commit(intentSender)
                    }
                    result?.let {
                        status = it.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                        message = it.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    } ?: throw IOException("Intent is null")
                }
            }.onFailure {
                status = PackageInstaller.STATUS_FAILURE
                message = it.message + "\n" + it.stackTraceToString()
            }
        }
        return Pair(status, message)
    }

    /**
     * Uninstalls a package using Shizuku privileges.
     *
     * @param packageName Package to uninstall
     * @return Pair of (status code, message)
     */
    suspend fun uninstall(packageName: String): Pair<Int, String?> {
        var status = PackageInstaller.STATUS_FAILURE
        var message: String? = null
        withContext(Dispatchers.IO) {
            runCatching {
                var result: Intent? = null
                suspendCoroutine { cont ->
                    val adapter = IntentSenderHelper.IIntentSenderAdaptor { intent ->
                        result = intent
                        cont.resume(Unit)
                    }
                    val intentSender = IntentSenderHelper.newIntentSender(adapter)
                    ShizukuApi.uninstallPackage(packageName, intentSender)
                }
                result?.let {
                    status = it.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                    message = it.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                } ?: throw IOException("Intent is null")
            }.onFailure {
                status = PackageInstaller.STATUS_FAILURE
                message = "Exception happened\n$it"
            }
        }
        return Pair(status, message)
    }

    /**
     * Parses APK files to extract application info.
     *
     * Copies selected APKs to temp directory, parses them via [PackageManager],
     * and returns [AppInfo] objects. Handles both base APKs and split APKs.
     *
     * @param apks URIs of APK files to parse
     * @return Result containing list of [AppInfo] or error
     */
    suspend fun getAppInfoFromApks(apks: List<Uri>): Result<List<AppInfo>> {
        return withContext(Dispatchers.IO) {
            runCatching {
                var primary: ApplicationInfo? = null
                val splits = mutableListOf<String>()
                val appInfos = apks.mapNotNull { uri ->
                    val src = DocumentFile.fromSingleUri(lspApp, uri)
                        ?: throw IOException("DocumentFile is null")
                    val dst = lspApp.tmpApkDir.resolve(src.name!!)
                    val input = lspApp.contentResolver.openInputStream(uri)
                        ?: throw IOException("InputStream is null")
                    input.use {
                        dst.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }

                    val appInfo = lspApp.packageManager.getPackageArchiveInfo(
                        dst.absolutePath, PackageManager.GET_META_DATA
                    )?.applicationInfo
                    appInfo?.sourceDir = dst.absolutePath
                    if (appInfo == null) {
                        splits.add(dst.absolutePath)
                        return@mapNotNull null
                    }
                    if (primary == null) {
                        primary = appInfo
                    }
                    val label = lspApp.packageManager.getApplicationLabel(appInfo).toString()
                    AppInfo(appInfo, label)
                }
                // TODO: Check selected apks are from the same app
                primary?.splitSourceDirs = splits.toTypedArray()
                if (appInfos.isEmpty()) throw IOException("No apks")
                appInfos
            }.recoverCatching { t ->
                cleanTmpApkDir()
                Log.e(TAG, "Failed to load apks", t)
                throw t
            }
        }
    }

    /**
     * Gets a launch intent for an app's main activity.
     *
     * Tries CATEGORY_INFO first, then falls back to CATEGORY_LAUNCHER.
     *
     * @param packageName Package to launch
     * @return Intent to start the app, or null if no launchable activity
     */
    fun getLaunchIntentForPackage(packageName: String): Intent? {
        val intentToResolve = Intent(Intent.ACTION_MAIN)
        intentToResolve.addCategory(Intent.CATEGORY_INFO)
        intentToResolve.setPackage(packageName)
        var ris = lspApp.packageManager.queryIntentActivities(intentToResolve, 0)

        if (ris.size <= 0) {
            intentToResolve.removeCategory(Intent.CATEGORY_INFO)
            intentToResolve.addCategory(Intent.CATEGORY_LAUNCHER)
            intentToResolve.setPackage(packageName)
            ris = lspApp.packageManager.queryIntentActivities(intentToResolve, 0)
        }

        if (ris.size <= 0) return null

        return Intent(intentToResolve)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .setClassName(
                ris[0].activityInfo.packageName,
                ris[0].activityInfo.name
            )
    }

    /**
     * Gets an intent for an Xposed module's settings activity.
     *
     * Looks for activities with [SETTINGS_CATEGORY]. Falls back to
     * [getLaunchIntentForPackage] if no settings activity is declared.
     *
     * @param packageName Module package name
     * @return Intent to open settings, or launch intent, or null
     */
    fun getSettingsIntent(packageName: String): Intent? {
        val intentToResolve = Intent(Intent.ACTION_MAIN)
        intentToResolve.addCategory(SETTINGS_CATEGORY)
        intentToResolve.setPackage(packageName)
        val ris = lspApp.packageManager.queryIntentActivities(intentToResolve, 0)

        if (ris.size <= 0) return getLaunchIntentForPackage(packageName)

        return Intent(intentToResolve)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .setClassName(
                ris[0].activityInfo.packageName,
                ris[0].activityInfo.name
            )
    }
}
