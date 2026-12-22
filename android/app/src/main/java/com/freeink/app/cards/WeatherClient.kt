package com.freeink.app.cards

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Weather(
    val city: String,
    val description: String,
    val low: String,
    val high: String,
    val current: String,
    val humidity: String,
)

object WeatherClient {
    // wttr.in / WWO weather codes -> Chinese descriptions. This keeps the
    // generated e-ink card fully Chinese even when wttr.in has no translation
    // for a code (e.g. 149 "Smoky haze").
    private val descriptionZh = mapOf(
        "113" to "晴",
        "116" to "多云",
        "119" to "阴",
        "122" to "阴天",
        "143" to "薄雾",
        "149" to "烟霾",
        "176" to "局部有雨",
        "179" to "局部有雪",
        "182" to "局部雨夹雪",
        "185" to "局部冻毛毛雨",
        "200" to "可能有雷阵雨",
        "227" to "吹雪",
        "230" to "暴风雪",
        "248" to "雾",
        "260" to "冻雾",
        "263" to "局部毛毛雨",
        "266" to "毛毛雨",
        "281" to "冻毛毛雨",
        "284" to "强冻毛毛雨",
        "293" to "局部小雨",
        "296" to "小雨",
        "299" to "间歇中雨",
        "302" to "中雨",
        "305" to "间歇大雨",
        "308" to "大雨",
        "311" to "小冻雨",
        "314" to "中到大冻雨",
        "317" to "小雨夹雪",
        "320" to "中到大雨夹雪",
        "323" to "局部小雪",
        "326" to "小雪",
        "329" to "局部中雪",
        "332" to "中雪",
        "335" to "局部大雪",
        "338" to "大雪",
        "350" to "冰粒",
        "353" to "小阵雨",
        "356" to "中到大阵雨",
        "359" to "暴雨",
        "362" to "小阵雨夹雪",
        "365" to "中到大阵雨夹雪",
        "368" to "小阵雪",
        "371" to "中到大阵雪",
        "374" to "小冰粒阵",
        "377" to "中到大冰粒阵",
        "386" to "局部雷阵雨",
        "389" to "中到大雷阵雨",
        "392" to "局部雷阵雪",
        "395" to "中到大雷阵雪",
    )

    private fun hasChinese(value: String): Boolean =
        value.any { it.code in 0x4E00..0x9FFF }

    suspend fun fetch(city: String): Weather? = withContext(Dispatchers.IO) {
        runCatching {
            val encoded = URLEncoder.encode(city, Charsets.UTF_8.name())
            val connection = URL("https://wttr.in/$encoded?format=j1&lang=zh")
                .openConnection() as HttpURLConnection
            connection.connectTimeout = 6_000
            connection.readTimeout = 6_000
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", "FreeInk/1.0")
            try {
                val body = connection.inputStream
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
                val root = JSONObject(body)
                val current = root.getJSONArray("current_condition").getJSONObject(0)
                val today = root.getJSONArray("weather").getJSONObject(0)
                val code = current.optString("weatherCode")
                val rawDescription = current
                    .optJSONArray("weatherDesc")
                    ?.optJSONObject(0)
                    ?.optString("value")
                    .orEmpty()
                val description = descriptionZh[code]
                    ?: rawDescription.takeIf { hasChinese(it) }
                    ?: descriptionZh.entries.firstOrNull()?.value
                    ?: rawDescription
                Weather(
                    city = city,
                    description = description,
                    low = today.optString("mintempC"),
                    high = today.optString("maxtempC"),
                    current = current.optString("temp_C"),
                    humidity = current.optString("humidity"),
                )
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }
}
