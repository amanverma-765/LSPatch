package org.lsposed.patch.util;

import java.io.InputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UnsupportedEncodingException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.security.cert.Certificate;
import java.util.Enumeration;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Utility class for extracting APK signatures.
 *
 * <p>This class extracts the original signing certificate from APK files,
 * supporting both APK Signature Scheme v1 (JAR signing) and v2 (APK Signature Block).
 * The extracted signature is used by LSPatch's signature bypass feature to spoof
 * the original signature when apps verify themselves.
 *
 * <h2>APK Signature Schemes</h2>
 * <ul>
 *   <li><b>v1 (JAR signing)</b>: Signatures stored in META-INF/*.RSA files.
 *       Certificates are extracted by reading JAR entries and verifying them.</li>
 *   <li><b>v2 (APK Signature Block)</b>: Signatures stored in a special block
 *       before the ZIP Central Directory. Identified by the magic bytes "APK Sig Block 42".</li>
 * </ul>
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * String signature = ApkSignatureHelper.getApkSignInfo("/path/to/app.apk");
 * if (signature != null) {
 *     // Use signature for bypass
 * }
 * }</pre>
 *
 * @see org.lsposed.lspatch.share.PatchConfig#originalSignature
 */
public class ApkSignatureHelper {

    /**
     * Magic bytes identifying the APK Signature Block v2.
     * Located 16 bytes before the Central Directory offset.
     */
    private static final byte[] APK_V2_MAGIC = {'A', 'P', 'K', ' ', 'S', 'i', 'g', ' ',
            'B', 'l', 'o', 'c', 'k', ' ', '4', '2'};

    /**
     * Converts a byte array to a lowercase hexadecimal character array.
     *
     * <p>Each byte is converted to two hex characters (e.g., 0xFF becomes "ff").
     * This is used to convert certificate bytes to a hex string representation.
     *
     * @param mSignature The byte array to convert
     * @return Hexadecimal character array (twice the length of input)
     */
    private static char[] toChars(byte[] mSignature) {
        byte[] sig = mSignature;
        final int N = sig.length;
        final int N2 = N * 2;
        char[] text = new char[N2];
        for (int j = 0; j < N; j++) {
            byte v = sig[j];
            int d = (v >> 4) & 0xf;
            text[j * 2] = (char) (d >= 10 ? ('a' + d - 10) : ('0' + d));
            d = v & 0xf;
            text[j * 2 + 1] = (char) (d >= 10 ? ('a' + d - 10) : ('0' + d));
        }
        return text;
    }

    /**
     * Loads and verifies certificates from a JAR entry.
     *
     * <p>This method reads the entire content of a JAR entry to trigger
     * certificate verification, then returns the verified certificates.
     * The certificates are only available after the entry content is fully read.
     *
     * @param jarFile    The JAR file containing the entry
     * @param je         The JAR entry to load certificates from
     * @param readBuffer Buffer for reading entry content
     * @return Array of certificates, or {@code null} if verification fails
     */
    private static Certificate[] loadCertificates(JarFile jarFile, JarEntry je, byte[] readBuffer) {
        try {
            InputStream is = jarFile.getInputStream(je);
            while (is.read(readBuffer, 0, readBuffer.length) != -1) {
            }
            is.close();
            return (Certificate[]) (je != null ? je.getCertificates() : null);
        } catch (Exception e) {
        }
        return null;
    }

    /**
     * Extracts the signing certificate from an APK file as a hex string.
     *
     * <p>This method first attempts to extract the v2 signature (APK Signature Block).
     * If that fails (e.g., APK is only v1 signed), it falls back to v1 extraction.
     *
     * <p>The returned string is a hexadecimal representation of the certificate bytes,
     * suitable for storage in {@link org.lsposed.lspatch.share.PatchConfig#originalSignature}.
     *
     * @param apkFilePath Path to the APK file
     * @return Hex string of the certificate, or {@code null} if extraction fails
     */
    public static String getApkSignInfo(String apkFilePath) {
        try {
            return getApkSignV2(apkFilePath);
        } catch (Exception e) {
            return getApkSignV1(apkFilePath);
        }
    }

