package org.lsposed.lspatch.loader;

import static org.lsposed.lspatch.share.Constants.CONFIG_ASSET_PATH;
import static org.lsposed.lspatch.share.Constants.ORIGINAL_APK_ASSET_PATH;

import android.app.ActivityThread;
import android.app.LoadedApk;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.res.CompatibilityInfo;
import android.os.Build;
import android.os.RemoteException;
import android.system.Os;
import android.util.Log;

import org.lsposed.lspatch.loader.util.FileUtils;
import org.lsposed.lspatch.loader.util.XLog;
import org.lsposed.lspatch.service.LocalApplicationService;
import org.lsposed.lspatch.service.RemoteApplicationService;
import org.lsposed.lspd.core.Startup;
import org.lsposed.lspd.service.ILSPApplicationService;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import java.util.zip.ZipFile;

import de.robv.android.xposed.XposedHelpers;
import hidden.HiddenApiBridge;

/**
 * Main runtime orchestrator for LSPatch in patched applications.
 *
 * <p>This class is the Java-side entry point called by the native code after
 * liblspatch.so initializes. It handles the complete runtime setup including:
 * <ul>
 *   <li>Extracting and loading the original APK from assets</li>
 *   <li>Setting up the application context with correct paths</li>
 *   <li>Initializing the LSPosed Xposed framework</li>
 *   <li>Loading and activating Xposed modules</li>
 *   <li>Applying signature bypass hooks</li>
 * </ul>
 *
 * <h2>Initialization Flow</h2>
 * <ol>
 *   <li>{@link #onLoad()} is called from native JNI_OnLoad</li>
 *   <li>{@link #createLoadedApkWithContext()} extracts original APK and sets up context</li>
 *   <li>{@link #disableProfile(Context)} prevents ART profile compilation</li>
 *   <li>LSPosed framework is initialized via {@code Startup.initXposed()}</li>
 *   <li>{@link LSPLoader#initModules(LoadedApk)} loads Xposed modules</li>
 *   <li>{@link #switchAllClassLoader()} replaces classloaders</li>
 *   <li>{@link SigBypass#doSigBypass(Context, int)} applies signature hooks</li>
 * </ol>
 *
 * <h2>Why Disable Profiles?</h2>
 * <p>ART profiles (.prof files) are used for ahead-of-time compilation. LSPatch disables
 * them because profile-guided compilation could cause issues with hooked methods.
 *
 * @see LSPLoader
 * @see SigBypass
 */
@SuppressWarnings("unused")
public class LSPApplication {

    /** Log tag for LSPatch runtime messages. */
    private static final String TAG = "LSPatch";

    /**
     * First UID in the app zygote isolated UID range.
     * UIDs >= 90000 (relative to user) indicate isolated processes.
     */
    private static final int FIRST_APP_ZYGOTE_ISOLATED_UID = 90000;

    /** Number of UIDs per Android user (used to normalize UIDs to user-relative values). */
    private static final int PER_USER_RANGE = 100000;

    /** The current ActivityThread instance. */
    private static ActivityThread activityThread;

    /** LoadedApk for the patched stub (contains LSPatch loaders). */
    private static LoadedApk stubLoadedApk;

    /** LoadedApk for the original application. */
    private static LoadedApk appLoadedApk;

    /** Parsed patch configuration from config.json. */
    private static JSONObject config;

    /**
     * Checks if the current process is an isolated process (app zygote).
     *
     * <p>Isolated processes have UIDs in a special range and should skip
     * LSPatch initialization to avoid crashes.
     *
     * @return {@code true} if running in an isolated process
     */
    public static boolean isIsolated() {
        return (android.os.Process.myUid() % PER_USER_RANGE) >= FIRST_APP_ZYGOTE_ISOLATED_UID;
    }

    /**
     * Main entry point called from native JNI_OnLoad.
     *
     * <p>This method orchestrates the complete LSPatch initialization sequence:
     * <ol>
     *   <li>Skips initialization for isolated processes (app zygote)</li>
     *   <li>Creates the application context with extracted original APK</li>
     *   <li>Initializes the application service (local or remote)</li>
     *   <li>Disables ART profile compilation</li>
     *   <li>Bootstraps the Xposed framework</li>
     *   <li>Loads Xposed modules</li>
     *   <li>Switches classloaders and applies signature bypass</li>
     * </ol>
     *
     * @throws RemoteException If remote service communication fails (manager mode)
     * @throws IOException If APK extraction or file operations fail
     */
    public static void onLoad() throws RemoteException, IOException {
        if (isIsolated()) {
            XLog.d(TAG, "Skip isolated process");
            return;
        }
        activityThread = ActivityThread.currentActivityThread();
        var context = createLoadedApkWithContext();
        if (context == null) {
            XLog.e(TAG, "Error when creating context");
            return;
        }

        Log.d(TAG, "Initialize service client");
        ILSPApplicationService service;
        if (config.optBoolean("useManager")) {
            service = new RemoteApplicationService(context);
        } else {
            service = new LocalApplicationService(context);
        }

        disableProfile(context);
        Startup.initXposed(false, ActivityThread.currentProcessName(), context.getApplicationInfo().dataDir, service);
        Startup.bootstrapXposed();
        // WARN: Since it uses `XResource`, the following class should not be initialized
        // before forkPostCommon is invoke. Otherwise, you will get failure of XResources
        Log.i(TAG, "Load modules");
        LSPLoader.initModules(appLoadedApk);
        Log.i(TAG, "Modules initialized");

        switchAllClassLoader();
        SigBypass.doSigBypass(context, config.optInt("sigBypassLevel"));

        Log.i(TAG, "LSPatch bootstrap completed");
    }

