package com.freeink.app.cards

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface

enum class StatusCardKind(
    val title: String,
    val subtitle: String,
) {
    WORK("上班了", "努力工作 · 认真搬砖"),
    OFF_WORK("下班了", "收工回家 · 快乐生活"),
    POOP("去拉屎了", "稍等片刻 · 马上回来"),
}

/**
 * Hand-drawn style 3-colour (black / white / red) status cards designed for
 * both the 4.2" (400x300) and 2.1" (250x122) FreeInk e-paper panels.
 * All text uses heavy bold faces so it survives 1-bit e-paper quantisation.
 */
object StatusCardRenderer {
    private const val RED = 0xFFC80000.toInt()

    fun render(width: Int, height: Int, kind: StatusCardKind): Bitmap {
        val scale = 2f
        val bitmap = Bitmap.createBitmap(
            (width * scale).toInt(),
            (height * scale).toInt(),
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        canvas.scale(scale, scale)
        canvas.drawColor(Color.WHITE)
        if (width >= 400) {
            drawLarge(canvas, kind)
        } else {
            drawSmall(canvas, kind)
        }
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }

    private fun fillPaint(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    private fun strokePaint(color: Int, width: Float): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = width
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

    private fun textPaint(
        size: Float,
        color: Int,
        align: Paint.Align = Paint.Align.CENTER,
        extraBold: Boolean = true,
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = size
        textAlign = align
        typeface = Typeface.DEFAULT_BOLD
        if (extraBold) flags = flags or Paint.FAKE_BOLD_TEXT_FLAG
    }

    private fun Canvas.roundRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float,
        color: Int,
    ) {
        drawRoundRect(RectF(left, top, right, bottom), radius, radius, fillPaint(color))
    }

    private fun Canvas.roundStrokeRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float,
        width: Float,
        color: Int,
    ) {
        drawRoundRect(
            RectF(left, top, right, bottom),
            radius,
            radius,
            strokePaint(color, width),
        )
    }

    private fun Canvas.circle(cx: Float, cy: Float, radius: Float, color: Int) {
        drawCircle(cx, cy, radius, fillPaint(color))
    }

