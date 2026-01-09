package org.lsposed.lspatch.loader.util;

import org.lsposed.lspatch.loader.BuildConfig;

/**
 * Conditional logging wrapper for LSPatch runtime.
 *
 * <p>This class wraps Android's {@link android.util.Log} to provide
 * debug-build-only logging. In release builds, all log calls are no-ops
 * to avoid leaking sensitive information or cluttering logcat.
 *
 * <p>The logging state is controlled by {@link BuildConfig#DEBUG} at
 * compile time. Use this instead of {@code android.util.Log} directly
 * for any debug-level logging in LSPatch runtime code.
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * XLog.d(TAG, "Processing module: " + moduleName);
 * XLog.e(TAG, "Module load failed", exception);
 * }</pre>
 */
public class XLog {

    /** Whether logging is enabled. Set from {@link BuildConfig#DEBUG}. */
    private static boolean enableLog = BuildConfig.DEBUG;

    /**
     * Logs a debug message (if logging is enabled).
     *
     * @param tag Log tag (usually class name)
     * @param msg Message to log
     */
    public static void d(String tag, String msg) {
        if (enableLog) {
            android.util.Log.d(tag, msg);
        }
    }

    /**
     * Logs a verbose message (if logging is enabled).
     *
     * @param tag Log tag (usually class name)
     * @param msg Message to log
     */
    public static void v(String tag, String msg) {
        if (enableLog) {
            android.util.Log.v(tag, msg);
        }
    }

    /**
     * Logs a warning message (if logging is enabled).
     *
     * @param tag Log tag (usually class name)
     * @param msg Message to log
     */
    public static void w(String tag, String msg) {
        if (enableLog) {
            android.util.Log.w(tag, msg);
        }
    }

    /**
     * Logs an info message (if logging is enabled).
     *
     * @param tag Log tag (usually class name)
     * @param msg Message to log
     */
    public static void i(String tag, String msg) {
        if (enableLog) {
            android.util.Log.i(tag, msg);
        }
    }

    /**
     * Logs an error message (if logging is enabled).
     *
     * @param tag Log tag (usually class name)
     * @param msg Message to log
     */
    public static void e(String tag, String msg) {
        if (enableLog) {
            android.util.Log.e(tag, msg);
        }
    }

    /**
     * Logs an error message with exception (if logging is enabled).
     *
     * @param tag Log tag (usually class name)
     * @param msg Message to log
     * @param tr  Throwable to log stack trace for
     */
    public static void e(String tag, String msg, Throwable tr) {
        if (enableLog) {
            android.util.Log.e(tag, msg, tr);
        }
    }
}
