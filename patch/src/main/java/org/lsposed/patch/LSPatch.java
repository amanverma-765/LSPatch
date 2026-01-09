package org.lsposed.patch;

import static org.lsposed.lspatch.share.Constants.CONFIG_ASSET_PATH;
import static org.lsposed.lspatch.share.Constants.EMBEDDED_MODULES_ASSET_PATH;
import static org.lsposed.lspatch.share.Constants.LOADER_DEX_ASSET_PATH;
import static org.lsposed.lspatch.share.Constants.ORIGINAL_APK_ASSET_PATH;
import static org.lsposed.lspatch.share.Constants.PROXY_APP_COMPONENT_FACTORY;

import com.android.tools.build.apkzlib.sign.SigningExtension;
import com.android.tools.build.apkzlib.sign.SigningOptions;
import com.android.tools.build.apkzlib.zip.AlignmentRules;
import com.android.tools.build.apkzlib.zip.StoredEntry;
import com.android.tools.build.apkzlib.zip.ZFile;
import com.android.tools.build.apkzlib.zip.ZFileOptions;
import com.beust.jcommander.JCommander;
import com.beust.jcommander.Parameter;
import com.beust.jcommander.ParameterException;
import com.google.gson.Gson;
import com.wind.meditor.core.ManifestEditor;
import com.wind.meditor.property.AttributeItem;
import com.wind.meditor.property.ModificationProperty;
import com.wind.meditor.utils.NodeValue;

import org.apache.commons.io.FilenameUtils;
import org.lsposed.lspatch.share.ApksBundleHelper;
import org.lsposed.lspatch.share.Constants;
import org.lsposed.lspatch.share.LSPConfig;
import org.lsposed.lspatch.share.PatchConfig;
import org.lsposed.patch.util.ApkSignatureHelper;
import org.lsposed.patch.util.JavaLogger;
import org.lsposed.patch.util.Logger;
import org.lsposed.patch.util.ManifestParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Main entry point for the LSPatch command-line APK patching tool.
 *
 * <p>LSPatch modifies Android APK files to inject the LSPosed/Xposed framework,
 * enabling Xposed modules to function without root access. This class handles:
 * <ul>
 *   <li>Command-line argument parsing via JCommander</li>
 *   <li>APK extraction and modification using apkzlib</li>
 *   <li>AndroidManifest.xml modification to inject the custom AppComponentFactory</li>
 *   <li>Embedding of loader DEX files and native libraries</li>
 *   <li>APK re-signing with custom or default keystore</li>
 *   <li>Support for split APKs and .apks bundles</li>
 * </ul>
 *
 * <h2>Patching Process Overview</h2>
 * <ol>
 *   <li>Parse input APK(s) or extract from .apks bundle</li>
 *   <li>Store original APK at {@code assets/lspatch/origin.apk}</li>
 *   <li>Extract original signature for bypass (if enabled)</li>
 *   <li>Modify AndroidManifest.xml to use {@link org.lsposed.lspatch.share.Constants#PROXY_APP_COMPONENT_FACTORY}</li>
 *   <li>Inject metaloader.dex as classes.dex (bootstrap entry point)</li>
 *   <li>Add loader.dex and liblspatch.so for all architectures</li>
 *   <li>Embed Xposed modules (if not using manager mode)</li>
 *   <li>Re-sign the APK</li>
 * </ol>
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * # Basic patching
 * java -jar lspatch.jar app.apk -o output/
 *
 * # With signature bypass and debuggable flag
 * java -jar lspatch.jar app.apk -o output/ -l 2 -d
 *
 * # Embed modules directly
 * java -jar lspatch.jar app.apk -o output/ -m module1.apk -m module2.apk
 *
 * # Use manager mode (modules managed by LSPatch Manager app)
 * java -jar lspatch.jar app.apk -o output/ --manager
 * }</pre>
 *
 * @see org.lsposed.lspatch.share.PatchConfig
 * @see org.lsposed.lspatch.share.Constants
 */
public class LSPatch {

    /**
     * Exception thrown when a patching operation fails.
     *
     * <p>This error is thrown for various patching failures such as:
     * <ul>
     *   <li>Invalid or missing input APK</li>
     *   <li>Failed to extract original signature</li>
     *   <li>Manifest parsing errors</li>
     *   <li>Signing failures</li>
     * </ul>
     */
    static class PatchError extends Error {
        /**
         * Creates a patch error with a message and cause.
         *
         * @param message Description of the error
         * @param cause   The underlying exception
         */
        public PatchError(String message, Throwable cause) {
            super(message, cause);
        }

