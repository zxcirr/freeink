package com.freeink.app.cards

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.freeink.app.BoardType
import com.freeink.app.image.BwrQuantizer
import com.mohamedrejeb.richeditor.model.RichTextState
import kotlin.math.roundToInt

internal enum class TextCardTemplate(val label: String) {
    RED_HEADER("红顶"),
    STATUS("红框"),
    SIMPLE("极简"),
    SOLID("纯色"),
    PHOTO("相册"),
}

internal data class TextBoxPlacement(
    val left: Float,
    val top: Float,
    val width: Float,
    val align: TextAlign,
) {
    fun constrained(): TextBoxPlacement {
        val availableWidth = width.coerceIn(MIN_WIDTH, 1f)
        return copy(
            left = left.coerceIn(0f, 1f - availableWidth),
            top = top.coerceIn(0f, 0.98f),
            width = availableWidth,
        )
    }

    companion object {
        const val MIN_WIDTH = 0.02f
    }
}

internal fun TextCardTemplate.placement(title: Boolean): TextBoxPlacement {
    val centered = this == TextCardTemplate.STATUS
    val margin = if (centered) 0.1f else 0.05f
    val top = when (this) {
        TextCardTemplate.RED_HEADER -> if (title) 0.035f else 0.29f
        TextCardTemplate.STATUS -> if (title) 0.13f else 0.39f
        else -> if (title) 0.06f else 0.26f
    }
    return TextBoxPlacement(margin, top, 1f - 2 * margin, if (centered) TextAlign.Center else TextAlign.Left)
}

// Store immutable text in the undo history. A dialog only edits a private copy.
internal fun AnnotatedString.toEditor(): RichTextState {
    val editor = RichTextState().setText(text)
    for (span in spanStyles) {
        editor.addSpanStyle(span.item, androidx.compose.ui.text.TextRange(span.start, span.end))
    }
    return editor
}

internal fun RichTextState.toCardText(): AnnotatedString {
    val styledText = annotatedString
    val documentText = toText()
    // The editor uses one space per paragraph break in its editable text.
    // Its style offsets also apply to the document with real line breaks.
    return AnnotatedString(
        text = documentText,
        spanStyles = if (styledText.length == documentText.length) styledText.spanStyles else emptyList(),
    )
}

internal object TextCardRenderer {
    private val red = Color(0xFFC80000)
    private val pixelDensity = Density(density = 1f, fontScale = 1f)

    data class Preview(
        val bitmap: Bitmap,
        val titleBounds: Rect,
        val bodyBounds: Rect,
        val hasOverflow: Boolean,
    )

    fun defaultFontSize(board: BoardType, isTitle: Boolean): Int = when (board) {
        BoardType.ZKC21V -> if (isTitle) 18 else 15
        BoardType.ZKC42V -> if (isTitle) 30 else 24
    }

    fun defaultColor(template: TextCardTemplate, isTitle: Boolean): Color =
        if (isTitle && template == TextCardTemplate.RED_HEADER) Color.White else Color.Black

    fun render(
        board: BoardType,
        template: TextCardTemplate,
        title: AnnotatedString,
        body: AnnotatedString,
        titlePlacement: TextBoxPlacement,
        bodyPlacement: TextBoxPlacement,
        measurer: TextMeasurer,
    ): Preview {
        val width = board.visibleWidth
        val height = board.visibleHeight
        val titleLayout = measure(board, template, title, titlePlacement, isTitle = true, measurer)
        val bodyLayout = measure(board, template, body, bodyPlacement, isTitle = false, measurer)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(
            pixelDensity,
            LayoutDirection.Ltr,
            Canvas(bitmap.asImageBitmap()),
            Size(width.toFloat(), height.toFloat()),
        ) {
            drawRect(Color.White)
            when (template) {
                TextCardTemplate.RED_HEADER -> drawRect(red, size = Size(size.width, size.height * 0.25f))
                TextCardTemplate.STATUS -> {
                    val inset = (size.width * 0.025f).roundToInt().toFloat()
                    drawRect(
                        color = red,
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - 2 * inset, size.height - 2 * inset),
                        style = Stroke(4f),
                    )
                }
                TextCardTemplate.SIMPLE -> drawRect(
                    color = Color.Black,
                    topLeft = Offset(2f, 2f),
                    size = Size(size.width - 4f, size.height - 4f),
                    style = Stroke(2f),
                )
                TextCardTemplate.SOLID, TextCardTemplate.PHOTO -> Unit
            }
            for ((layout, bounds) in listOf(titleLayout, bodyLayout)) {
                clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom.coerceAtMost(size.height)) {
                    drawText(layout, topLeft = bounds.topLeft)
                }
            }
        }
        val previewBitmap = BwrQuantizer.quantizePreview(bitmap)
        bitmap.recycle()
        return Preview(
            bitmap = previewBitmap,
            titleBounds = titleLayout.second,
            bodyBounds = bodyLayout.second,
            hasOverflow = (title.isNotBlank() && titleLayout.first.hasVisualOverflow) ||
                (body.isNotBlank() && bodyLayout.first.hasVisualOverflow),
        )
    }

    private fun measure(
        board: BoardType,
        template: TextCardTemplate,
        text: AnnotatedString,
        box: TextBoxPlacement,
        isTitle: Boolean,
        measurer: TextMeasurer,
    ): Pair<TextLayoutResult, Rect> {
        val left = (box.left * board.visibleWidth).roundToInt()
        val top = (box.top * board.visibleHeight).roundToInt()
        val width = (box.width * board.visibleWidth).roundToInt().coerceIn(1, board.visibleWidth - left)
        val textWithInkStyles = AnnotatedString(
            text = text.text,
            spanStyles = text.spanStyles.map { it.copy(item = it.item.copy(background = Color.Unspecified)) },
            paragraphStyles = text.paragraphStyles,
        )
        val layout = measurer.measure(
            text = textWithInkStyles,
            style = TextStyle(
                color = defaultColor(template, isTitle),
                fontSize = defaultFontSize(board, isTitle).sp,
                fontWeight = if (isTitle) FontWeight.Bold else FontWeight.Normal,
                textAlign = box.align,
            ),
            constraints = Constraints.fixedWidth(width).copy(maxHeight = board.visibleHeight - top),
            density = pixelDensity,
            layoutDirection = LayoutDirection.Ltr,
        )
        return layout to Rect(
            offset = Offset(left.toFloat(), top.toFloat()),
            size = Size(width.toFloat(), layout.size.height.coerceAtLeast(1).toFloat()),
        )
    }
}
