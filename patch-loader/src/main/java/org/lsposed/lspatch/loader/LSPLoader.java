package org.lsposed.lspatch.loader;

import android.app.ActivityThread;
import android.app.LoadedApk;
import android.content.res.XResources;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedInit;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Xposed module loader for LSPatch.
 *
 * <p>This class bridges the LSPatch runtime with the Xposed framework by
 * triggering the module callback system. It creates a LoadPackageParam
 * with the target app's information and invokes all registered module callbacks.
 *
 * <h2>Module Callback Flow</h2>
 * <ol>
 *   <li>Modules register callbacks via {@code IXposedHookLoadPackage}</li>
 *   <li>LSPatch calls {@link #initModules(LoadedApk)} during app startup</li>
 *   <li>Each registered callback receives a {@link XC_LoadPackage.LoadPackageParam}</li>
 *   <li>Modules use the param to identify the target app and apply hooks</li>
 * </ol>
 *
 * @see XC_LoadPackage.LoadPackageParam
 * @see XposedInit
 */
public class LSPLoader {

    /**
     * Initializes Xposed modules for the loaded application.
     *
     * <p>This method performs the following setup:
     * <ol>
     *   <li>Registers the package as loaded in this process</li>
     *   <li>Sets up resource directory mapping for resource hooks</li>
     *   <li>Creates a {@link XC_LoadPackage.LoadPackageParam} with app info</li>
     *   <li>Invokes all registered {@code IXposedHookLoadPackage} callbacks</li>
     * </ol>
     *
     * <p>The {@code isFirstApplication} flag is always set to {@code true} since
     * LSPatch only hooks the main application, not shared process apps.
     *
     * @param loadedApk The LoadedApk instance for the target application
     */
    public static void initModules(LoadedApk loadedApk) {
        XposedInit.loadedPackagesInProcess.add(loadedApk.getPackageName());
        XResources.setPackageNameForResDir(loadedApk.getPackageName(), loadedApk.getResDir());
        XC_LoadPackage.LoadPackageParam lpparam = new XC_LoadPackage.LoadPackageParam(
                XposedBridge.sLoadedPackageCallbacks);
        lpparam.packageName = loadedApk.getPackageName();
        lpparam.processName = ActivityThread.currentProcessName();
        lpparam.classLoader = loadedApk.getClassLoader();
        lpparam.appInfo = loadedApk.getApplicationInfo();
        lpparam.isFirstApplication = true;
        XC_LoadPackage.callAll(lpparam);
    }
}
