package org.lsposed.lspd.nativebridge;

/**
 * JNI bridge for native-level signature bypass hooks.
 *
 * <p>This class provides native methods for hooking low-level file access
 * to support signature bypass level 2+ (PM_OPENAT). Some apps read their
 * own APK file directly instead of using PackageManager, bypassing Java-level
 * hooks. Native hooks intercept these file accesses at the syscall level.
 *
 * <p>The native implementation uses PLT (Procedure Linkage Table) hooking
 * via LSPlant to redirect openat() calls for the patched APK path to the
 * original APK stored in the cache directory.
 *
 * @see org.lsposed.lspatch.loader.SigBypass
 */
public class SigBypass {

    /**
     * Enables native openat() hook for APK file redirection.
     *
     * <p>When an app opens its own APK file (via {@code open()}, {@code openat()},
     * or memory-mapped file access), this hook redirects the access to the
     * original unmodified APK. This prevents apps from detecting tampering
     * by reading their own APK signature or contents directly.
     *
     * <p>Implementation: Hooks the openat() syscall wrapper in libc. When the
     * patched APK path is accessed, redirects to the cached original APK.
     *
     * @param origApkPath  Path to the currently installed (patched) APK
     * @param cacheApkPath Path to the cached original APK to redirect to
     */
    public static native void enableOpenatHook(String origApkPath, String cacheApkPath);
}