        /**
         * Creates a patch error with only a message.
         *
         * @param message Description of the error
         */
        PatchError(String message) {
            super(message);
        }
    }

    @Parameter(description = "apk(s) or .apks bundle(s)")
    private List<String> apkPaths = new ArrayList<>();

    @Parameter(names = {"-h", "--help"}, help = true, order = 0, description = "Print this message")
    private boolean help = false;

    @Parameter(names = {"-o", "--output"}, description = "Output directory")
    private String outputPath = ".";

    @Parameter(names = {"-f", "--force"}, description = "Force overwrite exists output file")
    private boolean forceOverwrite = false;

    @Parameter(names = {"-d", "--debuggable"}, description = "Set app to be debuggable")
    private boolean debuggableFlag = false;

    @Parameter(names = {"-l", "--sigbypasslv"}, description = "Signature bypass level. 0 (disable), 1 (pm), 2 (pm+openat). default 0")
    private int sigbypassLevel = 0;

    @Parameter(names = {"--injectdex"}, description = "Inject directly the loder dex file into the original application package")
    private boolean injectDex = false;

    @Parameter(names = {"-k", "--keystore"}, arity = 4, description = "Set custom signature keystore. Followed by 4 arguments: keystore path, keystore password, keystore alias, keystore alias password")
    private List<String> keystoreArgs = Arrays.asList(null, "123456", "key0", "123456");

    @Parameter(names = {"--manager"}, description = "Use manager (Cannot work with embedding modules)")
    private boolean useManager = false;

    @Parameter(names = {"-r", "--allowdown"}, description = "Allow downgrade installation by overriding versionCode to 1 (In most cases, the app can still get the correct versionCode)")
    private boolean overrideVersionCode = false;

    @Parameter(names = {"-v", "--verbose"}, description = "Verbose output")
    private boolean verbose = false;

    @Parameter(names = {"-m", "--embed"}, description = "Embed provided modules to apk")
    private List<String> modules = new ArrayList<>();

    /** Standard path to AndroidManifest.xml inside APK files. */
    private static final String ANDROID_MANIFEST_XML = "AndroidManifest.xml";

    /**
     * Set of supported CPU architectures for native library injection.
     * LSPatch includes liblspatch.so for each of these architectures.
     */
    private static final HashSet<String> ARCHES = new HashSet<>(Arrays.asList(
            "armeabi-v7a",
            "arm64-v8a",
            "x86",
            "x86_64"
    ));

    /**
     * ZFile options for APK alignment.
     * Native libraries (.so) and the embedded original APK are aligned to 4KB boundaries
     * for optimal memory-mapping performance on Android.
     */
    private static final ZFileOptions Z_FILE_OPTIONS = new ZFileOptions().setAlignmentRule(AlignmentRules.compose(
            AlignmentRules.constantForSuffix(".so", 4096),
            AlignmentRules.constantForSuffix(ORIGINAL_APK_ASSET_PATH, 4096)
    ));

    /** JCommander instance for parsing command-line arguments. */
    private final JCommander jCommander;

    /** Logger instance for outputting progress and error messages. */
    private final Logger logger;

    /**
     * Creates a new LSPatch instance with the specified logger and command-line arguments.
     *
     * <p>This constructor parses the command-line arguments and validates them.
     * If validation fails (e.g., no APK specified, conflicting options), the
     * {@link #help} flag is set to true.
     *
     * @param logger Logger implementation for output (e.g., {@link JavaLogger})
     * @param args   Command-line arguments
     */
    public LSPatch(Logger logger, String... args) {
        jCommander = JCommander.newBuilder().addObject(this).build();
        try {
            jCommander.parse(args);
        } catch (ParameterException e) {
            logger.e(e.getMessage() + "\n");
            help = true;
        }
        if (apkPaths == null || apkPaths.isEmpty()) {
            logger.e("No apk or .apks bundle specified\n");
            help = true;
        }
        if (!modules.isEmpty() && useManager) {
            logger.e("Should not use --embed and --manager at the same time\n");
            help = true;
        }

        this.logger = logger;
        logger.verbose = verbose;
    }