    /**
     * Extracts the v1 (JAR) signature from an APK file.
     *
     * <p>This method reads the APK as a JAR file and extracts certificates
     * from signed entries. It verifies that all entries are signed with the
     * same certificate(s).
     *
     * <p>The v1 signature scheme stores signatures in META-INF/*.SF and META-INF/*.RSA files.
     * This is the legacy signing method, supported on all Android versions.
     *
     * @param apkFilePath Path to the APK file
     * @return Hex string of the first certificate, or {@code null} if extraction fails
     */
    public static String getApkSignV1(String apkFilePath) {
        byte[] readBuffer = new byte[8192];
        Certificate[] certs = null;
        try {
            JarFile jarFile = new JarFile(apkFilePath);
            Enumeration<?> entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                JarEntry je = (JarEntry) entries.nextElement();
                if (je.isDirectory()) {
                    continue;
                }
                if (je.getName().startsWith("META-INF/")) {
                    continue;
                }
                Certificate[] localCerts = loadCertificates(jarFile, je, readBuffer);
                if (certs == null) {
                    certs = localCerts;
                } else {
                    for (int i = 0; i < certs.length; i++) {
                        boolean found = false;
                        for (int j = 0; j < localCerts.length; j++) {
                            if (certs[i] != null && certs[i].equals(localCerts[j])) {
                                found = true;
                                break;
                            }
                        }
                        if (!found || certs.length != localCerts.length) {
                            jarFile.close();
                            return null;
                        }
                    }
                }
            }
            jarFile.close();
            return certs != null ? new String(toChars(certs[0].getEncoded())) : null;
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * Extracts the v2 signature from an APK file's Signature Block.
     *
     * <p>The APK Signature Block v2 is located before the ZIP Central Directory
     * and contains a more secure signature that covers the entire APK content.
     * This method parses the binary structure to extract the signing certificate.
     *
     * <h3>APK Structure with v2 Signature</h3>
     * <pre>
     * [Contents of ZIP entries]
     * [APK Signature Block]    &lt;-- Certificate is here
     * [ZIP Central Directory]
     * [End of Central Directory]
     * </pre>
     *
     * <p>The signature block is identified by the magic bytes "APK Sig Block 42"
     * and contains signer information including certificates.
     *
     * @param apkFilePath Path to the APK file
     * @return Hex string of the certificate
     * @throws IOException If the APK doesn't have a v2 signature or reading fails
     */
    private static String getApkSignV2(String apkFilePath) throws IOException {
        try (RandomAccessFile apk = new RandomAccessFile(apkFilePath, "r")) {
            ByteBuffer buffer = ByteBuffer.allocate(0x10);
            buffer.order(ByteOrder.LITTLE_ENDIAN);

            apk.seek(apk.length() - 0x6);
            apk.readFully(buffer.array(), 0x0, 0x6);
            int offset = buffer.getInt();
            if (buffer.getShort() != 0) {
                throw new UnsupportedEncodingException("no zip");
            }

            apk.seek(offset - 0x10);
            apk.readFully(buffer.array(), 0x0, 0x10);

            if (!Arrays.equals(buffer.array(), APK_V2_MAGIC)) {
                throw new UnsupportedEncodingException("no apk v2");
            }

            // Read and compare size fields
            apk.seek(offset - 0x18);
            apk.readFully(buffer.array(), 0x0, 0x8);
            buffer.rewind();
            int size = (int) buffer.getLong();

            ByteBuffer block = ByteBuffer.allocate(size + 0x8);
            block.order(ByteOrder.LITTLE_ENDIAN);
            apk.seek(offset - block.capacity());
            apk.readFully(block.array(), 0x0, block.capacity());

            if (size != block.getLong()) {
                throw new UnsupportedEncodingException("no apk v2");
            }

            while (block.remaining() > 24) {
                size = (int) block.getLong();
                if (block.getInt() == 0x7109871a) {
                    // signer-sequence length, signer length, signed data length
                    block.position(block.position() + 12);
                    size = block.getInt(); // digests-sequence length

                    // digests, certificates length
                    block.position(block.position() + size + 0x4);

                    size = block.getInt(); // certificate length
                    break;
                } else {
                    block.position(block.position() + size - 0x4);
                }
            }

            byte[] certificate = new byte[size];
            block.get(certificate);

            return new String(toChars(certificate));
        }
    }
}
