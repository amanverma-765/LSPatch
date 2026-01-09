package org.lsposed.lspatch.service;

import android.content.Context;
import android.os.Environment;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.util.Log;

import org.lsposed.lspatch.loader.util.FileUtils;
import org.lsposed.lspatch.share.Constants;
import org.lsposed.lspatch.util.ModuleLoader;
import org.lsposed.lspd.models.Module;
import org.lsposed.lspd.service.ILSPApplicationService;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

/**
 * Local (embedded) module service for standalone LSPatch mode.
 *
 * <p>When LSPatch operates in embedded mode ({@code useManager=false}),
 * Xposed modules are bundled directly into the patched APK's assets.
 * This service extracts and loads those embedded modules at runtime.
 *
 * <h2>Embedded Module Structure</h2>
 * <pre>
 * patched-app.apk
 * └── assets/
 *     └── lspatch/
 *         └── modules/
 *             ├── com.example.module1.apk
 *             └── com.example.module2.apk
 * </pre>
 *
 * <h2>Module Extraction</h2>
 * <p>Modules are extracted to the app's cache directory on first run:
 * {@code <cacheDir>/lspatch/<packageName>/<crc>.apk}
 *
 * <p>The CRC-based filename ensures modules are re-extracted when updated.
 *
 * @see RemoteApplicationService
 * @see ILSPApplicationService
 */
public class LocalApplicationService extends ILSPApplicationService.Stub {

    /** Log tag for local service messages. */
    private static final String TAG = "LSPatch";

    /** List of loaded modules extracted from APK assets. */
    private final List<Module> modules = new ArrayList<>();

    /**
     * Creates a new LocalApplicationService and extracts embedded modules.
     *
     * <p>This constructor:
     * <ol>
     *   <li>Lists all APKs in {@code assets/lspatch/modules/}</li>
     *   <li>Extracts each to the cache directory (if not already cached)</li>
     *   <li>Loads module DEX and metadata via {@link ModuleLoader}</li>
     * </ol>
     *
     * @param context Application context for asset access and cache directory
     */
    public LocalApplicationService(Context context) {
        try {
            for (var name : context.getAssets().list("lspatch/modules")) {
                String packageName = name.substring(0, name.length() - 4);
                String modulePath = context.getCacheDir() + "/lspatch/" + packageName + "/";
                String cacheApkPath;
                try (ZipFile sourceFile = new ZipFile(context.getPackageResourcePath())) {
                    cacheApkPath = modulePath + sourceFile.getEntry(Constants.EMBEDDED_MODULES_ASSET_PATH + name).getCrc() + ".apk";
                }

                if (!Files.exists(Paths.get(cacheApkPath))) {
                    Log.i(TAG, "Extract module apk: " + packageName);
                    FileUtils.deleteFolderIfExists(Paths.get(modulePath));
                    Files.createDirectories(Paths.get(modulePath));
                    try (var is = context.getAssets().open("lspatch/modules/" + name)) {
                        Files.copy(is, Paths.get(cacheApkPath));
                    }
                }

                var module = new Module();
                module.apkPath = cacheApkPath;
                module.packageName = packageName;
                module.file = ModuleLoader.loadModule(cacheApkPath);
                modules.add(module);
            }
        } catch (IOException e) {
            Log.e(TAG, "Error when initializing LocalApplicationServiceClient", e);
        }
    }

    /**
     * {@inheritDoc}
     * <p>Log muting is not supported in local mode.
     * @return Always {@code false}
     */
    @Override
    public boolean isLogMuted() throws RemoteException {
        return false;
    }

    /**
     * {@inheritDoc}
     * <p>Returns embedded modules loaded from APK assets.
     * @return List of embedded {@link Module} objects
     */
    @Override
    public List<Module> getLegacyModulesList() {
        return modules;
    }

    /**
     * {@inheritDoc}
     * <p>Modern module list is not supported in local mode.
     * @return Empty list (embedded modules use legacy format)
     */
    @Override
    public List<Module> getModulesList() {
        return new ArrayList<>();
    }

    /**
     * {@inheritDoc}
     * <p>Returns the standard shared_prefs directory for the given package.
     * @param packageName Package to get preferences path for
     * @return Absolute path to shared_prefs directory
     */
    @Override
    public String getPrefsPath(String packageName) {
        return new File(Environment.getDataDirectory(), "data/" + packageName + "/shared_prefs/").getAbsolutePath();
    }

    /**
     * {@inheritDoc}
     * <p>Manager binder injection is not supported in local mode.
     * @return Always {@code null}
     */
    @Override
    public ParcelFileDescriptor requestInjectedManagerBinder(List<IBinder> binder) {
        return null;
    }

    /** {@inheritDoc} */
    @Override
    public IBinder asBinder() {
        return this;
    }
}