    /**
     * Main entry point for the LSPatch CLI tool.
     *
     * <p>Creates an LSPatch instance with a {@link JavaLogger} and executes
     * the patching operation. If help is requested or arguments are invalid,
     * prints usage information and exits.
     *
     * @param args Command-line arguments
     * @throws IOException If file operations fail
     */
    public static void main(String... args) throws IOException {
        LSPatch lspatch = new LSPatch(new JavaLogger(), args);
        if (lspatch.help) {
            lspatch.jCommander.usage();
            return;
        }
        try {
            lspatch.doCommandLine();
        } catch (PatchError e) {
            e.printStackTrace(System.err);
        }
    }

    /**
     * Executes the patching operation based on parsed command-line arguments.
     *
     * <p>This method orchestrates the full patching workflow:
     * <ol>
     *   <li>Expands .apks bundles to individual APKs (if applicable)</li>
     *   <li>Patches each APK using {@link #patch(File, File)}</li>
     *   <li>Bundles multiple patched APKs back into an .apks file (if applicable)</li>
     * </ol>
     *
     * <p>Output files are named using the pattern: {@code {basename}-{version}-lspatched.apk}
     *
     * @throws PatchError If patching fails
     * @throws IOException If file operations fail
     */
    public void doCommandLine() throws PatchError, IOException {
        var outputDir = new File(outputPath);
        outputDir.mkdirs();

        // Expand .apks bundles to individual APKs
        List<String> expandedApkPaths = new ArrayList<>();
        File tempDir = null;

        for (var path : apkPaths) {
            if (ApksBundleHelper.isApksBundleAny(path)) {
                logger.i("Extracting bundle: " + path);
                if (tempDir == null) {
                    tempDir = Files.createTempDirectory("lspatch-bundle-").toFile();
                    tempDir.deleteOnExit();
                }
                List<String> extracted = ApksBundleHelper.extractBundle(new File(path), tempDir);
                logger.i("Extracted " + extracted.size() + " APK(s) from bundle");
                for (String apkPath : extracted) {
                    logger.d("  - " + new File(apkPath).getName());
                }
                expandedApkPaths.addAll(extracted);
            } else {
                expandedApkPaths.add(path);
            }
        }

        // Update apkPaths for split detection logic in patch()
        apkPaths = expandedApkPaths;

        List<File> patchedFiles = new ArrayList<>();
        String basePackageName = null;

        for (var apk : apkPaths) {
            File srcApkFile = new File(apk).getAbsoluteFile();

            String apkFileName = srcApkFile.getName();

            File outputFile = new File(outputDir, String.format(
                    Locale.getDefault(), "%s-%d-lspatched.apk",
                    FilenameUtils.getBaseName(apkFileName),
                    LSPConfig.instance.VERSION_CODE)
            ).getAbsoluteFile();

            if (outputFile.exists() && !forceOverwrite)
                throw new PatchError(outputPath + " exists. Use --force to overwrite");
            logger.i("Processing " + srcApkFile + " -> " + outputFile);

            patch(srcApkFile, outputFile);
            patchedFiles.add(outputFile);

            // Extract package name from base APK (first non-split APK)
            if (basePackageName == null && !apkFileName.startsWith("split_")) {
                try (var zf = ZFile.openReadOnly(srcApkFile)) {
                    var manifestEntry = zf.get(ANDROID_MANIFEST_XML);
                    if (manifestEntry != null) {
                        try (var is = manifestEntry.open()) {
                            var parsed = ManifestParser.parseManifestFile(is);
                            if (parsed != null && parsed.packageName != null) {
                                basePackageName = parsed.packageName;
                            }
                        }
                    }
                } catch (Exception e) {
                    logger.d("Could not extract package name: " + e.getMessage());
                }
            }
        }

        // Bundle multiple APKs into a single .apks file
        if (patchedFiles.size() > 1) {
            String bundleName = basePackageName != null ? basePackageName : "bundle";
            File bundleFile = new File(outputDir, String.format(
                    Locale.getDefault(), "%s-%d-lspatched.apks",
                    bundleName,
                    LSPConfig.instance.VERSION_CODE)
            ).getAbsoluteFile();

            logger.i("Creating bundle: " + bundleFile.getName());
            for (File apkFile : patchedFiles) {
                logger.d("Adding to bundle: " + apkFile.getName());
            }

            ApksBundleHelper.createBundle(patchedFiles, bundleFile, true);
            logger.i("Done. Output bundle: " + bundleFile.getAbsolutePath());
        } else if (patchedFiles.size() == 1) {
            logger.i("Done. Output APK: " + patchedFiles.get(0).getAbsolutePath());
        }
    }

