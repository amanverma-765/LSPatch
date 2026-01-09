package org.lsposed.lspatch.util

import android.content.IntentSender
import android.content.pm.*
import android.os.Build
import android.os.IBinder
import android.os.IInterface
import android.os.Process
import android.os.SystemProperties
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.rikka.tools.refine.Refine
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

/**
 * Shizuku-based API for privileged package operations.
 *
 * Provides elevated access to system services through [Shizuku](https://shizuku.rikka.app/),
 * enabling package installation/uninstallation without root. Shizuku runs as a shell process
 * (via ADB or root) and proxies binder calls with elevated privileges.
 *
 * Key capabilities:
 * - Install patched APKs silently (no user confirmation dialog)
 * - Uninstall packages programmatically
 * - Check if a package is installed without LSPatch
 * - Trigger DEX optimization for packages
 *
 * @see [Shizuku.checkSelfPermission] for permission state
 */
object ShizukuApi {

    /** Wraps a binder for Shizuku proxy calls. */
    private fun IBinder.wrap() = ShizukuBinderWrapper(this)
    /** Converts an IInterface to a wrapped Shizuku binder. */
    private fun IInterface.asShizukuBinder() = this.asBinder().wrap()

    /** Lazily initialized package manager service via Shizuku. */
    private val iPackageManager: IPackageManager by lazy {
        IPackageManager.Stub.asInterface(SystemServiceHelper.getSystemService("package").wrap())
    }

    /** Lazily initialized package installer service via Shizuku. */
    private val iPackageInstaller: IPackageInstaller by lazy {
        IPackageInstaller.Stub.asInterface(iPackageManager.packageInstaller.asShizukuBinder())
    }

    /** High-level PackageInstaller wrapper using hidden APIs. */
    private val packageInstaller: PackageInstaller by lazy {
        val userId = Process.myUserHandle().hashCode()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Refine.unsafeCast(PackageInstallerHidden(iPackageInstaller, "com.android.shell", null, userId))
        } else {
            Refine.unsafeCast(PackageInstallerHidden(iPackageInstaller, "com.android.shell", userId))
        }
    }

    /** Whether Shizuku service is currently running and accessible. */
    var isBinderAvailable = false
    /** Observable state: whether LSPatch has Shizuku permission granted. */
    var isPermissionGranted by mutableStateOf(false)

    /**
     * Initializes Shizuku listeners for binder availability and permission state.
     * Call once during app startup.
     */
    fun init() {
        Shizuku.addBinderReceivedListenerSticky {
            isBinderAvailable = true
            isPermissionGranted = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }
        Shizuku.addBinderDeadListener {
            isBinderAvailable = false
            isPermissionGranted = false
        }
    }

    /**
     * Creates a new package installer session for APK installation.
     *
     * @param params Session parameters (install mode, flags, etc.)
     * @return Opened [PackageInstaller.Session] for writing APK data
     */
    fun createPackageInstallerSession(params: PackageInstaller.SessionParams): PackageInstaller.Session {
        val sessionId = packageInstaller.createSession(params)
        val iSession = IPackageInstallerSession.Stub.asInterface(iPackageInstaller.openSession(sessionId).asShizukuBinder())
        return Refine.unsafeCast(PackageInstallerHidden.SessionHidden(iSession))
    }

    /**
     * Checks if a package is installed without LSPatch modification.
     *
     * Used to warn users about installing a patched version over an unpatched original,
     * which would cause signature mismatch and require uninstalling the original first.
     *
     * @param packageName Package to check
     * @return true if installed and NOT patched by LSPatch
     */
    fun isPackageInstalledWithoutPatch(packageName: String): Boolean {
        val userId = Process.myUserHandle().hashCode()
        val app = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            iPackageManager.getApplicationInfo(packageName, PackageManager.GET_META_DATA.toLong(), userId)
        } else {
            iPackageManager.getApplicationInfo(packageName, PackageManager.GET_META_DATA, userId)
        }
        return (app != null) && (app.metaData?.containsKey("lspatch") != true)
    }

    /**
     * Uninstalls a package using elevated Shizuku privileges.
     *
     * @param packageName Package to uninstall
     * @param intentSender Receives the uninstallation result status
     */
    fun uninstallPackage(packageName: String, intentSender: IntentSender) {
        packageInstaller.uninstall(packageName, intentSender)
    }

    /**
     * Triggers DEX optimization for a package.
     *
     * Forces the system to compile the app's DEX files, which can improve
     * startup performance after installation.
     *
     * @param packageName Package to optimize
     * @return true if optimization succeeded
     */
    fun performDexOptMode(packageName: String): Boolean {
        return iPackageManager.performDexOptMode(
            packageName,
            SystemProperties.getBoolean("dalvik.vm.usejitprofiles", false),
            "verify", true, true, null
        )
    }
}
