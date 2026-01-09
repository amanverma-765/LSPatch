package org.lsposed.patch.util;

import com.wind.meditor.utils.Utils;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

import pxb.android.axml.AxmlParser;

/**
 * Parser for Android binary AndroidManifest.xml files.
 *
 * <p>This class extracts key metadata from the binary XML format used in APK files.
 * Unlike the text XML format used during development, APKs contain a compiled binary
 * representation that requires special parsing.
 *
 * <h2>Extracted Information</h2>
 * <ul>
 *   <li><b>packageName</b>: The app's package identifier (e.g., "com.example.app")</li>
 *   <li><b>appComponentFactory</b>: Custom AppComponentFactory class, if specified</li>
 *   <li><b>minSdkVersion</b>: Minimum Android API level required</li>
 * </ul>
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * try (InputStream is = apkZFile.get("AndroidManifest.xml").open()) {
 *     ManifestParser.Pair info = ManifestParser.parseManifestFile(is);
 *     System.out.println("Package: " + info.packageName);
 *     System.out.println("Factory: " + info.appComponentFactory);
 *     System.out.println("MinSDK: " + info.minSdkVersion);
 * }
 * }</pre>
 *
 * @see org.lsposed.patch.LSPatch
 */
public class ManifestParser {

    /**
     * Parses an AndroidManifest.xml binary stream and extracts key metadata.
     *
     * <p>This method uses the AxmlParser to read the binary XML format and
     * extracts the package name, appComponentFactory, and minSdkVersion.
     * The parser stops early once all required values are found.
     *
     * @param is Input stream of the binary AndroidManifest.xml
     * @return {@link Pair} containing extracted metadata, or {@code null} if parsing fails
     * @throws IOException If reading the stream fails
     */
    public static Pair parseManifestFile(InputStream is) throws IOException {
        AxmlParser parser = new AxmlParser(Utils.getBytesFromInputStream(is));
        String packageName = null;
        String appComponentFactory = null;
        int minSdkVersion = 0;
        try {

            while (true) {
                int type = parser.next();
                if (type == AxmlParser.END_FILE) {
                    break;
                }
                if (type == AxmlParser.START_TAG) {
                    int attrCount = parser.getAttributeCount();
                    for (int i = 0; i < attrCount; i++) {
                        String attrName = parser.getAttrName(i);
                        int attrNameRes = parser.getAttrResId(i);

                        String name = parser.getName();
                        
                        if ("manifest".equals(name)) {
                            if ("package".equals(attrName)) {
                                packageName = parser.getAttrValue(i).toString();
                            }
                        }

                        if ("uses-sdk".equals(name)) {
                            if ("minSdkVersion".equals(attrName)) {
                                minSdkVersion = Integer.parseInt(parser.getAttrValue(i).toString());
                            }
                        }

                        if ("appComponentFactory".equals(attrName) || attrNameRes == 0x0101057a) {
                            appComponentFactory = parser.getAttrValue(i).toString();
                        }

                        if (packageName != null && packageName.length() > 0 &&
                                appComponentFactory != null && appComponentFactory.length() > 0 &&
                                minSdkVersion > 0
                        ) {
                            return new Pair(packageName, appComponentFactory, minSdkVersion);
                        }
                    }
                } else if (type == AxmlParser.END_TAG) {
                    // ignored
                }
            }
        } catch (Exception e) {
            return null;
        }

        return new Pair(packageName, appComponentFactory, minSdkVersion);
    }

    /**
     * Parses an AndroidManifest.xml file from the filesystem.
     *
     * <p>Convenience method that opens a file and delegates to
     * {@link #parseManifestFile(InputStream)}.
     *
     * @param filePath Path to the AndroidManifest.xml file
     * @return {@link Pair} containing extracted metadata, or {@code null} if parsing fails
     * @throws IOException If reading the file fails
     */
    public static Pair parseManifestFile(String filePath) throws IOException {
        File file = new File(filePath);
        try (var is = new FileInputStream(file)) {
            return parseManifestFile(is);
        }
    }

    /**
     * Container for metadata extracted from AndroidManifest.xml.
     *
     * <p>This class holds the key information needed by LSPatch during the patching process:
     * <ul>
     *   <li>Package name for identifying the app and naming output files</li>
     *   <li>AppComponentFactory for delegation after LSPatch initialization</li>
     *   <li>minSdkVersion to ensure compatibility (LSPatch requires API 28+)</li>
     * </ul>
     */
    public static class Pair {
        /**
         * The app's package name from the {@code <manifest package="...">} attribute.
         * Example: "com.example.myapp"
         */
        public String packageName;

        /**
         * The app's custom AppComponentFactory class, if defined.
         * This is specified via {@code android:appComponentFactory} in the manifest.
         * May be {@code null} if the app doesn't use a custom factory.
         */
        public String appComponentFactory;

        /**
         * The minimum SDK version required by the app.
         * Extracted from {@code <uses-sdk android:minSdkVersion="...">}.
         * Will be 0 if not specified in the manifest.
         */
        public int minSdkVersion;

        /**
         * Creates a new Pair with the specified values.
         *
         * @param packageName         The app's package name
         * @param appComponentFactory The custom AppComponentFactory class, or null
         * @param minSdkVersion       The minimum SDK version
         */
        public Pair(String packageName, String appComponentFactory, int minSdkVersion) {
            this.packageName = packageName;
            this.appComponentFactory = appComponentFactory;
            this.minSdkVersion = minSdkVersion;
        }
    }

}