    /**
     * Patches a single APK file with the LSPatch framework.
     *
     * <p>This is the core patching method that modifies an APK to enable Xposed
     * module functionality. The patching process:
     * <ol>
     *   <li>Opens source APK and embeds it at {@code assets/lspatch/origin.apk}</li>
     *   <li>Sets up APK signing with default or custom keystore</li>
     *   <li>Extracts original signature (if signature bypass is enabled)</li>
     *   <li>Parses AndroidManifest.xml to extract appComponentFactory and minSdkVersion</li>
     *   <li>Modifies manifest to inject LSPatch's proxy AppComponentFactory</li>
     *   <li>Adds metaloader.dex as the bootstrap entry point</li>
     *   <li>Adds loader.dex and native libraries (if not using manager mode)</li>
     *   <li>Embeds Xposed modules (if specified)</li>
     *   <li>Signs and writes the patched APK</li>
     * </ol>
     *
     * <p>For split APKs (files starting with "split_"), only essential modifications
     * are applied: the APK is re-signed, and versionCode is updated if override is enabled.
     *
     * @param srcApkFile Source APK file to patch
     * @param outputFile Destination for the patched APK
     * @throws PatchError If patching fails (invalid APK, signing error, etc.)
     * @throws IOException If file operations fail
     */
    public void patch(File srcApkFile, File outputFile) throws PatchError, IOException {
        if (!srcApkFile.exists())
            throw new PatchError("The source apk file does not exit. Please provide a correct path.");

        outputFile.delete();

        logger.d("apk path: " + srcApkFile);

        logger.i("Parsing original apk...");

        try (var dstZFile = ZFile.openReadWrite(outputFile, Z_FILE_OPTIONS);
             var srcZFile = dstZFile.addNestedZip((ignore) -> ORIGINAL_APK_ASSET_PATH, srcApkFile, false)) {

            // sign apk
            try {
                var keyStore = KeyStore.getInstance(KeyStore.getDefaultType());
                if (keystoreArgs.get(0) == null) {
                    logger.i("Register apk signer with default keystore...");
                    try (var is = getClass().getClassLoader().getResourceAsStream("assets/keystore")) {
                        keyStore.load(is, keystoreArgs.get(1).toCharArray());
                    }
                } else {
                    logger.i("Register apk signer with custom keystore...");
                    try (var is = new FileInputStream(keystoreArgs.get(0))) {
                        keyStore.load(is, keystoreArgs.get(1).toCharArray());
                    }
                }
                var entry = (KeyStore.PrivateKeyEntry) keyStore.getEntry(keystoreArgs.get(2), new KeyStore.PasswordProtection(keystoreArgs.get(3).toCharArray()));
                new SigningExtension(SigningOptions.builder()
                        .setMinSdkVersion(28)
                        .setV2SigningEnabled(true)
                        .setCertificates((X509Certificate[]) entry.getCertificateChain())
                        .setKey(entry.getPrivateKey())
                        .build()).register(dstZFile);
            } catch (Exception e) {
                throw new PatchError("Failed to register signer", e);
            }

            String originalSignature = null;
            if (sigbypassLevel > 0) {
                originalSignature = ApkSignatureHelper.getApkSignInfo(srcApkFile.getAbsolutePath());
                if (originalSignature == null || originalSignature.isEmpty()) {
                    throw new PatchError("get original signature failed");
                }
                logger.d("Original signature\n" + originalSignature);
            }

            // copy out manifest file from zlib
            var manifestEntry = srcZFile.get(ANDROID_MANIFEST_XML);
            if (manifestEntry == null)
                throw new PatchError("Provided file is not a valid apk");

            // parse the app appComponentFactory full name from the manifest file
            final String appComponentFactory;
            int minSdkVersion;
            try (var is = manifestEntry.open()) {
                var pair = ManifestParser.parseManifestFile(is);
                if (pair == null)
                    throw new PatchError("Failed to parse AndroidManifest.xml");
                appComponentFactory = pair.appComponentFactory;
                minSdkVersion = pair.minSdkVersion;
                logger.d("original appComponentFactory class: " + appComponentFactory);
                logger.d("original minSdkVersion: " + minSdkVersion);
            }

            final boolean skipSplit = apkPaths.size() > 1 && srcApkFile.getName().startsWith("split_") && appComponentFactory == null;
            if (skipSplit) {
                logger.i("Packing split apk...");

                // Fix: Also modify split APK manifest when overrideVersionCode is set
                if (overrideVersionCode) {
                    logger.d("Updating split apk versionCode to 1");
                    ModificationProperty property = new ModificationProperty();
                    property.addManifestAttribute(new AttributeItem(NodeValue.Manifest.VERSION_CODE, 1));
                    var os = new ByteArrayOutputStream();
                    (new ManifestEditor(manifestEntry.open(), os, property)).processManifest();
                    os.flush();
                    os.close();
                    dstZFile.add(ANDROID_MANIFEST_XML, new ByteArrayInputStream(os.toByteArray()));
                }

                for (StoredEntry entry : srcZFile.entries()) {
                    String name = entry.getCentralDirectoryHeader().getName();
                    if (dstZFile.get(name) != null) continue;
                    if (name.startsWith("META-INF") && (name.endsWith(".SF") || name.endsWith(".MF") || name.endsWith(".RSA")))
                        continue;
                    srcZFile.addFileLink(name, name);
                }
                return;
            }

            logger.i("Patching apk...");
            // modify manifest
            final var config = new PatchConfig(useManager, debuggableFlag, overrideVersionCode, sigbypassLevel, originalSignature, appComponentFactory);
            final var configBytes = new Gson().toJson(config).getBytes(StandardCharsets.UTF_8);
            final var metadata = Base64.getEncoder().encodeToString(configBytes);
            try (var is = new ByteArrayInputStream(modifyManifestFile(manifestEntry.open(), metadata, minSdkVersion))) {
                dstZFile.add(ANDROID_MANIFEST_XML, is);
            } catch (Throwable e) {
                throw new PatchError("Error when modifying manifest", e);
            }

            logger.i("Adding config...");
            // save lspatch config to asset..
            try (var is = new ByteArrayInputStream(configBytes)) {
                dstZFile.add(CONFIG_ASSET_PATH, is);
            } catch (Throwable e) {
                throw new PatchError("Error when saving config");
            }

            logger.i("Adding metaloader dex...");
            try (var is = getClass().getClassLoader().getResourceAsStream(Constants.META_LOADER_DEX_ASSET_PATH)) {
                if (!injectDex) {
                    dstZFile.add("classes.dex", is);
                } else {
                    var dexCount = srcZFile.entries().stream().filter(entry -> {
                        var name = entry.getCentralDirectoryHeader().getName();
                        return name.startsWith("classes") && name.endsWith(".dex");
                    }).collect(Collectors.toList()).size() + 1;
                    dstZFile.add("classes" + dexCount + ".dex", is);
                }
            } catch (Throwable e) {
                throw new PatchError("Error when adding dex", e);
            }

            if (!useManager) {
                logger.i("Adding loader dex...");
                try (var is = getClass().getClassLoader().getResourceAsStream(LOADER_DEX_ASSET_PATH)) {
                    dstZFile.add(LOADER_DEX_ASSET_PATH, is);
                } catch (Throwable e) {
                    throw new PatchError("Error when adding assets", e);
                }

                logger.i("Adding native lib...");
                // copy so and dex files into the unzipped apk
                // do not put liblspatch.so into apk!lib because x86 native bridge causes crash
                for (String arch : ARCHES) {
                    String entryName = "assets/lspatch/so/" + arch + "/liblspatch.so";
                    try (var is = getClass().getClassLoader().getResourceAsStream(entryName)) {
                        dstZFile.add(entryName, is, false); // no compress for so
                    } catch (Throwable e) {
                        // More exception info
                        throw new PatchError("Error when adding native lib", e);
                    }
                    logger.d("added " + entryName);
                }

                logger.i("Embedding modules...");
                embedModules(dstZFile);
            }

            // create zip link
            logger.d("Creating nested apk link...");

            for (StoredEntry entry : srcZFile.entries()) {
                String name = entry.getCentralDirectoryHeader().getName();
                if (dstZFile.get(name) != null) continue;
                if (!injectDex && name.startsWith("classes") && name.endsWith(".dex")) continue;
                if (name.equals("AndroidManifest.xml")) continue;
                if (name.startsWith("META-INF") && (name.endsWith(".SF") || name.endsWith(".MF") || name.endsWith(".RSA"))) continue;
                srcZFile.addFileLink(name, name);
            }

            dstZFile.realign();

            logger.i("Writing apk...");
        }
        logger.i("Done. Output APK: " + outputFile.getAbsolutePath());
    }

