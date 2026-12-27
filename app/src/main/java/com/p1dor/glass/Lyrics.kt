package com.p1dor.glass

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** timeMs = -1, если текст без таймингов */
data class Line(val timeMs: Long, val text: String)

fun query(t: Track): String {
    val title = t.title.replace(Regex("""\(.*?\)|\[.*?]"""), "").trim()
    return if (" - " in title || t.sc != null || t.artist.startsWith("Неизвестный")) title
    else "${t.artist} $title"
}

suspend fun fetchLyrics(t: Track): List<Line> = withContext(Dispatchers.IO) {
    val url = "https://lrclib.net/api/search?q=" + URLEncoder.encode(query(t).replace(" - ", " "), "UTF-8")
    val c = URL(url).openConnection() as HttpURLConnection
    c.setRequestProperty("User-Agent", "Glass/1.0 (personal player)")
    c.connectTimeout = 8000; c.readTimeout = 8000
    val results = try { JSONArray(c.inputStream.bufferedReader().readText()) } finally { c.disconnect() }
    val items = List(results.length()) { results.getJSONObject(it) }
        // отсекаем ремиксы и другие версии с сильно другой длиной
        .filter { t.durationMs <= 0 || kotlin.math.abs(it.optDouble("duration", 0.0) * 1000 - t.durationMs) < 7000 }
    val synced = items.firstOrNull { !it.isNull("syncedLyrics") && it.optString("syncedLyrics").isNotBlank() }
    if (synced != null) {
        val re = Regex("""\[(\d+):(\d+(?:\.\d+)?)](.*)""")
        synced.getString("syncedLyrics").lines().mapNotNull { l ->
            re.matchEntire(l.trim())?.destructured?.let { (m, s, x) ->
                Line(m.toLong() * 60000 + (s.toDouble() * 1000).toLong(), x.trim().ifEmpty { "♪" })
            }
        }
    } else {
        items.firstOrNull { !it.isNull("plainLyrics") }?.getString("plainLyrics")
            ?.lines()?.map { Line(-1, it) } ?: emptyList()
    }
}
