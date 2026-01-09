package org.lsposed.lspatch.share;

/**
 * Central constants used throughout LSPatch for asset paths, file naming, and configuration.
 *
 * <p>This class defines the standard locations where LSPatch stores its components
 * inside patched APKs, as well as signature bypass levels and other shared configuration.
 *
 * <h2>Asset Structure in Patched APKs</h2>
 * <pre>
 * patched.apk/
 * └── assets/
 *     └── lspatch/
 *         ├── config.json      - Patch configuration (PatchConfig)
 *         ├── metaloader.dex   - Bootstrap loader (runs first)
 *         ├── loader.dex       - Main LSPatch runtime loader
 *         ├── origin.apk       - Original unmodified APK
 *         └── modules/         - Embedded Xposed modules (if not using manager)
 * </pre>
 *
 * @see PatchConfig
 * @see org.lsposed.lspatch.metaloader.LSPAppComponentFactoryStub
 */
public class Constants {

    // ==================== Asset Paths ====================
    // These paths define where LSPatch components are stored inside patched APKs.

    /**
     * Path to the patch configuration JSON file inside the patched APK.
     * Contains serialized {@link PatchConfig} with settings like signature bypass level,
     * whether to use manager mode, and the original app's signature.
     */
    final static public String CONFIG_ASSET_PATH = "assets/lspatch/config.json";

    /**
     * Path to the main loader DEX file inside the patched APK.
     * This DEX contains the LSPatch runtime that initializes the Xposed framework
     * and loads modules. It is loaded by the meta-loader after native library initialization.
     */
    final static public String LOADER_DEX_ASSET_PATH = "assets/lspatch/loader.dex";

    /**
     * Path to the meta-loader DEX file inside the patched APK.
     * This is the bootstrap loader that runs first via the custom AppComponentFactory.
     * It detects the CPU architecture, loads the native library, and then loads the main loader.
     */
    final static public String META_LOADER_DEX_ASSET_PATH = "assets/lspatch/metaloader.dex";

    /**
     * Path to the original (unmodified) APK stored inside the patched APK.
     * Used for signature bypass - when apps verify their own APK signature,
     * LSPatch redirects file reads to this original APK.
     */
    final static public String ORIGINAL_APK_ASSET_PATH = "assets/lspatch/origin.apk";

    /**
     * Directory path for embedded Xposed modules inside the patched APK.
     * When not using manager mode, modules are bundled directly into the patched APK
     * and stored in this directory. Each module is stored as a separate APK file.
     */
    final static public String EMBEDDED_MODULES_ASSET_PATH = "assets/lspatch/modules/";

    // ==================== File Naming ====================
    // Suffixes and identifiers for patched output files.

    /**
     * File suffix for single patched APK files.
     * Example: "app.apk" becomes "app-lspatched.apk"
     */
    final static public String PATCH_FILE_SUFFIX = "-lspatched.apk";

    /**
     * File suffix for patched APK bundle files (split APKs).
     * An .apks bundle is a ZIP file containing base.apk and split APKs.
     * Example: "app.apks" becomes "app-lspatched.apks"
     *
     * @see ApksBundleHelper
     */
    final static public String PATCH_BUNDLE_SUFFIX = "-lspatched.apks";

    /**
     * Fully qualified class name of the custom AppComponentFactory injected into patched APKs.
     * This factory is set in the AndroidManifest.xml and serves as the entry point
     * for LSPatch initialization when the app starts.
     */
    final static public String PROXY_APP_COMPONENT_FACTORY = "org.lsposed.lspatch.metaloader.LSPAppComponentFactoryStub";

    /**
     * Package name of the LSPatch Manager application.
     * Used when running in manager mode to bind to the manager service for module discovery.
     */
    final static public String MANAGER_PACKAGE_NAME = "org.lsposed.lspatch";

    /**
     * Minimum version code required for rolling/incremental updates.
     * Apps with version codes below this cannot use certain update features.
     */
    final static public int MIN_ROLLING_VERSION_CODE = 348;

    // ==================== Signature Bypass Levels ====================
    // These levels control how aggressively LSPatch bypasses signature verification.
    // Higher levels provide better compatibility but may have performance impact.

    /**
     * Signature bypass disabled. No signature spoofing is performed.
     * Use this when the target app doesn't verify its own signature.
     */
    final static public int SIGBYPASS_LV_DISABLE = 0;

    /**
     * PackageManager-level signature bypass.
     * Hooks PackageManager APIs to return the original signature when queried.
     * Effective for apps that use PackageManager.getPackageInfo() for verification.
     */
    final static public int SIGBYPASS_LV_PM = 1;

    /**
     * PackageManager + openat() syscall bypass.
     * In addition to PM-level bypass, also hooks the openat() syscall to redirect
     * file reads of the patched APK to the original APK stored in assets.
     * Effective for apps that directly read and verify their APK file.
     */
    final static public int SIGBYPASS_LV_PM_OPENAT = 2;

    /**
     * Maximum/most aggressive signature bypass level.
     * Currently equivalent to {@link #SIGBYPASS_LV_PM_OPENAT}.
     * Reserved for future bypass methods.
     */
    final static public int SIGBYPASS_LV_MAX = 3;
}