    /**
     * Creates a LoadedApk instance with the original APK and returns an app context.
     *
     * <p>This method performs critical setup work:
     * <ol>
     *   <li>Reads patch configuration from {@code assets/lspatch/config.json}</li>
     *   <li>Extracts the original APK from assets to the app's cache directory</li>
     *   <li>Updates ApplicationInfo to point to the extracted APK</li>
     *   <li>Creates a new LoadedApk for the original application</li>
     *   <li>Fixes ActivityClientRecord references to use the new LoadedApk</li>
     *   <li>Creates and returns an application context</li>
     * </ol>
     *
     * <h3>APK Extraction</h3>
     * <p>The original APK is extracted to {@code <dataDir>/cache/lspatch/origin/<crc>.apk}.
     * The CRC-based filename ensures the APK is re-extracted when updated.
     *
     * @return Application context for the original app, or {@code null} if setup fails
     */
    private static Context createLoadedApkWithContext() {
        try {
            var mBoundApplication = XposedHelpers.getObjectField(activityThread, "mBoundApplication");

            stubLoadedApk = (LoadedApk) XposedHelpers.getObjectField(mBoundApplication, "info");
            var appInfo = (ApplicationInfo) XposedHelpers.getObjectField(mBoundApplication, "appInfo");
            var compatInfo = (CompatibilityInfo) XposedHelpers.getObjectField(mBoundApplication, "compatInfo");
            var baseClassLoader = stubLoadedApk.getClassLoader();

            try (var is = baseClassLoader.getResourceAsStream(CONFIG_ASSET_PATH)) {
                BufferedReader streamReader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
                config = new JSONObject(streamReader.lines().collect(Collectors.joining()));
            } catch (Throwable e) {
                Log.e(TAG, "Failed to parse config file", e);
                return null;
            }
            Log.i(TAG, "Use manager: " + config.optBoolean("useManager"));
            Log.i(TAG, "Signature bypass level: " + config.optInt("sigBypassLevel"));

            Path originPath = Paths.get(appInfo.dataDir, "cache/lspatch/origin/");
            Path cacheApkPath;
            try (ZipFile sourceFile = new ZipFile(appInfo.sourceDir)) {
                cacheApkPath = originPath.resolve(sourceFile.getEntry(ORIGINAL_APK_ASSET_PATH).getCrc() + ".apk");
            }

            appInfo.sourceDir = cacheApkPath.toString();
            appInfo.publicSourceDir = cacheApkPath.toString();
            if (config.has("appComponentFactory")) {
                appInfo.appComponentFactory = config.optString("appComponentFactory");
            }

            if (!Files.exists(cacheApkPath)) {
                Log.i(TAG, "Extract original apk");
                FileUtils.deleteFolderIfExists(originPath);
                Files.createDirectories(originPath);
                try (InputStream is = baseClassLoader.getResourceAsStream(ORIGINAL_APK_ASSET_PATH)) {
                    Files.copy(is, cacheApkPath);
                }
            }
            cacheApkPath.toFile().setWritable(false);

            var mPackages = (Map<?, ?>) XposedHelpers.getObjectField(activityThread, "mPackages");
            mPackages.remove(appInfo.packageName);
            appLoadedApk = activityThread.getPackageInfoNoCheck(appInfo, compatInfo);
            XposedHelpers.setObjectField(mBoundApplication, "info", appLoadedApk);

            var activityClientRecordClass = XposedHelpers.findClass("android.app.ActivityThread$ActivityClientRecord", ActivityThread.class.getClassLoader());
            var fixActivityClientRecord = (BiConsumer<Object, Object>) (k, v) -> {
                if (activityClientRecordClass.isInstance(v)) {
                    var pkgInfo = XposedHelpers.getObjectField(v, "packageInfo");
                    if (pkgInfo == stubLoadedApk) {
                        Log.d(TAG, "fix loadedapk from ActivityClientRecord");
                        XposedHelpers.setObjectField(v, "packageInfo", appLoadedApk);
                    }
                }
            };
            var mActivities = (Map<?, ?>) XposedHelpers.getObjectField(activityThread, "mActivities");
            mActivities.forEach(fixActivityClientRecord);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    var mLaunchingActivities = (Map<?, ?>) XposedHelpers.getObjectField(activityThread, "mLaunchingActivities");
                    mLaunchingActivities.forEach(fixActivityClientRecord);
                }
            } catch (Throwable ignored) {
            }
            Log.i(TAG, "hooked app initialized: " + appLoadedApk);

