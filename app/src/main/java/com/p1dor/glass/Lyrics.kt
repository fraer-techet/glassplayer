package com.p1dor.glass

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** timeMs = -1, если текст без таймингов */
data class Line(val timeMs: Long, val text: String)

/** Один найденный вариант. neteaseId > 0: сам текст ещё нужно скачать */
data class Variant(
    val title: String, val artist: String, val seconds: Int, val source: String,
    val synced: String = "", val plain: String = "", val neteaseId: Long = 0
)

/** Артист и название без «(prod. ...)», «feat.» и прочего мусора с SoundCloud */
fun cleanName(t: Track): Pair<String, String> {
    var title = t.title
        .replace(Regex("""\([^)]*\)|\[[^\]]*\]|\{[^\}]*\}"""), " ")
        .replace(Regex("""(?i)\b(feat\.?|ft\.|prod\.?( by)?)\s.*$"""), " ")
        .replace(Regex("""[^\p{L}\p{N}\s'&,.\-–—]"""), " ")
    var artist = if (t.artist.startsWith("Неизвестный") || t.artist == "SoundCloud") "" else t.artist
    val parts = title.split(Regex("""\s[-–—]\s"""), 2)
    if (parts.size == 2) { artist = parts[0]; title = parts[1] }
    fun trim(s: String) = s.replace(Regex("""\s+"""), " ").trim()
    return trim(artist) to trim(title).ifEmpty { t.title }
}

fun query(t: Track): String = cleanName(t).let { "${it.first} ${it.second}".trim() }

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

private fun get(url: String): String {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.setRequestProperty("User-Agent", "Glass/4.0 (personal player)")
        c.setRequestProperty("Referer", "https://music.163.com")
        c.connectTimeout = 10000; c.readTimeout = 15000
        if (c.responseCode >= 400) throw IOException("HTTP ${c.responseCode}")
        return c.inputStream.bufferedReader().use { it.readText() }
    } finally { c.disconnect() }
}

private fun JSONObject.text(k: String) = if (isNull(k)) "" else optString(k)

private fun lrclib(params: String): List<Variant> {
    val a = JSONArray(get("https://lrclib.net/api/search?$params"))
    return List(a.length()) { i ->
        val o = a.getJSONObject(i)
        Variant(o.text("trackName"), o.text("artistName"), o.optDouble("duration", 0.0).toInt(), "LRCLIB",
            o.text("syncedLyrics"), o.text("plainLyrics"))
    }.filter { it.synced.isNotBlank() || it.plain.isNotBlank() }
}

private fun netease(q: String): List<Variant> {
    val songs = JSONObject(get("https://music.163.com/api/search/get?type=1&limit=6&s=" + enc(q)))
        .optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
    return List(songs.length()) { i ->
        val o = songs.getJSONObject(i)
        Variant(o.text("name"), o.optJSONArray("artists")?.optJSONObject(0)?.text("name") ?: "",
            (o.optLong("duration") / 1000).toInt(), "NetEase", neteaseId = o.optLong("id"))
    }
}

/** Ищет во всех источниках. Падает, только если не ответил вообще никто */
suspend fun searchLyrics(q: String, artist: String = "", title: String = ""): List<Variant> = withContext(Dispatchers.IO) {
    val found = mutableListOf<Variant>()
    var answered = false
    var error: Exception? = null
    val calls = mutableListOf<() -> List<Variant>>()
    if (artist.isNotEmpty()) calls += { lrclib("track_name=${enc(title)}&artist_name=${enc(artist)}") }
    calls += { lrclib("q=" + enc(q)) }
    if (title.isNotEmpty() && title != q) calls += { lrclib("track_name=" + enc(title)) }
    calls += { netease(q) }
    for (call in calls) try { found += call(); answered = true }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e }
    if (!answered) throw error ?: IOException("Нет ответа")
    found.distinct()
}

private fun words(s: String) = s.lowercase().replace('ё', 'е').split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotEmpty() }.toSet()
private fun overlap(a: String, b: String): Float {
    val x = words(a); val y = words(b)
    return if (x.isEmpty() || y.isEmpty()) 0f else x.intersect(y).size.toFloat() / minOf(x.size, y.size)
}

private fun score(v: Variant, t: Track): Float {
    val (artist, title) = cleanName(t)
    val name = overlap(v.title, title)
    if (name < .6f) return -100f
    val who = overlap(v.artist, artist)
    val diff = if (t.durationMs > 0 && v.seconds > 0) kotlin.math.abs(v.seconds - t.durationMs / 1000) else 5L
    // чужой артист и чужая длина: почти наверняка другая песня
    if (artist.isNotEmpty() && who == 0f && diff > 4) return -100f
    return name * 3 + who * 3 + (if (diff <= 3) 3 else if (diff <= 10) 1 else -2) +
        (if (v.synced.isNotBlank()) 2 else if (v.neteaseId > 0) 1 else 0)
}

/** Возвращает сам LRC или обычный текст варианта */
suspend fun loadVariant(v: Variant): String = withContext(Dispatchers.IO) {
    if (v.neteaseId == 0L) v.synced.ifBlank { v.plain }
    else JSONObject(get("https://music.163.com/api/song/lyric?lv=1&kv=1&tv=-1&id=${v.neteaseId}"))
        .optJSONObject("lrc")?.text("lyric").orEmpty()
}

fun parseLyrics(raw: String): List<Line> {
    val re = Regex("""\[(\d+):(\d+(?:[.:]\d+)?)]""")
    val credits = Regex("""作词|作曲|编曲|制作人|混音""")
    val timed = raw.lines().flatMap { l ->
        val marks = re.findAll(l).toList()
        val text = l.replace(re, "").trim()
        if (credits.containsMatchIn(text)) emptyList() else marks.map {
            val (m, s) = it.destructured
            Line(m.toLong() * 60000 + (s.replace(':', '.').toDouble() * 1000).toLong(), text.ifEmpty { "• • •" })
        }
    }.sortedBy { it.timeMs }
    if (timed.isNotEmpty()) return timed
    return raw.lines().filter { !it.startsWith("[") }.map { Line(-1, it.trim()) }.dropWhile { it.text.isEmpty() }
}

/** Кэш и сдвиг таймингов для каждого трека */
class LyricsCache(ctx: Context) {
    private val p = ctx.getSharedPreferences("lyrics", Context.MODE_PRIVATE)
    fun get(t: Track): String? = p.getString(t.key, null)
    fun put(t: Track, raw: String) = p.edit().putString(t.key, raw).apply()
    fun offset(t: Track) = p.getLong("off:" + t.key, 0)
    fun setOffset(t: Track, ms: Long) = p.edit().putLong("off:" + t.key, ms).apply()
}

/** null: честно не нашли. Исключение: нет связи с сервисами */
suspend fun findLyrics(t: Track, cache: LyricsCache): String? {
    cache.get(t)?.let { return it }
    val (artist, title) = cleanName(t)
    val ranked = searchLyrics(query(t), artist, title).map { it to score(it, t) }
        .filter { it.second > 0 }.sortedByDescending { it.second }
    for ((v, _) in ranked.take(4)) {
        val raw = try { loadVariant(v) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { "" }
        if (parseLyrics(raw).any { it.text.isNotBlank() }) { cache.put(t, raw); return raw }
    }
    return null
}
