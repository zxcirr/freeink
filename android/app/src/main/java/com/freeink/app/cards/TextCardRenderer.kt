package com.freeink.app.cards

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface

enum class TextCardTemplate {
    RED_HEADER,
    STATUS,
    SIMPLE,
}

object TextCardRenderer {
    fun render(
        width: Int,
        height: Int,
        title: String,
        body: String,
        template: TextCardTemplate,
        centered: Boolean = false,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val margin = maxOf(12f, width * 0.05f)

        fun paint(color: Int, size: Float, bold: Boolean = false): Paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                textSize = size
                typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                textAlign = if (centered) Paint.Align.CENTER else Paint.Align.LEFT
            }

        when (template) {
            TextCardTemplate.RED_HEADER -> {
                val header = Paint().apply { color = Color.rgb(200, 0, 0) }
                val headerHeight = minOf(64f, height * 0.24f)
                canvas.drawRect(0f, 0f, width.toFloat(), headerHeight, header)
                if (title.isNotBlank()) {
                    canvas.drawText(
                        title,
                        if (centered) width / 2f else margin,
                        headerHeight * 0.65f,
                        paint(Color.WHITE, minOf(30f, headerHeight * 0.45f), true),
                    )
                }
                drawWrapped(
                    canvas,
                    body,
                    if (centered) width / 2f else margin,
                    headerHeight + margin,
                    width - margin * 2,
                    if (centered) Paint.Align.CENTER else Paint.Align.LEFT,
                    minOf(26f, width / 14f),
                    Color.BLACK,
                )
            }

            TextCardTemplate.STATUS -> {
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(200, 0, 0)
                    style = Paint.Style.STROKE
                    strokeWidth = maxOf(4f, width / 80f)
                }
                canvas.drawRect(
                    margin,
                    margin,
                    width - margin,
                    height - margin,
                    border,
                )
                val status = if (body.isBlank()) title else body
                drawWrapped(
                    canvas,
                    status,
                    width / 2f,
                    height / 2f - minOf(18f, height * 0.05f),
                    width - margin * 3,
                    Paint.Align.CENTER,
                    minOf(48f, width / 8f),
                    Color.BLACK,
                    bold = true,
                )
            }

            TextCardTemplate.SIMPLE -> {
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    style = Paint.Style.STROKE
                    strokeWidth = 3f
                }
                canvas.drawRect(2f, 2f, width - 3f, height - 3f, border)
                if (title.isNotBlank()) {
                    canvas.drawText(
                        title,
                        if (centered) width / 2f else margin,
                        margin + 22f,
                        paint(Color.BLACK, minOf(28f, width / 14f), true),
                    )
                }
                drawWrapped(
                    canvas,
                    body,
                    if (centered) width / 2f else margin,
                    margin * 2 + 24f,
                    width - margin * 2,
                    if (centered) Paint.Align.CENTER else Paint.Align.LEFT,
                    minOf(24f, width / 15f),
                    Color.BLACK,
                )
            }
        }
        return bitmap
    }

    private fun drawWrapped(
        canvas: Canvas,
        text: String,
        x: Float,
        top: Float,
        maxWidth: Float,
        align: Paint.Align,
        size: Float,
        color: Int,
        bold: Boolean = false,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size
            textAlign = align
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        val lines = mutableListOf<String>()
        for (paragraph in text.ifBlank { " " }.split("\n")) {
            var current = ""
            for (char in paragraph) {
                val candidate = current + char
                if (current.isNotEmpty() && paint.measureText(candidate) > maxWidth) {
                    lines += current
                    current = char.toString()
                } else {
                    current = candidate
                }
            }
            lines += current
        }
        lines.take(12).forEachIndexed { index, line ->
            canvas.drawText(line, x, top + size * (index + 1.1f), paint)
        }
    }
}
