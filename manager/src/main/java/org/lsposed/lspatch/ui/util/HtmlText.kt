package org.lsposed.lspatch.ui.util

import android.text.method.LinkMovementMethod
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.text.HtmlCompat

/**
 * Composable that renders HTML content with clickable links.
 *
 * Uses Android's [TextView] via interop to display HTML-formatted text,
 * including support for anchor tags that open in the browser.
 *
 * @param html HTML string to render
 * @param modifier Modifier for the view container
 */
@Composable
fun HtmlText(html: String, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context -> TextView(context) },
        update = {
            it.movementMethod = LinkMovementMethod.getInstance()
            it.text = HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_COMPACT)
        }
    )
}
