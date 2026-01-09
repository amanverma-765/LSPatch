package org.lsposed.lspatch.ui.viewstate

/**
 * Generic state container for async operations.
 *
 * Used by ViewModels to represent operation progress:
 * - [Idle]: No operation in progress
 * - [Processing]: Operation is running (show loading UI)
 * - [Done]: Operation completed with result
 *
 * @param T Result type for the [Done] state
 */
sealed class ProcessingState<out T> {
    /** No operation in progress. */
    object Idle : ProcessingState<Nothing>()
    /** Operation is currently running. */
    object Processing : ProcessingState<Nothing>()
    /** Operation completed with the given result. */
    data class Done<T>(val result: T) : ProcessingState<T>()
}
