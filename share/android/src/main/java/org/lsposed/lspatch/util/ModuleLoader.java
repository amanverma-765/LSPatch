package org.lsposed.lspatch.util;

import android.os.SharedMemory;
import android.system.ErrnoException;
import android.system.OsConstants;
import android.util.Log;

import org.lsposed.lspd.models.PreLoadedApk;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.channels.Channels;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

/**
 * Utility class for pre-loading Xposed module APKs.
 *
 * <p>This class reads Xposed module APKs and extracts their DEX files, module class names,
 * and native library names for loading by the LSPosed framework. It uses {@link SharedMemory}
 * for efficient DEX sharing between processes.
 *
 * <h2>Module APK Structure</h2>
 * <p>Xposed modules follow a standard structure:
 * <pre>
 * module.apk
 * ├── classes.dex         - Primary DEX file
 * ├── classes2.dex        - Secondary DEX (optional, for multidex)
 * ├── ...
 * └── assets/
 *     ├── xposed_init     - Lists Xposed entry point class names
 *     └── native_init     - Lists native libraries to load (optional)
 * </pre>
 *
 * <h2>xposed_init Format</h2>
 * <p>Plain text file with one fully-qualified class name per line. Classes must implement
 * {@code IXposedHookLoadPackage} or similar Xposed interfaces. Lines starting with '#' are
 * comments.
 *
 * <h2>SharedMemory Usage</h2>
 * <p>DEX files are loaded into {@link SharedMemory} regions with read-only protection.
 * This allows efficient sharing of DEX data across the system without duplicating memory.
 *
 * @see PreLoadedApk
 */
public class ModuleLoader {

    /** Log tag for module loading messages. */
    private static final String TAG = "LSPatch";

    /**
     * Reads all DEX files from a module APK into SharedMemory regions.
     *
     * <p>This method iterates through classes.dex, classes2.dex, classes3.dex, etc.,
     * reading each into a SharedMemory region. The regions are set to read-only
     * after writing to prevent modification.
     *
     * <p>DEX files are loaded in order: classes.dex first, then classes2.dex, etc.
     * This matches the standard multidex ordering.
     *
     * @param apkFile        The module APK opened as a ZipFile
     * @param preLoadedDexes List to populate with SharedMemory regions containing DEX data
     */
    private static void readDexes(ZipFile apkFile, List<SharedMemory> preLoadedDexes) {
        int secondary = 2;
        for (var dexFile = apkFile.getEntry("classes.dex"); dexFile != null;
             dexFile = apkFile.getEntry("classes" + secondary + ".dex"), secondary++) {
            try (var in = apkFile.getInputStream(dexFile)) {
                var memory = SharedMemory.create(null, in.available());
                var byteBuffer = memory.mapReadWrite();
                Channels.newChannel(in).read(byteBuffer);
                SharedMemory.unmap(byteBuffer);
                memory.setProtect(OsConstants.PROT_READ);
                preLoadedDexes.add(memory);
            } catch (IOException | ErrnoException e) {
                Log.w(TAG, "Can not load " + dexFile + " in " + apkFile, e);
            }
        }
    }

    /**
     * Reads class or library names from a module's init file.
     *
     * <p>Parses a plain text file (xposed_init or native_init) containing one name per line.
     * Empty lines and lines starting with '#' (comments) are ignored.
     *
     * <p>For xposed_init: Names are fully-qualified class names implementing Xposed interfaces.
     * For native_init: Names are native library names (without "lib" prefix or ".so" suffix).
     *
     * @param apkFile  The module APK opened as a ZipFile
     * @param initName Path to the init file within the APK (e.g., "assets/xposed_init")
     * @param names    List to populate with parsed names
     */
    private static void readName(ZipFile apkFile, String initName, List<String> names) {
        var initEntry = apkFile.getEntry(initName);
        if (initEntry == null) return;
        try (var in = apkFile.getInputStream(initEntry)) {
            var reader = new BufferedReader(new InputStreamReader(in));
            String name;
            while ((name = reader.readLine()) != null) {
                name = name.trim();
                if (name.isEmpty() || name.startsWith("#")) continue;
                names.add(name);
            }
        } catch (IOException e) {
            Log.e(TAG, "Can not open " + initEntry, e);
        }
    }

    /**
     * Loads a Xposed module APK and prepares it for injection.
     *
     * <p>This method performs the complete module loading process:
     * <ol>
     *   <li>Opens the APK as a ZipFile</li>
     *   <li>Reads all DEX files into SharedMemory regions</li>
     *   <li>Parses xposed_init for module entry point classes</li>
     *   <li>Parses native_init for native library names (if present)</li>
     *   <li>Returns a {@link PreLoadedApk} containing all extracted data</li>
     * </ol>
     *
     * <p>The returned {@link PreLoadedApk} can be passed to the LSPosed framework
     * for module initialization.
     *
     * <h3>Validation</h3>
     * <p>Returns {@code null} if:
     * <ul>
     *   <li>Path is null</li>
     *   <li>APK cannot be opened</li>
     *   <li>No DEX files found</li>
     *   <li>No module class names found (missing or empty xposed_init)</li>
     * </ul>
     *
     * @param path File path to the module APK
     * @return {@link PreLoadedApk} with module data, or {@code null} if loading fails
     */
    public static PreLoadedApk loadModule(String path) {
        if (path == null) return null;
        var file = new PreLoadedApk();
        var preLoadedDexes = new ArrayList<SharedMemory>();
        var moduleClassNames = new ArrayList<String>(1);
        var moduleLibraryNames = new ArrayList<String>(1);
        try (var apkFile = new ZipFile(path)) {
            readDexes(apkFile, preLoadedDexes);
            readName(apkFile, "assets/xposed_init", moduleClassNames);
            readName(apkFile, "assets/native_init", moduleLibraryNames);
        } catch (IOException e) {
            Log.e(TAG, "Can not open " + path, e);
            return null;
        }
        if (preLoadedDexes.isEmpty()) return null;
        if (moduleClassNames.isEmpty()) return null;
        file.preLoadedDexes = preLoadedDexes;
        file.moduleClassNames = moduleClassNames;
        file.moduleLibraryNames = moduleLibraryNames;
        return file;
    }
}
