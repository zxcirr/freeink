package com.freeink.app.editor

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.freeink.app.BoardType
import com.freeink.app.cards.TextBoxPlacement
import com.freeink.app.cards.TextCardTemplate
import com.freeink.app.cards.placement
import kotlin.math.ceil
import kotlin.math.roundToInt

internal enum class Ink(val label: String, val argb: Int) {
    BLACK("黑", Color.BLACK), WHITE("白", Color.WHITE), RED("红", 0xffc80000.toInt()),
}

internal enum class Tool(val label: String) {
    MOVE("移动"), PEN("画笔"), FILL("油漆"), TEXT("文字"), RECT("矩形"), CIRCLE("圆形"),
}

internal data class Paper(
    val template: TextCardTemplate = TextCardTemplate.SOLID,
    val title: AnnotatedString = AnnotatedString(""),
    val body: AnnotatedString = AnnotatedString(""),
    val titlePlacement: TextBoxPlacement = template.placement(true),
    val bodyPlacement: TextBoxPlacement = template.placement(false),
    val background: Ink = Ink.WHITE,
) {
    fun withTemplate(value: TextCardTemplate): Paper = if (value == template) this else copy(
        template = value,
        titlePlacement = value.placement(true),
        bodyPlacement = value.placement(false),
    )

    fun cleared(): Paper = copy(title = AnnotatedString(""), body = AnnotatedString(""))
}

internal data class Element(
    val kind: Tool,
    val origin: IntOffset,
    val size: IntSize,
    val color: Ink,
    val weight: Int,
    val text: String = "",
    val fill: Ink? = null,
) {
    fun at(position: IntOffset, board: BoardType): Element = copy(
        origin = IntOffset(
            position.x.coerceIn(0, (board.visibleWidth - size.width).coerceAtLeast(0)),
            position.y.coerceIn(0, (board.visibleHeight - size.height).coerceAtLeast(0)),
        ),
    )

    fun contains(point: IntOffset, slop: Int = 0): Boolean {
        val dx = point.x + 0.5f - origin.x
        val dy = point.y + 0.5f - origin.y
        if (kind == Tool.CIRCLE) {
            val r = size.width / 2f
            return (dx - r) * (dx - r) + (dy - r) * (dy - r) <= (r + slop) * (r + slop)
        }
        return dx >= -slop && dy >= -slop && dx < size.width + slop && dy < size.height + slop
    }

    companion object {
        fun label(text: String, position: IntOffset, color: Ink, fontSize: Int): Element {
            val paint = Paint().apply { textSize = fontSize.toFloat() }
            val lines = text.lines()
            val width = ceil(lines.maxOf(paint::measureText)).toInt().coerceAtLeast(1)
            val metrics = paint.fontMetricsInt
            val height = metrics.descent - metrics.ascent + ceil((lines.size - 1) * paint.fontSpacing).toInt()
            return Element(Tool.TEXT, position, IntSize(width, height), color, fontSize, text)
        }
    }
}

// The ink layer is immutable once committed. A new stroke only copies it once, on pointer down.
internal data class CanvasDocument(
    val board: BoardType,
    val paper: Paper = Paper(),
    val ink: Bitmap? = null,
    val elements: List<Element> = emptyList(),
) {
    fun replace(index: Int, element: Element): CanvasDocument =
        copy(elements = elements.toMutableList().apply { set(index, element) })

    fun fit(target: BoardType): CanvasDocument {
        if (board == target) return this
        val sx = target.visibleWidth.toFloat() / board.visibleWidth
        val sy = target.visibleHeight.toFloat() / board.visibleHeight
        val scaled = elements.map {
            val p = IntOffset((it.origin.x * sx).roundToInt(), (it.origin.y * sy).roundToInt())
            val scale = minOf(sx, sy)
            val weight = (it.weight * scale).roundToInt().coerceAtLeast(1)
            val resized = when (it.kind) {
                Tool.TEXT -> Element.label(it.text, p, it.color, weight)
                Tool.CIRCLE -> {
                    val d = (it.size.width * scale).roundToInt().coerceAtLeast(2)
                    it.copy(size = IntSize(d, d), weight = weight)
                }
                else -> it.copy(
                    size = IntSize(
                        (it.size.width * sx).roundToInt().coerceAtLeast(2),
                        (it.size.height * sy).roundToInt().coerceAtLeast(2),
                    ),
                    weight = weight,
                )
            }
            resized.at(p, target)
        }
        return copy(
            board = target,
            ink = ink?.let { Bitmap.createScaledBitmap(it, target.visibleWidth, target.visibleHeight, false) },
            elements = scaled,
        )
    }
}