    /**
     * Embeds Xposed modules into the patched APK.
     *
     * <p>For each module specified via the {@code -m/--embed} argument, this method:
     * <ol>
     *   <li>Opens the module APK and parses its package name from AndroidManifest.xml</li>
     *   <li>Adds the module APK to the patched APK at {@code assets/lspatch/modules/{packageName}.apk}</li>
     * </ol>
     *
     * <p>Embedded modules are loaded at runtime by the LSPatch loader without requiring
     * the LSPatch Manager app. This is useful for standalone patched APKs.
     *
     * @param zFile The ZFile representing the patched APK being built
     */
    private void embedModules(ZFile zFile) {
        for (var module : modules) {
            File file = new File(module);
            try (var apk = ZFile.openReadOnly(new File(module));
                 var fileIs = new FileInputStream(file);
                 var xmlIs = Objects.requireNonNull(apk.get(ANDROID_MANIFEST_XML)).open()
            ) {
                var manifest = Objects.requireNonNull(ManifestParser.parseManifestFile(xmlIs));
                var packageName = manifest.packageName;
                logger.i("  - " + packageName);
                zFile.add(EMBEDDED_MODULES_ASSET_PATH + packageName + ".apk", fileIs);
            } catch (NullPointerException | IOException e) {
                logger.e(module + " does not exist or is not a valid apk file.");
            }
        }
    }