    private fun Canvas.line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, color: Int) {
        drawLine(x1, y1, x2, y2, strokePaint(color, width))
    }

    private fun Canvas.clock(cx: Float, cy: Float, radius: Float) {
        circle(cx, cy, radius, RED)
        circle(cx, cy, radius * 0.68f, Color.WHITE)
        val hand = radius * 0.11f
        line(cx, cy, cx, cy - radius * 0.45f, hand, Color.BLACK)
        line(cx, cy, cx + radius * 0.34f, cy + radius * 0.20f, hand, Color.BLACK)
        circle(cx, cy, hand * 0.75f, Color.BLACK)
    }

    private fun Canvas.briefcase(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        handleWidth: Float,
        beltHeight: Float,
    ) {
        val radius = (right - left) * 0.07f
        val midX = (left + right) / 2f
        val handleTop = top - (bottom - top) * 0.25f
        val path = Path().apply {
            moveTo(midX - (right - left) * 0.20f, top + 4f)
            lineTo(midX - (right - left) * 0.20f, top - handleWidth * 0.4f)
            quadTo(
                midX - (right - left) * 0.20f,
                handleTop,
                midX - (right - left) * 0.12f,
                handleTop,
            )
            lineTo(midX + (right - left) * 0.12f, handleTop)
            quadTo(
                midX + (right - left) * 0.20f,
                handleTop,
                midX + (right - left) * 0.20f,
                top - handleWidth * 0.4f,
            )
            lineTo(midX + (right - left) * 0.20f, top + 4f)
        }
        drawPath(path, strokePaint(Color.BLACK, handleWidth))
        roundRect(left, top, right, bottom, radius, Color.BLACK)
        val beltTop = (top + bottom) / 2f - beltHeight * 0.35f
        drawRect(left, beltTop, right, beltTop + beltHeight, fillPaint(RED))
        val latchW = (right - left) * 0.14f
        val latchH = beltHeight * 1.9f
        roundRect(
            midX - latchW / 2f,
            beltTop - beltHeight * 0.45f,
            midX + latchW / 2f,
            beltTop - beltHeight * 0.45f + latchH,
            latchW * 0.25f,
            Color.BLACK,
        )
        roundRect(
            midX - latchW * 0.25f,
            beltTop + beltHeight * 0.02f,
            midX + latchW * 0.25f,
            beltTop + beltHeight * 0.55f,
            latchW * 0.15f,
            Color.WHITE,
        )
    }

    private fun drawLarge(canvas: Canvas, kind: StatusCardKind) {
        when (kind) {
            StatusCardKind.WORK -> {
                canvas.roundRect(4f, 4f, 218f, 296f, 12f, RED)
                canvas.drawText("今日状态", 111f, 50f, textPaint(17f, Color.WHITE))
                canvas.drawRect(51f, 65f, 171f, 68f, fillPaint(Color.WHITE))
                canvas.drawText("上班了", 111f, 166f, textPaint(60f, Color.WHITE))
                canvas.drawText("努力工作 · 认真搬砖", 111f, 214f, textPaint(16f, Color.WHITE))
                canvas.drawText("加油！", 111f, 258f, textPaint(18f, Color.WHITE))

                canvas.clock(338f, 76f, 37f)
                canvas.briefcase(246f, 140f, 374f, 246f, 10f, 17f)
                canvas.drawText("GO!", 310f, 282f, textPaint(24f, RED))
            }

            StatusCardKind.OFF_WORK -> {
                canvas.roundRect(4f, 4f, 218f, 296f, 12f, Color.BLACK)
                canvas.drawText("今日状态", 111f, 50f, textPaint(17f, Color.WHITE))
                canvas.drawRect(51f, 65f, 171f, 68f, fillPaint(RED))
                canvas.drawText("下班了", 111f, 166f, textPaint(60f, Color.WHITE))
                canvas.drawText("收工回家 · 快乐生活", 111f, 214f, textPaint(16f, Color.WHITE))
                canvas.drawText("休息一下", 111f, 258f, textPaint(18f, Color.WHITE))

                // Sunset sun, walking figure and city skyline silhouette.
                canvas.circle(306f, 120f, 64f, RED)
                canvas.drawRect(228f, 218f, 390f, 232f, fillPaint(Color.BLACK))
                // Person walking home in front of the red sun.
                canvas.circle(278f, 94f, 13f, Color.BLACK)
                canvas.line(278f, 108f, 278f, 166f, 12f, Color.BLACK)
                canvas.line(278f, 122f, 304f, 98f, 8f, Color.BLACK)
                canvas.line(278f, 128f, 255f, 156f, 8f, Color.BLACK)
                canvas.line(278f, 166f, 262f, 216f, 10f, Color.BLACK)
                canvas.line(278f, 166f, 302f, 216f, 10f, Color.BLACK)
                // Briefcase in the lowered hand.
                canvas.roundRect(239f, 158f, 267f, 185f, 4f, Color.BLACK)
                canvas.line(247f, 158f, 251f, 150f, 4f, Color.BLACK)
                canvas.line(251f, 150f, 258f, 150f, 4f, Color.BLACK)
                canvas.line(258f, 150f, 260f, 158f, 4f, Color.BLACK)
                // Buildings on the right edge.
                canvas.drawRect(332f, 160f, 354f, 222f, fillPaint(Color.BLACK))
                canvas.drawRect(360f, 142f, 386f, 222f, fillPaint(Color.BLACK))
                canvas.drawRect(345f, 186f, 386f, 222f, fillPaint(Color.BLACK))
                // Windows as white dots.
                canvas.circle(369f, 160f, 3.5f, Color.WHITE)
                canvas.circle(377f, 160f, 3.5f, Color.WHITE)
                canvas.circle(369f, 178f, 3.5f, Color.WHITE)
                canvas.circle(377f, 178f, 3.5f, Color.WHITE)
            }

            StatusCardKind.POOP -> {
                canvas.roundStrokeRect(5f, 5f, 395f, 295f, 14f, 6f, RED)
                canvas.roundRect(26f, 26f, 126f, 60f, 10f, RED)
                canvas.drawText("紧急通知", 76f, 49f, textPaint(16f, Color.WHITE))
                canvas.drawText("去拉屎了", 26f, 148f, textPaint(50f, Color.BLACK, Paint.Align.LEFT))
                canvas.drawRect(26f, 164f, 230f, 172f, fillPaint(RED))
                canvas.drawText(
                    "稍等片刻 · 马上回来",
                    26f,
                    210f,
                    textPaint(18f, Color.BLACK, Paint.Align.LEFT),
                )
                canvas.drawText(
                    "切勿催促 · 正在努力",
                    26f,
                    246f,
                    textPaint(15f, RED, Paint.Align.LEFT),
                )

                canvas.circle(315f, 148f, 65f, RED)
                // Smell/stink lines.
                val stink = strokePaint(Color.BLACK, 4f)
                canvas.drawPath(
                    Path().apply {
                        moveTo(275f, 66f)
                        quadTo(266f, 48f, 278f, 32f)
                        quadTo(288f, 18f, 278f, 6f)
                    },
                    stink,
                )
                canvas.drawPath(
                    Path().apply {
                        moveTo(355f, 66f)
                        quadTo(364f, 48f, 352f, 32f)
                        quadTo(342f, 18f, 352f, 6f)
                    },
                    stink,
                )
                // Coiled poop silhouette with white face details.
                canvas.drawOval(RectF(258f, 150f, 372f, 208f), fillPaint(Color.BLACK))
                canvas.drawOval(RectF(272f, 120f, 358f, 174f), fillPaint(Color.BLACK))
                canvas.drawOval(RectF(286f, 92f, 344f, 140f), fillPaint(Color.BLACK))
                val tip = Path().apply {
                    moveTo(294f, 104f)
                    quadTo(306f, 72f, 316f, 62f)
                    quadTo(326f, 78f, 338f, 104f)
                    close()
                }
                canvas.drawPath(tip, fillPaint(Color.BLACK))
                // White separator strokes between coils.
                val sep = strokePaint(Color.WHITE, 3.5f)
                canvas.drawPath(
                    Path().apply {
                        moveTo(270f, 150f)
                        quadTo(315f, 166f, 360f, 150f)
                    },
                    sep,
                )
                canvas.drawPath(
                    Path().apply {
                        moveTo(284f, 120f)
                        quadTo(315f, 133f, 346f, 120f)
                    },
                    sep,
                )
                // Eyes and smile.
                canvas.circle(298f, 136f, 11f, Color.WHITE)
                canvas.circle(334f, 136f, 11f, Color.WHITE)
                canvas.circle(301f, 138f, 5f, Color.BLACK)
                canvas.circle(331f, 138f, 5f, Color.BLACK)
                canvas.drawPath(
                    Path().apply {
                        moveTo(305f, 154f)
                        quadTo(316f, 166f, 327f, 154f)
                    },
                    strokePaint(Color.WHITE, 4f),
                )
            }
        }
    }

    private fun drawSmall(canvas: Canvas, kind: StatusCardKind) {
        when (kind) {
            StatusCardKind.WORK -> {
                canvas.roundRect(2f, 2f, 116f, 120f, 8f, RED)
                canvas.drawText("上班了", 59f, 64f, textPaint(28f, Color.WHITE))
                canvas.drawText("努力工作", 59f, 91f, textPaint(11f, Color.WHITE))

                canvas.briefcase(133f, 56f, 242f, 102f, 6f, 9f)
                canvas.clock(210f, 30f, 17f)
                canvas.drawText("GO!", 166f, 35f, textPaint(16f, RED))
            }

            StatusCardKind.OFF_WORK -> {
                canvas.roundRect(2f, 2f, 116f, 120f, 8f, Color.BLACK)
                canvas.drawText("下班了", 59f, 64f, textPaint(28f, Color.WHITE))
                canvas.drawText("收工回家", 59f, 91f, textPaint(11f, Color.WHITE))

                // Sunset.
                canvas.circle(184f, 56f, 34f, RED)
                canvas.drawRect(122f, 94f, 248f, 104f, fillPaint(Color.BLACK))
                // Walking figure silhouette.
                canvas.circle(164f, 44f, 8f, Color.BLACK)
                canvas.line(164f, 53f, 164f, 80f, 7f, Color.BLACK)
                canvas.line(164f, 60f, 180f, 47f, 5f, Color.BLACK)
                canvas.line(164f, 62f, 151f, 74f, 5f, Color.BLACK)
                canvas.line(164f, 80f, 154f, 98f, 6f, Color.BLACK)
                canvas.line(164f, 80f, 176f, 98f, 6f, Color.BLACK)
                // City buildings on the right.
                canvas.drawRect(206f, 72f, 222f, 98f, fillPaint(Color.BLACK))
                canvas.drawRect(226f, 58f, 245f, 98f, fillPaint(Color.BLACK))
                canvas.circle(235f, 68f, 2f, Color.WHITE)
                canvas.circle(235f, 80f, 2f, Color.WHITE)
            }

            StatusCardKind.POOP -> {
                canvas.roundStrokeRect(3f, 3f, 247f, 119f, 8f, 4f, RED)
                canvas.drawText("去拉屎了", 62f, 64f, textPaint(25f, Color.BLACK))
                canvas.drawRect(16f, 73f, 108f, 78f, fillPaint(RED))
                canvas.drawText("稍等片刻", 62f, 98f, textPaint(11f, Color.BLACK))

                canvas.circle(188f, 62f, 38f, RED)
                canvas.drawOval(RectF(156f, 66f, 220f, 94f), fillPaint(Color.BLACK))
                canvas.drawOval(RectF(165f, 51f, 211f, 84f), fillPaint(Color.BLACK))
                canvas.drawOval(RectF(173f, 36f, 203f, 66f), fillPaint(Color.BLACK))
                canvas.drawPath(
                    Path().apply {
                        moveTo(178f, 43f)
                        quadTo(184f, 28f, 188f, 19f)
                        quadTo(193f, 29f, 198f, 43f)
                        close()
                    },
                    fillPaint(Color.BLACK),
                )
                canvas.circle(180f, 56f, 6f, Color.WHITE)
                canvas.circle(196f, 56f, 6f, Color.WHITE)
                canvas.circle(182f, 57f, 2.8f, Color.BLACK)
                canvas.circle(194f, 57f, 2.8f, Color.BLACK)
                canvas.drawPath(
                    Path().apply {
                        moveTo(183f, 66f)
                        quadTo(188f, 72f, 193f, 66f)
                    },
                    strokePaint(Color.WHITE, 2.5f),
                )
            }
        }
    }
}
