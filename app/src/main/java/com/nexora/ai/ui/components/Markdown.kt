package com.nexora.ai.ui.components

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.sp
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownTypography

/** Renders Markdown (headings, lists, tables, code) with selectable text and calm, readable sizes. */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier) {
    val base = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 26.sp, textDirection = TextDirection.Content)
    fun h(size: Int) = base.copy(fontSize = size.sp, lineHeight = (size + 8).sp, fontWeight = FontWeight.SemiBold)
    SelectionContainer(modifier) {
        Markdown(
            content = text,
            typography = markdownTypography(
                h1 = h(22), h2 = h(20), h3 = h(18), h4 = h(17), h5 = h(16), h6 = h(16),
                text = base, paragraph = base, ordered = base, bullet = base, list = base, quote = base,
            ),
        )
    }
}
