package org.lsposed.patch.util;

/**
 * Abstract logging interface for LSPatch output.
 *
 * <p>This class defines a simple logging contract with three log levels:
 * debug, info, and error. Implementations can direct output to different
 * destinations (console, file, Android logcat, etc.).
 *
 * <p>The {@link #verbose} flag controls whether debug messages are output.
 * When {@code false}, calls to {@link #d(String)} should be silently ignored.
 *
 * <h2>Log Levels</h2>
 * <ul>
 *   <li><b>Debug (d)</b>: Detailed information for troubleshooting. Only shown when {@link #verbose} is true.</li>
 *   <li><b>Info (i)</b>: General progress messages. Always shown.</li>
 *   <li><b>Error (e)</b>: Error messages and failures. Always shown.</li>
 * </ul>
 *
 * @see JavaLogger
 * @see org.lsposed.patch.LSPatch
 */
public abstract class Logger {

    /**
     * Controls whether debug messages are output.
     *
     * <p>When {@code true}, {@link #d(String)} messages are displayed.
     * When {@code false}, debug messages are silently ignored.
     * Default is {@code false}.
     */
    public boolean verbose = false;

    /**
     * Logs a debug message.
     *
     * <p>Debug messages provide detailed information useful for troubleshooting.
     * Implementations should check the {@link #verbose} flag and only output
     * the message if it is {@code true}.
     *
     * @param msg The debug message to log
     */
    abstract public void d(String msg);

    /**
     * Logs an informational message.
     *
     * <p>Info messages indicate general progress and status updates.
     * These are always displayed regardless of the {@link #verbose} flag.
     *
     * @param msg The info message to log
     */
    abstract public void i(String msg);

    /**
     * Logs an error message.
     *
     * <p>Error messages indicate failures or problems that need attention.
     * These are always displayed and should be directed to an error output
     * stream (e.g., stderr) if applicable.
     *
     * @param msg The error message to log
     */
    abstract public void e(String msg);
}