            var context = (Context) XposedHelpers.callStaticMethod(Class.forName("android.app.ContextImpl"), "createAppContext", activityThread, stubLoadedApk);
            if (config.has("appComponentFactory")) {
                try {
                    context.getClassLoader().loadClass(appInfo.appComponentFactory);
                } catch (ClassNotFoundException e) { // This will happen on some strange shells like 360
                    Log.w(TAG, "Original AppComponentFactory not found: " + appInfo.appComponentFactory);
                    appInfo.appComponentFactory = null;
                }
            }
            return context;
        } catch (Throwable e) {
            Log.e(TAG, "createLoadedApk", e);
            return null;
        }
    }

    /**
     * Disables ART profile compilation for the patched application.
     *
     * <p>ART profiles (.prof files) are used for profile-guided compilation (PGC).
     * LSPatch disables them because:
     * <ul>
     *   <li>PGC could inline or optimize hooked methods, breaking hooks</li>
     *   <li>Profile data from the stub APK doesn't match the original app</li>
     *   <li>Prevents performance regression from mismatched profiles</li>
     * </ul>
     *
     * <p>This method creates empty, read-only profile files for each code path
     * (primary APK and split APKs). Profile files are located at:
     * {@code /data/misc/profiles/cur/<user>/<package>/primary.prof}
     *
     * @param context Application context used to get package info and code paths
     */
    public static void disableProfile(Context context) {
        final ArrayList<String> codePaths = new ArrayList<>();
        var appInfo = context.getApplicationInfo();
        var pkgName = context.getPackageName();
        if (appInfo == null) return;
        if ((appInfo.flags & ApplicationInfo.FLAG_HAS_CODE) != 0) {
            codePaths.add(appInfo.sourceDir);
        }
        if (appInfo.splitSourceDirs != null) {
            Collections.addAll(codePaths, appInfo.splitSourceDirs);
        }

        if (codePaths.isEmpty()) {
            // If there are no code paths there's no need to setup a profile file and register with
            // the runtime,
            return;
        }

        var profileDir = HiddenApiBridge.Environment_getDataProfilesDePackageDirectory(appInfo.uid / PER_USER_RANGE, pkgName);

        var attrs = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("r--------"));

        for (int i = codePaths.size() - 1; i >= 0; i--) {
            String splitName = i == 0 ? null : appInfo.splitNames[i - 1];
            File curProfileFile = new File(profileDir, splitName == null ? "primary.prof" : splitName + ".split.prof").getAbsoluteFile();
            Log.d(TAG, "Processing " + curProfileFile.getAbsolutePath());
            try {
                if (!curProfileFile.exists()) {
                    Files.createFile(curProfileFile.toPath(), attrs);
                    continue;
                }
                if (!curProfileFile.canWrite() && Files.size(curProfileFile.toPath()) == 0) {
                    Log.d(TAG, "Skip profile " + curProfileFile.getAbsolutePath());
                    continue;
                }
                if (curProfileFile.exists() && !curProfileFile.delete()) {
                    try (var writer = new FileOutputStream(curProfileFile)) {
                        Log.d(TAG, "Failed to delete, try to clear content " + curProfileFile.getAbsolutePath());
                    } catch (Throwable e) {
                        Log.e(TAG, "Failed to delete and clear profile file " + curProfileFile.getAbsolutePath(), e);
                    }
                    Os.chmod(curProfileFile.getAbsolutePath(), 00400);
                }
            } catch (Throwable e) {
                Log.e(TAG, "Failed to disable profile file " + curProfileFile.getAbsolutePath(), e);
            }
        }
    }

    /**
     * Copies ClassLoader references from the original LoadedApk to the stub LoadedApk.
     *
     * <p>After the original app's LoadedApk is created, its ClassLoader needs to be
     * accessible from the stub's LoadedApk. This method uses reflection to copy
     * all ClassLoader-type fields from {@link #appLoadedApk} to {@link #stubLoadedApk}.
     *
     * <p>This ensures that code running in the stub context can still load
     * classes from the original application.
     */
    private static void switchAllClassLoader() {
        var fields = LoadedApk.class.getDeclaredFields();
        for (Field field : fields) {
            if (field.getType() == ClassLoader.class) {
                var obj = XposedHelpers.getObjectField(appLoadedApk, field.getName());
                XposedHelpers.setObjectField(stubLoadedApk, field.getName(), obj);
            }
        }
    }
}
