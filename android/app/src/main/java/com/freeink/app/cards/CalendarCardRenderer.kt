package com.freeink.app.cards

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.nlf.calendar.Solar
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.WeekFields
import kotlin.math.min

object CalendarCardRenderer {
    private const val RED = 0xFFC80000.toInt()
    private const val RENDER_SCALE = 2f
    private val headers = listOf("日", "一", "二", "三", "四", "五", "六")

    private fun textPaint(
        size: Float,
        color: Int = Color.BLACK,
        bold: Boolean = true,
        extraBold: Boolean = false,
        align: Paint.Align = Paint.Align.LEFT,
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = size
        textAlign = align
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        if (extraBold) {
            flags = flags or Paint.FAKE_BOLD_TEXT_FLAG
        }
    }

    private fun fillPaint(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    private fun fitEllipsis(value: String, paint: Paint, maxWidth: Float): String {
        if (value.isEmpty() || paint.measureText(value) <= maxWidth) return value
        val ellipsis = "…"
        var end = value.length
        while (end > 0 && paint.measureText(value.substring(0, end) + ellipsis) > maxWidth) {
            end--
        }
        return if (end <= 0) "" else value.substring(0, end) + ellipsis
    }

    private fun weekOfYear(date: LocalDate): Int =
        date.get(WeekFields.ISO.weekOfWeekBasedYear())

    private fun lunarHeaderText(
        date: LocalDate,
        lunar: com.nlf.calendar.Lunar,
        online: CalendarOnlineInfo?,
    ): String {
        val lunarText = online?.lunarText
            ?: "农历${lunar.getMonthInChinese()}月${lunar.getDayInChinese()}"
        val special = buildList {
            online?.holidayName?.takeIf { it.isNotBlank() }?.let(::add)
            online?.jieQi?.takeIf { it.isNotBlank() }?.let(::add)
            online?.festivals?.firstOrNull { it.isNotBlank() }?.let(::add)
        }.joinToString(" · ")
        val yearGanZhi = online?.yearGanZhi?.takeIf { it.isNotBlank() }
            ?: lunar.getYearInGanZhi()
        return if (special.isNotEmpty()) "$lunarText · $special"
        else "$lunarText · ${yearGanZhi}年"
    }

    fun render(
        date: LocalDate,
        city: String = "",
        weather: Weather? = null,
        online: CalendarOnlineInfo? = null,
    ): Bitmap {
        val width = 400
        val height = 300
        val bitmap = Bitmap.createBitmap(
            (width * RENDER_SCALE).toInt(),
            (height * RENDER_SCALE).toInt(),
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        canvas.scale(RENDER_SCALE, RENDER_SCALE)
        canvas.drawColor(Color.WHITE)

        val lunar = Solar.fromYmd(date.year, date.monthValue, date.dayOfMonth).getLunar()
        val weekText = "第${weekOfYear(date)}周"
        val headerBottom = 46f

        // Red header: date + week on line 1, lunar + weather fitted on line 2.
        canvas.drawRect(0f, 0f, width.toFloat(), headerBottom, fillPaint(RED))
        val titlePaint = textPaint(17f, Color.WHITE, bold = true, extraBold = true)
        val weekPaint = textPaint(13.5f, Color.WHITE, bold = true, extraBold = true, align = Paint.Align.RIGHT)
        val weekWidth = weekPaint.measureText(weekText)
        val title = fitEllipsis(
            "${date.year}年${date.monthValue}月${date.dayOfMonth}日 星期${"一二三四五六日"[date.dayOfWeek.value - 1]}",
            titlePaint,
            width - 16f - weekWidth - 8f,
        )
        canvas.drawText(title, 8f, 19.5f, titlePaint)
        canvas.drawText(weekText, width - 8f, 19.5f, weekPaint)

        val lunarText = lunarHeaderText(date, lunar, online)
        val weatherText = weather?.let {
            "${it.city} ${it.description} ${it.low}~${it.high}℃"
        } ?: city
        val lunarPaint = textPaint(12f, Color.WHITE, bold = true)
        if (weatherText.isNotBlank()) {
            val weatherPaint =
                textPaint(11f, Color.WHITE, bold = true, align = Paint.Align.RIGHT)
            val weatherShown = fitEllipsis(weatherText, weatherPaint, width * 0.46f)
            val weatherWidth = weatherPaint.measureText(weatherShown)
            val lunarShown = fitEllipsis(lunarText, lunarPaint, width - 16f - weatherWidth - 8f)
            canvas.drawText(lunarShown, 8f, 38.5f, lunarPaint)
            canvas.drawText(weatherShown, width - 8f, 38.5f, weatherPaint)
        } else {
            canvas.drawText(
                fitEllipsis(lunarText, lunarPaint, width - 16f),
                8f,
                38.5f,
                lunarPaint,
            )
        }

        // Weekday strip.
        val weekTop = headerBottom
        val weekHeight = 22f
        canvas.drawRect(0f, weekTop, width.toFloat(), weekTop + weekHeight, fillPaint(Color.BLACK))
        val gridLeft = 4f
        val gridRight = width - 4f
        val colWidth = (gridRight - gridLeft) / 7f
        val weekdayPaint = textPaint(15f, Color.WHITE, bold = true, extraBold = true, align = Paint.Align.CENTER)
        headers.forEachIndexed { index, header ->
            canvas.drawText(
                header,
                gridLeft + colWidth * (index + 0.5f),
                weekTop + 15.5f,
                weekdayPaint,
            )
        }

        val gridTop = weekTop + weekHeight
        val footerHeight = 30f
        val footerTop = height - footerHeight
        val gridBottom = footerTop - 2f
        val first = date.withDayOfMonth(1)
        val start = first.minusDays((first.dayOfWeek.value % 7).toLong())
        val daysInMonth = YearMonth.of(date.year, date.monthValue).lengthOfMonth()
        val last = date.withDayOfMonth(daysInMonth)
        val rows = (((last.toEpochDay() - start.toEpochDay()) / 7) + 1).toInt()
        val rowHeight = (gridBottom - gridTop) / rows
        val dayPaint = textPaint(
            min(20f, rowHeight * 0.52f),
            bold = true,
            extraBold = true,
            align = Paint.Align.CENTER,
        )
        val lunarPaintCell = textPaint(
            min(11.5f, rowHeight * 0.31f),
            bold = true,
            align = Paint.Align.CENTER,
        )
        val todayPaint = fillPaint(RED)

        for (row in 0 until rows) {
            for (column in 0 until 7) {
                val cell = start.plusDays((row * 7 + column).toLong())
                if (cell.monthValue != date.monthValue) continue
                val left = gridLeft + colWidth * column
                val top = gridTop + rowHeight * row
                val isToday = cell == date
                if (isToday) {
                    canvas.drawRoundRect(
                        RectF(
                            left + 1.5f,
                            top + 1.5f,
                            left + colWidth - 1.5f,
                            top + rowHeight - 1.5f,
                        ),
                        4f,
                        4f,
                        todayPaint,
                    )
                }

                val color = when {
                    isToday -> Color.WHITE
                    cell.dayOfWeek.value >= 6 -> RED
                    else -> Color.BLACK
                }
                dayPaint.color = color
                canvas.drawText(
                    cell.dayOfMonth.toString(),
                    left + colWidth / 2f,
                    top + rowHeight * 0.47f,
                    dayPaint,
                )

                val cellLunar =
                    Solar.fromYmd(cell.year, cell.monthValue, cell.dayOfMonth).getLunar()
                val lunarDay = if (cellLunar.getDayInChinese() == "初一") {
                    "${cellLunar.getMonthInChinese()}月"
                } else {
                    cellLunar.getDayInChinese()
                }
                lunarPaintCell.color = if (isToday) Color.WHITE else Color.BLACK
                canvas.drawText(
                    lunarDay,
                    left + colWidth / 2f,
                    top + rowHeight * 0.86f,
                    lunarPaintCell,
                )
            }
        }

        // Footer: 宜 / 忌 with bounded text so nothing overflows the panel edge.
        val labelPaint =
            textPaint(14f, Color.WHITE, bold = true, extraBold = true, align = Paint.Align.CENTER)
        val footerTextPaint = textPaint(13.5f, bold = true, extraBold = true)
        val footerBaseline = footerTop + 21f
        val blockTop = footerTop + 4f
        val blockBottom = footerTop + 24f
        val yiItems = online?.yi?.takeIf { it.isNotEmpty() } ?: lunar.getDayYi()
        val jiItems = online?.ji?.takeIf { it.isNotEmpty() } ?: lunar.getDayJi()
        canvas.drawRect(6f, blockTop, 26f, blockBottom, fillPaint(RED))
        canvas.drawText("宜", 16f, footerBaseline, labelPaint)
        val yi = yiItems.take(3).joinToString(" ")
        canvas.drawText(
            fitEllipsis(yi, footerTextPaint, 166f),
            31f,
            footerBaseline,
            footerTextPaint,
        )

        canvas.drawRect(204f, blockTop, 224f, blockBottom, fillPaint(RED))
        canvas.drawText("忌", 214f, footerBaseline, labelPaint)
        val ji = jiItems.take(2).joinToString(" ")
        canvas.drawText(
            fitEllipsis(ji, footerTextPaint, 165f),
            229f,
            footerBaseline,
            footerTextPaint,
        )

        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }

    fun renderDaily(
        date: LocalDate,
        city: String = "",
        weather: Weather? = null,
        online: CalendarOnlineInfo? = null,
    ): Bitmap {
        val width = 250
        val height = 122
        val bitmap = Bitmap.createBitmap(
            (width * RENDER_SCALE).toInt(),
            (height * RENDER_SCALE).toInt(),
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        canvas.scale(RENDER_SCALE, RENDER_SCALE)
        canvas.drawColor(Color.WHITE)

        val lunar = Solar.fromYmd(date.year, date.monthValue, date.dayOfMonth).getLunar()
        val weekText = "第${weekOfYear(date)}周"

        // Header.
        canvas.drawRect(0f, 0f, width.toFloat(), 22f, fillPaint(RED))
        val titlePaint = textPaint(12f, Color.WHITE, bold = true, extraBold = true)
        val weekPaint = textPaint(11f, Color.WHITE, bold = true, extraBold = true, align = Paint.Align.RIGHT)
        val weekWidth = weekPaint.measureText(weekText)
        val title = fitEllipsis(
            "${date.year}年${date.monthValue}月${date.dayOfMonth}日 星期${"一二三四五六日"[date.dayOfWeek.value - 1]}",
            titlePaint,
            width - 12f - weekWidth - 6f,
        )
        canvas.drawText(title, 6f, 15f, titlePaint)
        canvas.drawText(weekText, width - 6f, 15f, weekPaint)

        // Lunar + weather, each bounded to the panel width.
        val lunarText = lunarHeaderText(date, lunar, online)
        val weatherText = weather?.let {
            "${it.city} ${it.description} ${it.current}℃ ${it.low}~${it.high}℃"
        } ?: city
        val lunarPaint = textPaint(9.5f, bold = true)
        val weatherPaint = textPaint(9f, bold = true)
        canvas.drawText(
            fitEllipsis(lunarText, lunarPaint, width - 12f),
            6f,
            34f,
            lunarPaint,
        )
        if (weatherText.isNotBlank()) {
            canvas.drawText(
                fitEllipsis(weatherText, weatherPaint, width - 12f),
                6f,
                46f,
                weatherPaint,
            )
        }

        // Big day number on the right.
        val dayPaint = textPaint(34f, RED, bold = true, extraBold = true, align = Paint.Align.RIGHT)
        canvas.drawText(date.dayOfMonth.toString(), width - 8f, 88f, dayPaint)

        // 宜 / 忌 on the left, capped before the big day number starts.
        val labelPaint =
            textPaint(10.5f, Color.WHITE, bold = true, extraBold = true, align = Paint.Align.CENTER)
        val footerTextPaint = textPaint(10.5f, bold = true, extraBold = true)
        val yiItems = online?.yi?.takeIf { it.isNotEmpty() } ?: lunar.getDayYi()
        val jiItems = online?.ji?.takeIf { it.isNotEmpty() } ?: lunar.getDayJi()
        val yi = yiItems.take(3).joinToString(" ")
        val ji = jiItems.take(2).joinToString(" ")
        val labelLeft = 6f
        val textLeft = 26f
        val maxTextWidth = 190f - textLeft

        canvas.drawRect(labelLeft, 60f, labelLeft + 15f, 75f, fillPaint(RED))
        canvas.drawText("宜", labelLeft + 7.5f, 71.5f, labelPaint)
        canvas.drawText(
            fitEllipsis(yi, footerTextPaint, maxTextWidth),
            textLeft,
            71.5f,
            footerTextPaint,
        )

        canvas.drawRect(labelLeft, 80f, labelLeft + 15f, 95f, fillPaint(RED))
        canvas.drawText("忌", labelLeft + 7.5f, 91.5f, labelPaint)
        canvas.drawText(
            fitEllipsis(ji, footerTextPaint, maxTextWidth),
            textLeft,
            91.5f,
            footerTextPaint,
        )

        // Bottom rule + week/day-of-year line.
        canvas.drawRect(0f, 105f, width.toFloat(), 106.5f, fillPaint(Color.BLACK))
        val footerPaint = textPaint(9f, bold = true)
        val footerText = "第${weekOfYear(date)}周 · 今年第${date.dayOfYear}天"
        canvas.drawText(
            fitEllipsis(footerText, footerPaint, width - 12f),
            6f,
            117f,
            footerPaint,
        )

        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }
}
