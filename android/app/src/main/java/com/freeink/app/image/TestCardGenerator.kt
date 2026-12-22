package com.freeink.app.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface

object TestCardGenerator {
    fun create(width: Int, height: Int, name: String = "FreeInk"): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRect(1f, 1f, width - 2f, height - 2f, border)

        val black = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.FILL
        }
        canvas.drawRect(8f, 8f, width / 3f, height / 6f, black)
        val whiteText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = maxOf(18f, height / 8f)
            typeface = Typeface.DEFAULT_BOLD
        }
        canvas.drawText("F", 14f, whiteText.textSize + 6f, whiteText)

        val red = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(200, 0, 0)
        }
        canvas.drawRect(width * 2f / 3f, 8f, width - 8f, height / 4f, red)

        val labels = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = maxOf(10f, height / 22f)
        }
        canvas.drawText("TOP", width / 2f - 18f, 18f, labels)
        canvas.drawText("BOTTOM", width / 2f - 30f, height - 5f, labels)
        canvas.drawText("L", 4f, height / 2f, labels)
        canvas.drawText("R", width - 16f, height / 2f, labels)
        canvas.drawText(name, width / 10f, height * 2f / 3f, labels)
        canvas.drawText("${width}x$height", width / 10f, height * 2f / 3f + labels.textSize + 3f, labels)

        canvas.drawRect(40f, 100f, 54f, minOf(height - 20, 140).toFloat(), black)
        canvas.drawPath(
            android.graphics.Path().apply {
                moveTo(56f, 104f)
                lineTo(78f, 120f)
                lineTo(56f, 136f)
                close()
            },
            black,
        )
        return bitmap
    }
}
