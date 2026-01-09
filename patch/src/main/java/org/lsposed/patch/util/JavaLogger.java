package org.lsposed.patch.util;

/**
 * Console-based logger implementation for the LSPatch CLI tool.
 *
 * <p>This logger directs output to the standard Java console streams:
 * <ul>
 *   <li>Debug and info messages go to {@link System#out} (stdout)</li>
 *   <li>Error messages go to {@link System#err} (stderr)</li>
 * </ul>
 *
 * <p>This is the default logger used when running LSPatch from the command line.
 * For Android applications, a different logger implementation should be used
 * that directs output to Logcat or the UI.
 *
 * <h2>Usage</h2>
 * <pre>{@code
 * Logger logger = new JavaLogger();
 * logger.verbose = true;  // Enable debug output
 * logger.d("Debug message");  // Printed to stdout
 * logger.i("Info message");   // Printed to stdout
 * logger.e("Error message");  // Printed to stderr
 * }</pre>
 *
 * @see Logger
 */
public class JavaLogger extends Logger {

    /**
     * Logs a debug message to stdout if verbose mode is enabled.
     *
     * @param msg The debug message to log
     */
    @Override
    public void d(String msg) {
        if (verbose) System.out.println(msg);
    }

    /**
     * Logs an informational message to stdout.
     *
     * @param msg The info message to log
     */
    @Override
    public void i(String msg) {
        System.out.println(msg);
    }

    /**
     * Logs an error message to stderr.
     *
     * @param msg The error message to log
     */
    @Override
    public void e(String msg) {
        System.err.println(msg);
    }
}
