package com.freeink.app.cards

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

data class CalendarOnlineInfo(
    val lunarText: String? = null,
    val yearGanZhi: String? = null,
    val yi: List<String> = emptyList(),
    val ji: List<String> = emptyList(),
    val festivals: List<String> = emptyList(),
    val jieQi: String? = null,
    val holidayName: String? = null,
    val isHoliday: Boolean = false,
    val isWorkday: Boolean = false,
)

/**
 * Online Chinese calendar sources (with short timeouts and offline fallback):
 *  - sojson lunar API: lunar date, almanac 宜/忌, festivals and solar terms
 *  - timor.tech holiday API: statutory holiday / adjusted workday name
 * Successful almanac responses are cached per day to avoid hitting the free
 * API rate limit. If online data is unavailable the renderer falls back to the
 * bundled cn.6tail:lunar library.
 */
object CalendarOnlineClient {
    private val almanacCache = mutableMapOf<LocalDate, CalendarOnlineInfo>()

    suspend fun fetch(date: LocalDate): CalendarOnlineInfo? = withContext(Dispatchers.IO) {
        val almanac = synchronized(almanacCache) { almanacCache[date] } ?: fetchAlmanac(date)?.also {
            synchronized(almanacCache) { almanacCache[date] = it }
        }
        val holiday = fetchHoliday(date)
        if (almanac == null && holiday == null) return@withContext null
        (almanac ?: CalendarOnlineInfo()).copy(
            holidayName = holiday?.name,
            isHoliday = holiday?.isHoliday ?: false,
            isWorkday = holiday?.isWorkday ?: false,
        )
    }

    private data class HolidayData(
        val name: String?,
        val isHoliday: Boolean,
        val isWorkday: Boolean,
    )

    private fun getJson(url: String, referer: String? = null): JSONObject? = runCatching {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 3_500
        connection.readTimeout = 3_500
        connection.requestMethod = "GET"
        // sojson rejects non-browser user agents with a fake "interface outage".
        connection.setRequestProperty("User-Agent", "Mozilla/5.0")
        if (referer != null) connection.setRequestProperty("Referer", referer)
        try {
            val body = connection.inputStream
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }.getOrNull()

    private fun fetchAlmanac(date: LocalDate): CalendarOnlineInfo? {
        val root = getJson("https://www.sojson.com/open/api/lunar/json.shtml?date=$date")
            ?: return null
        if (root.optInt("status", -1) != 200) return null
        val data = root.optJSONObject("data") ?: return null

        val month = data.optString("cnmonth").trim()
        val day = data.optString("cnday").trim()
        val lunarText = if (month.isNotEmpty() && day.isNotEmpty()) {
            "农历${month}月${day}"
        } else {
            null
        }
        val yearGanZhi = data.optString("cyclicalYear")
            .ifBlank { data.optString("hyear") }
            .trim()

        val festivals = mutableListOf<String>()
        data.optJSONArray("festivalList")?.let { array ->
            for (i in 0 until array.length()) {
                val item = array.optString(i).trim()
                if (item.isNotEmpty()) festivals += item
            }
        }

        var jieQi: String? = null
        data.optJSONObject("jieqi")?.let { map ->
            val keys = map.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (key.toIntOrNull() == date.dayOfMonth) {
                    val value = map.optString(key).trim()
                    if (value.isNotEmpty()) jieQi = value
                    break
                }
            }
        }

        return CalendarOnlineInfo(
            lunarText = lunarText,
            yearGanZhi = yearGanZhi.ifEmpty { null },
            yi = splitItems(data.optString("suit")),
            ji = splitItems(data.optString("taboo")),
            festivals = festivals,
            jieQi = jieQi,
        )
    }

    private fun fetchHoliday(date: LocalDate): HolidayData? {
        val root = getJson(
            "https://timor.tech/api/holiday/info/$date",
            referer = "https://timor.tech/",
        ) ?: return null
        if (root.optInt("code", -1) != 0) return null
        val holiday = root.optJSONObject("holiday") ?: return HolidayData(null, false, false)
        val name = holiday.optString("name").trim().ifEmpty { null }
        val isHoliday = holiday.optBoolean("holiday", false)
        return HolidayData(
            name = name,
            isHoliday = isHoliday,
            isWorkday = !isHoliday && holiday.has("holiday"),
        )
    }

    private fun splitItems(value: String): List<String> =
        value.split(',', '，', '、', ';', '；')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "无" }
}
