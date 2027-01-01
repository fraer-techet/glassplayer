package com.p1dor.glass

import android.content.Context
import androidx.compose.runtime.*
import org.json.JSONArray
import org.json.JSONObject

/** Всё, что хранится на телефоне: коллекция и настройки */
class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("glass", Context.MODE_PRIVATE)

    var likes by mutableStateOf(read("likes")); private set
    var reposts by mutableStateOf(read("reposts")); private set
    var history by mutableStateOf(read("history")); private set
    var follows by mutableStateOf(p.getStringSet("follows", emptySet())!!.toSet()); private set
    var dislikes by mutableStateOf(p.getStringSet("dislikes", emptySet())!!.toSet()); private set

    /** Файлы с телефона: тоже «мой вкус» (не сохраняются, читаются при запуске) */
    var localTracks: List<Track> = emptyList()
    var playlists by mutableStateOf(p.getStringSet("playlists", emptySet())!!.sorted().associateWith { read("pl:$it") }); private set
    var totalMs by mutableLongStateOf(p.getLong("totalMs", 0)); private set
    var scores by mutableStateOf(readMap("scores")); private set
    var plays by mutableStateOf(readMap("plays")); private set

    var nick by mutableStateOf(p.getString("sc", "") ?: "")
    var blur by mutableFloatStateOf(p.getFloat("blur", 16f))
    var refraction by mutableFloatStateOf(p.getFloat("refraction", 1.4f))
    var tint by mutableFloatStateOf(p.getFloat("tint", .08f))
    var background by mutableIntStateOf(p.getInt("bg5", 3))
    var animate by mutableStateOf(p.getBoolean("animate", true))
    var colorArt by mutableStateOf(p.getBoolean("color5", true))
    var beat by mutableStateOf(p.getBoolean("beat", true))
    var redAccent by mutableStateOf(p.getBoolean("red", true))
    var speed by mutableFloatStateOf(p.getFloat("speed", 1f))
    var character by mutableIntStateOf(p.getInt("character", 1))

    fun save() {
        p.edit().putString("sc", nick).putFloat("blur", blur).putFloat("refraction", refraction)
            .putFloat("tint", tint).putInt("bg5", background).putBoolean("animate", animate)
            .putBoolean("color5", colorArt).putBoolean("red", redAccent).putFloat("speed", speed).putInt("character", character).putBoolean("beat", beat).apply()
    }

    fun addTo(name: String, t: Track) {
        val list = (playlists[name].orEmpty().filter { it.key != t.key }) + t
        playlists = playlists + (name to list)
        p.edit().putStringSet("playlists", playlists.keys.toSet()).apply()
        write("pl:$name", list)
    }
    fun removePlaylist(name: String) {
        playlists = playlists - name
        p.edit().putStringSet("playlists", playlists.keys.toSet()).remove("pl:$name").apply()
    }

    /** Дослушал: артист нравится. Быстро переключил: не очень */
    fun listened(t: Track, ms: Long) {
        if (ms < 3000) return
        totalMs += ms
        val full = ms > 60_000 || (t.durationMs > 0 && ms > t.durationMs / 2)
        if (full) plays = plays + (t.artist to (plays[t.artist] ?: 0) + 1)
        val delta = if (full) 1 else if (ms < 20_000) -1 else 0
        scores = scores + (t.artist to ((scores[t.artist] ?: 0) + delta).coerceIn(-6, 20))
        p.edit().putLong("totalMs", totalMs).putString("scores", JSONObject(scores as Map<*, *>).toString())
            .putString("plays", JSONObject(plays as Map<*, *>).toString()).apply()
    }

    fun taste(artist: String) = (scores[artist] ?: 0) +
        3 * likes.count { it.artist == artist } + 3 * reposts.count { it.artist == artist } +
        (if (localTracks.any { it.artist == artist }) 2 else 0)

    private fun readMap(name: String): Map<String, Int> = runCatching {
        val o = JSONObject(p.getString(name, "{}")!!)
        o.keys().asSequence().associateWith { o.getInt(it) }
    }.getOrDefault(emptyMap())

    fun liked(t: Track) = likes.any { it.key == t.key }
    fun reposted(t: Track) = reposts.any { it.key == t.key }
    fun toggleLike(t: Track) { likes = toggle(likes, t); write("likes", likes) }
    fun toggleRepost(t: Track) { reposts = toggle(reposts, t); write("reposts", reposts) }
    fun remember(t: Track) {
        if (history.firstOrNull()?.key == t.key) return
        history = (listOf(t) + history.filter { it.key != t.key }).take(100); write("history", history)
    }
    fun toggleFollow(url: String) {
        follows = if (url in follows) follows - url else follows + url
        p.edit().putStringSet("follows", follows).apply()
    }
    fun dislike(t: Track) {
        dislikes = dislikes + t.key
        p.edit().putStringSet("dislikes", dislikes).apply()
        if (liked(t)) toggleLike(t)
    }
    fun clearHistory() { history = emptyList(); write("history", history) }
    fun clearDislikes() { dislikes = emptySet(); p.edit().remove("dislikes").apply() }

    private fun toggle(list: List<Track>, t: Track) =
        if (list.any { it.key == t.key }) list.filter { it.key != t.key } else listOf(t) + list

    private fun write(name: String, list: List<Track>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("t", it.title).put("a", it.artist).put("i", it.art ?: "")
                .put("u", it.uri?.toString() ?: "").put("s", it.sc ?: "").put("p", it.artistUrl ?: "")
                .put("d", it.durationMs))
        }
        p.edit().putString(name, a.toString()).apply()
    }

    private fun read(name: String): List<Track> = runCatching {
        val a = JSONArray(p.getString(name, "[]"))
        List(a.length()) { n ->
            val o = a.getJSONObject(n)
            fun s(k: String) = o.optString(k).ifEmpty { null }
            Track(o.getString("t"), o.getString("a"), s("i"), s("u")?.let(android.net.Uri::parse),
                s("s"), s("p"), o.optLong("d"))
        }
    }.getOrDefault(emptyList())
}
