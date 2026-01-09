package org.lsposed.lspatch.metaloader;

import android.annotation.SuppressLint;
import android.app.AppComponentFactory;
import android.app.ActivityThread;
import android.content.pm.ApplicationInfo;
import android.content.pm.IPackageManager;
import android.os.Build;
import android.os.Process;
import android.os.ServiceManager;
import android.util.JsonReader;
import android.util.Log;

import org.lsposed.hiddenapibypass.HiddenApiBypass;
import org.lsposed.lspatch.share.Constants;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.zip.ZipFile;

/**
 * Bootstrap entry point for LSPatch-patched applications.
 *
 * <p>This class is injected into patched APKs as the {@code android:appComponentFactory}
 * in AndroidManifest.xml. When Android creates the Application instance, this factory
 * is instantiated first, allowing LSPatch to initialize before any app code runs.
 *
 * <h2>Initialization Flow</h2>
 * <ol>
 *   <li>Android loads this class as the AppComponentFactory</li>
 *   <li>Static initializer runs, calling {@link #bootstrap()}</li>
 *   <li>Bootstrap detects CPU architecture (arm, arm64, x86, x86_64)</li>
 *   <li>Reads config.json to determine manager vs embedded mode</li>
 *   <li>Loads loader.dex bytes into {@link #dex} field</li>
 *   <li>Loads liblspatch.so native library</li>
 *   <li>Native code takes over and initializes the Xposed framework</li>
 * </ol>
 *
 * <h2>Bootstrap Modes</h2>
 * <ul>
 *   <li><b>Manager Mode</b>: Loads loader.dex and liblspatch.so from the LSPatch Manager
 *       app's APK. Requires Manager to be installed.</li>
 *   <li><b>Embedded Mode</b>: Loads loader.dex and liblspatch.so from the patched APK's
 *       own assets. Standalone, no Manager required.</li>
 * </ul>
 *
 * <h2>App Zygote Handling</h2>
 * <p>For isolated processes (app zygote), the static initializer skips loading
 * to avoid crashes. The ActivityThread check detects this scenario.
 *
 * @see org.lsposed.lspatch.share.Constants#PROXY_APP_COMPONENT_FACTORY
 * @see org.lsposed.lspatch.share.PatchConfig#useManager
 */
@SuppressLint("UnsafeDynamicallyLoadedCode")
public class LSPAppComponentFactoryStub extends AppComponentFactory {

    /** Log tag for meta-loader messages. */
    private static final String TAG = "LSPatch-MetaLoader";

    /**
     * Maps VM instruction set names to Android ABI names.
     * Used to locate the correct native library for the current CPU architecture.
     */
    private static final Map<String, String> archToLib = new HashMap<String, String>(4);

    /**
     * Raw bytes of the loader.dex file.
     *
     * <p>This field is populated during bootstrap and later used by the native code
     * to create an InMemoryDexClassLoader. The DEX contains the main LSPatch runtime
     * that initializes the Xposed framework.
     */
    public static byte[] dex;

    /*
     * Static initializer - the entry point for LSPatch initialization.
     *
     * Checks if running in an app zygote (isolated process) and skips loading
     * to prevent crashes. For normal app processes, calls bootstrap() to
     * initialize LSPatch.
     */
    static {
        final boolean appZygote = ActivityThread.currentActivityThread() == null;
        if (appZygote) {
            Log.i(TAG, "Skip loading liblspatch.so for appZygote");
        } else {
            bootstrap();
        }
    }

    /**
     * Performs the LSPatch bootstrap sequence.
     *
     * <p>This method:
     * <ol>
     *   <li>Detects the CPU architecture using {@code VMRuntime.vmInstructionSet()}</li>
     *   <li>Reads the patch configuration from {@code assets/lspatch/config.json}</li>
     *   <li>Loads loader.dex bytes (from Manager APK or embedded assets)</li>
     *   <li>Loads liblspatch.so native library</li>
     * </ol>
     *
     * <p>After this method completes, the native library's JNI_OnLoad will take over
     * and complete the Xposed framework initialization.
     *
     * @throws ExceptionInInitializerError If any step fails
     */
    private static void bootstrap() {
        try {
            archToLib.put("arm", "armeabi-v7a");
            archToLib.put("arm64", "arm64-v8a");
            archToLib.put("x86", "x86");
            archToLib.put("x86_64", "x86_64");

            var cl = Objects.requireNonNull(LSPAppComponentFactoryStub.class.getClassLoader());
            Class<?> VMRuntime = Class.forName("dalvik.system.VMRuntime");
            Method getRuntime = VMRuntime.getDeclaredMethod("getRuntime");
            getRuntime.setAccessible(true);
            Method vmInstructionSet = VMRuntime.getDeclaredMethod("vmInstructionSet");
            vmInstructionSet.setAccessible(true);
            String arch = (String) vmInstructionSet.invoke(getRuntime.invoke(null));
            String libName = archToLib.get(arch);

            boolean useManager = false;
            String soPath;

            try (var is = cl.getResourceAsStream(Constants.CONFIG_ASSET_PATH);
                 var reader = new JsonReader(new InputStreamReader(is))) {
                reader.beginObject();
                while (reader.hasNext()) {
                    var name = reader.nextName();
                    if (name.equals("useManager")) {
                        useManager = reader.nextBoolean();
                        break;
                    } else {
                        reader.skipValue();
                    }
                }
            }

            if (useManager) {
                Log.i(TAG, "Bootstrap loader from manager");
                var ipm = IPackageManager.Stub.asInterface(ServiceManager.getService("package"));
                ApplicationInfo manager;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    manager = (ApplicationInfo) HiddenApiBypass.invoke(IPackageManager.class, ipm, "getApplicationInfo", Constants.MANAGER_PACKAGE_NAME, 0L, Process.myUid() / 100000);
                } else {
                    manager = ipm.getApplicationInfo(Constants.MANAGER_PACKAGE_NAME, 0, Process.myUid() / 100000);
                }
                try (var zip = new ZipFile(new File(manager.sourceDir));
                     var is = zip.getInputStream(zip.getEntry(Constants.LOADER_DEX_ASSET_PATH));
                     var os = new ByteArrayOutputStream()) {
                    transfer(is, os);
                    dex = os.toByteArray();
                }
                soPath = manager.sourceDir + "!/assets/lspatch/so/" + libName + "/liblspatch.so";
            } else {
                Log.i(TAG, "Bootstrap loader from embedment");
                try (var is = cl.getResourceAsStream(Constants.LOADER_DEX_ASSET_PATH);
                     var os = new ByteArrayOutputStream()) {
                    transfer(is, os);
                    dex = os.toByteArray();
                }
                soPath = cl.getResource("assets/lspatch/so/" + libName + "/liblspatch.so").getPath().substring(5);
            }

            System.load(soPath);
        } catch (Throwable e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    /**
     * Copies all bytes from an input stream to an output stream.
     *
     * <p>Used to read DEX file bytes into a ByteArrayOutputStream for later
     * loading via InMemoryDexClassLoader.
     *
     * @param is Source input stream (e.g., from ZIP entry)
     * @param os Destination output stream (e.g., ByteArrayOutputStream)
     * @throws IOException If reading or writing fails
     */
    private static void transfer(InputStream is, OutputStream os) throws IOException {
        byte[] buffer = new byte[8192];
        int n;
        while (-1 != (n = is.read(buffer))) {
            os.write(buffer, 0, n);
        }
    }
}
