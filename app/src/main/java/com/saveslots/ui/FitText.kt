package com.saveslots.ui

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

/**
 * One line of text that shrinks its font until it fits the width it is given (small, low-dpi
 * screens), down to [minFontSize]; below that it is clipped. In a Row, give it
 * `Modifier.weight(1f, fill = false)` so it gets the space left after its siblings.
 */
@Composable
fun FitText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    minFontSize: TextUnit = 9.sp
) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val maxWidth = constraints.maxWidth
        val fitted = remember(text, style, maxWidth) {
            val start = if (style.fontSize.isSpecified) style.fontSize.value else 14f
            var size = start
            if (maxWidth != Constraints.Infinity) {
                while (size > minFontSize.value) {
                    val width = measurer.measure(text, style.copy(fontSize = size.sp), maxLines = 1, softWrap = false).size.width
                    if (width <= maxWidth) break
                    size = (size * 0.92f).coerceAtLeast(minFontSize.value)
                }
            }
            // The line height is kept, so a button doesn't change height when its label shrinks.
            if (size == start) style else style.copy(fontSize = size.sp)
        }
        Text(text, color = color, style = fitted, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
    }
}

/**
 * A title that fits its width: one line, shrinking down to [minFontSize]; if that's still too wide
 * (small, low-dpi screens), two lines, shrinking again; if even that doesn't fit, one line at
 * [minFontSize] that scrolls (marquee) rather than getting smaller still.
 */
@Composable
fun FitTitle(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    minFontSize: TextUnit = 16.sp
) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val maxWidth = constraints.maxWidth
        val start = if (style.fontSize.isSpecified) style.fontSize.value else 22f
        val (size, lines) = remember(text, style, maxWidth) {
            fun fits(size: Float, lines: Int) = maxWidth == Constraints.Infinity || !measurer.measure(
                text, style.copy(fontSize = size.sp), maxLines = lines, softWrap = lines > 1,
                constraints = Constraints(maxWidth = maxWidth)
            ).hasVisualOverflow
            fun largest(lines: Int): Float? {
                var s = start
                while (true) {
                    if (fits(s, lines)) return s
                    if (s <= minFontSize.value) return null
                    s = (s * 0.92f).coerceAtLeast(minFontSize.value)
                }
            }
            largest(1)?.let { it to 1 } ?: largest(2)?.let { it to 2 } ?: (minFontSize.value to 0)
        }
        val scroll = lines == 0   // nothing fits: scroll one line
        Text(
            text, color = color,
            // Line height scaled with the font, so two lines don't take more room than needed.
            style = if (size == start) style else style.copy(fontSize = size.sp, lineHeight = (size * 1.2f).sp),
            maxLines = if (scroll) 1 else lines, softWrap = lines == 2,
            overflow = TextOverflow.Clip,
            modifier = if (scroll) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier
        )
    }
}
