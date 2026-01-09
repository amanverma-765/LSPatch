package org.lsposed.lspatch.ui.util

import androidx.compose.ui.tooling.preview.PreviewParameterProvider

/**
 * Preview parameter provider for sample string values.
 * Used in Compose preview annotations for component testing.
 */
class SampleStringProvider : PreviewParameterProvider<String> {
    override val values: Sequence<String> = sequenceOf("Hello", "World")
}