    /**
     * Modifies the AndroidManifest.xml to inject LSPatch configuration.
     *
     * <p>This method makes the following modifications to the manifest:
     * <ul>
     *   <li>Sets {@code android:appComponentFactory} to LSPatch's proxy factory</li>
     *   <li>Optionally sets {@code android:debuggable="true"}</li>
     *   <li>Optionally overrides {@code android:versionCode} to 1</li>
     *   <li>Ensures {@code minSdkVersion} is at least 28 (Android 9)</li>
     *   <li>Adds "lspatch" metadata with Base64-encoded configuration</li>
     *   <li>Adds QUERY_ALL_PACKAGES permission (if using manager mode)</li>
     * </ul>
     *
     * <p>The metadata contains a Base64-encoded JSON {@link PatchConfig} that the
     * loader reads at runtime to determine patch settings.
     *
     * @param is            Input stream of the original AndroidManifest.xml
     * @param metadata      Base64-encoded PatchConfig JSON
     * @param minSdkVersion Original minSdkVersion from the manifest
     * @return Modified AndroidManifest.xml as a byte array
     * @throws IOException If reading or writing the manifest fails
     */
    private byte[] modifyManifestFile(InputStream is, String metadata, int minSdkVersion) throws IOException {
        ModificationProperty property = new ModificationProperty();

        if (overrideVersionCode)
            property.addManifestAttribute(new AttributeItem(NodeValue.Manifest.VERSION_CODE, 1));
        if (minSdkVersion < 28)
            property.addUsesSdkAttribute(new AttributeItem(NodeValue.UsesSDK.MIN_SDK_VERSION, 28));
        property.addApplicationAttribute(new AttributeItem(NodeValue.Application.DEBUGGABLE, debuggableFlag));
        property.addApplicationAttribute(new AttributeItem("appComponentFactory", PROXY_APP_COMPONENT_FACTORY));
        property.addMetaData(new ModificationProperty.MetaData("lspatch", metadata));
        // TODO: replace query_all with queries -> manager
        if (useManager)
            property.addUsesPermission("android.permission.QUERY_ALL_PACKAGES");

        var os = new ByteArrayOutputStream();
        (new ManifestEditor(is, os, property)).processManifest();
        is.close();
        os.flush();
        os.close();
        return os.toByteArray();
    }
}
