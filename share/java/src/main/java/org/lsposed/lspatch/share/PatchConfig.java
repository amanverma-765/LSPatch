package org.lsposed.lspatch.share;

/**
 * Configuration container for a patched APK.
 *
 * <p>This class holds all the settings applied during the patching process.
 * It is serialized to JSON and stored at {@link Constants#CONFIG_ASSET_PATH}
 * inside the patched APK. At runtime, the loader reads this configuration
 * to determine how to initialize LSPatch.
 *
 * <h2>Patching Modes</h2>
 * <ul>
 *   <li><b>Manager Mode</b> ({@link #useManager} = true): Modules are managed by the
 *       LSPatch Manager app. The patched app connects to the manager service at runtime
 *       to discover which modules to load.</li>
 *   <li><b>Embedded Mode</b> ({@link #useManager} = false): Modules are bundled directly
 *       inside the patched APK at {@link Constants#EMBEDDED_MODULES_ASSET_PATH}.
 *       No manager app required, but modules cannot be changed without re-patching.</li>
 * </ul>
 *
 * <h2>Signature Bypass</h2>
 * The {@link #sigBypassLevel} controls how LSPatch handles signature verification:
 * <ul>
 *   <li>{@link Constants#SIGBYPASS_LV_DISABLE} - No bypass</li>
 *   <li>{@link Constants#SIGBYPASS_LV_PM} - Hook PackageManager APIs</li>
 *   <li>{@link Constants#SIGBYPASS_LV_PM_OPENAT} - Hook PM + openat() syscall</li>
 * </ul>
 *
 * @see Constants
 * @see LSPConfig
 */
public class PatchConfig {

    /**
     * Whether to use the LSPatch Manager app for module management.
     *
     * <p>When {@code true}, the patched app will bind to the manager service
     * to discover and load Xposed modules. This allows changing modules without
     * re-patching the app.
     *
     * <p>When {@code false}, modules must be embedded directly in the patched APK.
     */
    public final boolean useManager;

    /**
     * Whether the patched app should be marked as debuggable.
     *
     * <p>When {@code true}, the {@code android:debuggable="true"} attribute is set
     * in the patched APK's manifest. This enables debugging with ADB and Android Studio,
     * but may trigger security checks in some apps.
     */
    public final boolean debuggable;

    /**
     * Whether to override the app's versionCode to 1.
     *
     * <p>When {@code true}, the patched APK's versionCode is set to 1.
     * This is useful for downgrading - it allows installing the patched version
     * over a newer version of the original app without uninstalling first.
     *
     * <p>Note: This may cause issues with apps that rely on versionCode for
     * data migration or feature flags.
     */
    public final boolean overrideVersionCode;

    /**
     * The signature bypass level to apply at runtime.
     *
     * <p>This determines how aggressively LSPatch spoofs the app's signature
     * to bypass self-verification checks. Higher levels provide better compatibility
     * but may have slight performance overhead.
     *
     * @see Constants#SIGBYPASS_LV_DISABLE
     * @see Constants#SIGBYPASS_LV_PM
     * @see Constants#SIGBYPASS_LV_PM_OPENAT
     * @see Constants#SIGBYPASS_LV_MAX
     */
    public final int sigBypassLevel;

    /**
     * The original APK's signature as a hex string.
     *
     * <p>This is extracted from the original APK before patching and stored here
     * for use by the signature bypass mechanism. When apps query their signature
     * via PackageManager, LSPatch returns this value instead of the patched APK's
     * actual signature.
     *
     * @see org.lsposed.patch.util.ApkSignatureHelper
     */
    public final String originalSignature;

    /**
     * The original app's AppComponentFactory class name, or {@code null} if none.
     *
     * <p>If the original app had a custom AppComponentFactory defined in its manifest,
     * that class name is stored here. LSPatch's proxy factory will delegate to this
     * original factory after performing its own initialization.
     *
     * <p>This ensures the original app's component creation logic is preserved.
     */
    public final String appComponentFactory;

    /**
     * Reference to the LSPatch version configuration.
     *
     * <p>Contains version information about LSPatch and the LSPosed core framework,
     * including API level, version codes, and version names. This is populated
     * at build time from git metadata.
     */
    public final LSPConfig lspConfig;

    /**
     * Creates a new patch configuration.
     *
     * @param useManager          Whether to use manager mode for module discovery
     * @param debuggable          Whether to make the patched app debuggable
     * @param overrideVersionCode Whether to force versionCode to 1
     * @param sigBypassLevel      Signature bypass level (0-3)
     * @param originalSignature   Original APK signature as hex string
     * @param appComponentFactory Original AppComponentFactory class name, or null
     */
    public PatchConfig(
            boolean useManager,
            boolean debuggable,
            boolean overrideVersionCode,
            int sigBypassLevel,
            String originalSignature,
            String appComponentFactory
    ) {
        this.useManager = useManager;
        this.debuggable = debuggable;
        this.overrideVersionCode = overrideVersionCode;
        this.sigBypassLevel = sigBypassLevel;
        this.originalSignature = originalSignature;
        this.appComponentFactory = appComponentFactory;
        this.lspConfig = LSPConfig.instance;
    }
}
