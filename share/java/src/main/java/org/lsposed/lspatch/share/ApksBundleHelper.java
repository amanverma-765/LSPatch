package org.lsposed.lspatch.share;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Utility class for handling Android App Bundle (.apks) files.
 *
 * <p>An .apks bundle is a ZIP archive containing multiple APK files, typically
 * a base APK plus split APKs for different screen densities, ABIs, or languages.
 * This format is commonly produced by Android App Bundles (AAB) and tools like
 * bundletool.
 *
 * <h2>Bundle Structure</h2>
 * <pre>
 * app.apks (ZIP)
 * ├── base.apk           - Main application APK
 * ├── split_config.arm64_v8a.apk   - Native libraries for arm64
 * ├── split_config.xxhdpi.apk      - Resources for xxhdpi screens
 * └── split_config.en.apk          - English language resources
 * </pre>
 *
 * <h2>Usage Examples</h2>
 * <pre>{@code
 * // Extract all APKs from a bundle
 * List<String> apkPaths = ApksBundleHelper.extractBundle(bundleFile, outputDir);
 *
 * // Create a bundle from patched APKs
 * List<File> patchedApks = Arrays.asList(base, split1, split2);
 * ApksBundleHelper.createBundle(patchedApks, outputBundle, true);
 * }</pre>
 *
 * <h2>Storage Method</h2>
 * APKs are stored using {@link ZipEntry#STORED} (no compression) for two reasons:
 * <ol>
 *   <li>APKs are already compressed, so re-compressing provides minimal benefit</li>
 *   <li>Uncompressed storage allows direct memory-mapping for faster reads</li>
 * </ol>
 *
 * @see Constants#PATCH_BUNDLE_SUFFIX
 */
public class ApksBundleHelper {

    /**
     * Checks if a file path represents an original (unpatched) .apks bundle.
     *
     * <p>This method returns {@code true} only for paths ending in ".apks" but
     * NOT "-lspatched.apks". Use {@link #isApksBundleAny(String)} to match both.
     *
     * @param path The file path to check, may be {@code null}
     * @return {@code true} if the path ends with ".apks" (excluding patched bundles)
     */
    public static boolean isApksBundle(String path) {
        return path != null && path.toLowerCase(Locale.ROOT).endsWith(Constants.PATCH_BUNDLE_SUFFIX.replace("-lspatched", ""));
    }

    /**
     * Checks if a file path represents any .apks bundle (original or patched).
     *
     * <p>Unlike {@link #isApksBundle(String)}, this matches both original ".apks"
     * files and patched "-lspatched.apks" files.
     *
     * @param path The file path to check, may be {@code null}
     * @return {@code true} if the path ends with ".apks"
     */
    public static boolean isApksBundleAny(String path) {
        return path != null && path.toLowerCase(Locale.ROOT).endsWith(".apks");
    }

    /**
     * Extract APK files from an .apks bundle to a destination directory.
     *
     * @param bundleFile The .apks bundle file
     * @param destDir    Directory to extract APKs to
     * @return List of extracted APK file paths
     * @throws IOException If extraction fails
     */
    public static List<String> extractBundle(File bundleFile, File destDir) throws IOException {
        if (!bundleFile.exists()) {
            throw new IOException("Bundle file does not exist: " + bundleFile.getAbsolutePath());
        }

        if (!destDir.exists()) {
            destDir.mkdirs();
        }

        List<String> extractedPaths = new ArrayList<>();

        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(bundleFile))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName();
                // Only extract .apk files, skip directories and other files
                if (entry.isDirectory() || !name.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                    zis.closeEntry();
                    continue;
                }

                // Handle nested paths - extract only the filename
                String fileName = new File(name).getName();
                File outFile = new File(destDir, fileName);

                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    copyStream(zis, fos);
                }

                extractedPaths.add(outFile.getAbsolutePath());
                zis.closeEntry();
            }
        }

        if (extractedPaths.isEmpty()) {
            throw new IOException("No APK files found in bundle: " + bundleFile.getAbsolutePath());
        }

        return extractedPaths;
    }

    /**
     * Extract APK files from an .apks bundle InputStream.
     * Useful for Android ContentResolver streams.
     *
     * @param bundleStream The .apks bundle input stream
     * @param destDir      Directory to extract APKs to
     * @return List of extracted APK file paths
     * @throws IOException If extraction fails
     */
    public static List<String> extractBundle(InputStream bundleStream, File destDir) throws IOException {
        if (!destDir.exists()) {
            destDir.mkdirs();
        }

        List<String> extractedPaths = new ArrayList<>();

        try (ZipInputStream zis = new ZipInputStream(bundleStream)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName();
                if (entry.isDirectory() || !name.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                    zis.closeEntry();
                    continue;
                }

                String fileName = new File(name).getName();
                File outFile = new File(destDir, fileName);

                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    copyStream(zis, fos);
                }

                extractedPaths.add(outFile.getAbsolutePath());
                zis.closeEntry();
            }
        }

        if (extractedPaths.isEmpty()) {
            throw new IOException("No APK files found in bundle");
        }

        return extractedPaths;
    }

    /**
     * Creates an .apks bundle from multiple APK files.
     *
     * <p>APKs are stored using {@link ZipEntry#STORED} (no compression) for optimal
     * performance. This requires pre-calculating CRC32 checksums for each file.
     *
     * <p>The bundle preserves only the filename of each APK, discarding any
     * directory structure. For example, "/path/to/base.apk" becomes "base.apk"
     * in the bundle.
     *
     * @param apkFiles   List of APK files to include in the bundle
     * @param bundleFile Output bundle file (will be overwritten if exists)
     * @throws IOException If reading APK files or writing bundle fails
     */
    public static void createBundle(List<File> apkFiles, File bundleFile) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(bundleFile))) {
            zos.setMethod(ZipOutputStream.STORED);

            for (File apkFile : apkFiles) {
                ZipEntry entry = new ZipEntry(apkFile.getName());
                entry.setMethod(ZipEntry.STORED);
                entry.setSize(apkFile.length());
                entry.setCompressedSize(apkFile.length());
                entry.setCrc(calculateCrc32(apkFile));

                zos.putNextEntry(entry);
                Files.copy(apkFile.toPath(), zos);
                zos.closeEntry();
            }
        }
    }

    /**
     * Creates an .apks bundle and optionally deletes the source APK files.
     *
     * <p>This is a convenience method that calls {@link #createBundle(List, File)}
     * and then deletes the source files if requested. Useful for patching workflows
     * where the individual patched APKs are no longer needed after bundling.
     *
     * @param apkFiles         List of APK files to include in the bundle
     * @param bundleFile       Output bundle file (will be overwritten if exists)
     * @param deleteSourceApks If {@code true}, delete source APK files after successful bundling
     * @throws IOException If reading APK files or writing bundle fails
     */
    public static void createBundle(List<File> apkFiles, File bundleFile, boolean deleteSourceApks) throws IOException {
        createBundle(apkFiles, bundleFile);

        if (deleteSourceApks) {
            for (File apkFile : apkFiles) {
                apkFile.delete();
            }
        }
    }

    /**
     * Calculates the CRC32 checksum for a file.
     *
     * <p>CRC32 checksums are required when creating ZIP entries with the
     * {@link ZipEntry#STORED} method, as the ZIP format requires a checksum
     * for uncompressed entries.
     *
     * @param file The file to calculate checksum for
     * @return The CRC32 checksum value
     * @throws IOException If reading the file fails
     */
    public static long calculateCrc32(File file) throws IOException {
        CRC32 crc = new CRC32();
        try (InputStream is = new FileInputStream(file)) {
            byte[] buffer = new byte[8192];
            int len;
            while ((len = is.read(buffer)) != -1) {
                crc.update(buffer, 0, len);
            }
        }
        return crc.getValue();
    }

    /**
     * Copies all bytes from an input stream to an output stream.
     *
     * @param in  Source input stream
     * @param out Destination output stream
     * @throws IOException If reading or writing fails
     */
    private static void copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[8192];
        int len;
        while ((len = in.read(buffer)) != -1) {
            out.write(buffer, 0, len);
        }
    }
}
