package com.freeink.app.editor

import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs

/** One gesture owns a private ink copy, canvas and brush until lift-off or cancellation. */
internal class CanvasGesture(val original: CanvasDocument, val start: IntOffset) {
    var last = start
    private lateinit var canvas: Canvas
    private lateinit var brush: Paint

    fun startStroke(color: Ink, weight: Int): CanvasDocument {
        val ink = original.writableInk()
        canvas = Canvas(ink)
        brush = Paint().apply {
            this.color = color.argb
            strokeWidth = weight.toFloat()
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawPoint(start.x + 0.5f, start.y + 0.5f, brush)
        return original.copy(ink = ink)
    }

    fun extendStroke(p: IntOffset) {
        canvas.drawLine(last.x + 0.5f, last.y + 0.5f, p.x + 0.5f, p.y + 0.5f, brush)
    }

    fun shape(p: IntOffset, tool: Tool, color: Ink, weight: Int): CanvasDocument {
        val dx = abs(p.x - start.x)
        val dy = abs(p.y - start.y)
        val tap = maxOf(dx, dy) < 3
        val side = if (tap) original.board.visibleHeight / 4 else minOf(maxOf(dx, dy) + 1, original.board.visibleHeight)
        val size = when {
            tool == Tool.CIRCLE -> IntSize(side, side)
            tap -> IntSize(side * 3 / 2, side)
            else -> IntSize(maxOf(2, dx + 1), maxOf(2, dy + 1))
        }
        val origin = if (tap) {
            start - IntOffset(size.width / 2, size.height / 2)
        } else {
            start - IntOffset(if (p.x < start.x) size.width - 1 else 0, if (p.y < start.y) size.height - 1 else 0)
        }
        val item = Element(tool, origin, size, color, weight).at(origin, original.board)
        return original.copy(elements = original.elements + item)
    }
}
