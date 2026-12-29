package com.freeink.app.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.freeink.app.BoardType
import com.freeink.app.cards.TextCardRenderer
import com.freeink.app.cards.TextCardTemplate

internal fun Paper.preview(board: BoardType, photo: Bitmap?, measurer: TextMeasurer): TextCardRenderer.Preview {
    val w = board.visibleWidth
    val h = board.visibleHeight
    val bitmap = when (template) {
        TextCardTemplate.PHOTO -> photo?.takeIf { it.width == w && it.height == h }
            ?: blankBitmap(w, h).apply { eraseColor(Color.WHITE) }
        TextCardTemplate.SOLID -> blankBitmap(w, h).apply { eraseColor(background.argb) }
        else -> return TextCardRenderer.render(board, template, title, body, titlePlacement, bodyPlacement, measurer)
    }
    return TextCardRenderer.Preview(bitmap, Rect.Zero, Rect.Zero, hasOverflow = false)
}

private fun blankBitmap(width: Int, height: Int) =
    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

internal fun CanvasDocument.writableInk(): Bitmap = ink?.copy(Bitmap.Config.ARGB_8888, true)
    ?: blankBitmap(board.visibleWidth, board.visibleHeight)

// Paint in panel coordinates without allocating a composited bitmap for each pointer sample.
internal fun DrawScope.drawDocument(document: CanvasDocument, base: Bitmap, paint: Paint) {
    val target = IntSize(size.width.toInt(), size.height.toInt())
    drawImage(base.asImageBitmap(), dstSize = target, filterQuality = FilterQuality.None)
    document.ink?.let {
        drawImage(it.asImageBitmap(), dstSize = target, filterQuality = FilterQuality.None)
    }
    if (document.elements.isNotEmpty()) {
        scale(size.width / base.width, size.height / base.height, pivot = Offset.Zero) {
            document.drawElements(drawContext.canvas.nativeCanvas, paint)
        }
    }
}

// Export and flood fill must use the exact same z-order as the interactive preview.
internal fun CanvasDocument.render(base: Bitmap): Bitmap {
    val output = base.copy(Bitmap.Config.ARGB_8888, true)
    val canvas = Canvas(output)
    ink?.let { canvas.drawBitmap(it, 0f, 0f, null) }
    drawElements(canvas, Paint())
    return output
}

private fun CanvasDocument.drawElements(canvas: Canvas, paint: Paint) {
    for (element in elements) element.draw(canvas, paint)
}

// A space or the hole of an O belongs to the layer below the text.
private fun Element.coversGlyph(point: IntOffset): Boolean {
    val sample = blankBitmap(1, 1)
    return try {
        val canvas = Canvas(sample)
        canvas.translate(-point.x.toFloat(), -point.y.toFloat())
        draw(canvas, Paint())
        sample.getPixel(0, 0) != Color.TRANSPARENT
    } finally {
        sample.recycle()
    }
}

private fun Element.draw(canvas: Canvas, paint: Paint) {
    val x = origin.x.toFloat()
    val y = origin.y.toFloat()
    paint.reset()
    paint.color = color.argb
    if (kind == Tool.TEXT) {
        paint.textSize = weight.toFloat()
        val top = y - paint.fontMetricsInt.ascent
        text.lines().forEachIndexed { i, line ->
            canvas.drawText(line, x, top + i * paint.fontSpacing, paint)
        }
        return
    }
    fun shape(inset: Float) {
        if (kind == Tool.CIRCLE) {
            val r = size.width / 2f
            canvas.drawCircle(x + r, y + r, r - inset, paint)
        } else {
            canvas.drawRect(x + inset, y + inset, x + size.width - inset, y + size.height - inset, paint)
        }
    }
    if (fill != null) {
        paint.color = fill.argb
        shape(0f)
    }
    paint.color = color.argb
    val stroke = minOf(weight, size.width / 2, size.height / 2).coerceAtLeast(1)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = stroke.toFloat()
    shape(stroke / 2f)
}

internal fun CanvasDocument.fillAt(base: Bitmap, point: IntOffset, color: Ink): CanvasDocument {
    // Filling a shape belongs to that shape, so dragging it never leaves its fill behind.
    val index = elements.indexOfLast { it.contains(point) && (it.kind != Tool.TEXT || it.coversGlyph(point)) }
    if (index >= 0) {
        val item = elements[index]
        return replace(index, if (item.kind == Tool.TEXT) item.copy(color = color) else item.copy(fill = color))
    }
    // Connectivity follows visible pixels, including glyphs and shape outlines.
    // Only the reached pixels are written to ink. Objects stay independently editable.
    val width = base.width
    val height = base.height
    val pixels = IntArray(width * height)
    val source = render(base)
    try {
        source.getPixels(pixels, 0, width, 0, 0, width, height)
    } finally {
        source.recycle()
    }
    val start = point.y * width + point.x
    if (pixels[start] == color.argb) return this
    val layer = writableInk()
    val paint = IntArray(pixels.size)
    layer.getPixels(paint, 0, width, 0, 0, width, height)
    floodFill(pixels, paint, width, start, color.argb)
    layer.setPixels(paint, 0, width, 0, 0, width, height)
    return copy(ink = layer)
}
