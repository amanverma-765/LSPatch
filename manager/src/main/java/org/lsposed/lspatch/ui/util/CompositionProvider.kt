package org.lsposed.lspatch.ui.util

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.compositionLocalOf

/**
 * CompositionLocal for accessing the [SnackbarHostState] from any composable.
 *
 * Must be provided at the app root level. Used throughout the app to show
 * transient messages without prop drilling.
 */
val LocalSnackbarHost = compositionLocalOf<SnackbarHostState> {
    error("CompositionLocal LocalSnackbarController not present")
}
