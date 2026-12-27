package com.p1dor.glass

import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.*
import kotlinx.coroutines.*

class PlayerService : MediaSessionService() {
    private var session: MediaSession? = null
    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true).build()
        session = MediaSession.Builder(this, player).build()
    }
    override fun onGetSession(info: MediaSession.ControllerInfo) = session
    override fun onDestroy() {
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}

data class Track(
    val title: String, val artist: String, val art: String? = null,
    val uri: Uri? = null, val sc: String? = null, val artistUrl: String? = null, val durationMs: Long = 0
) {
    val key: String get() = sc ?: uri.toString()
}

fun loadLocal(ctx: Context): List<Track> {
    val out = mutableListOf<Track>()
    val col = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val proj = arrayOf("_id", "title", "artist", "album_id", "duration")
    ctx.contentResolver.query(col, proj, "is_music != 0", null, "date_added DESC")?.use { c ->
        while (c.moveToNext()) {
            val art = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), c.getLong(3))
            out += Track(
                c.getString(1) ?: "Без названия",
                c.getString(2)?.takeIf { it != "<unknown>" } ?: "Неизвестный артист",
                art.toString(), ContentUris.withAppendedId(col, c.getLong(0)), durationMs = c.getLong(4)
            )
        }
    }
    return out
}

/** Один пульт на всё: файлы, SoundCloud и бесконечная волна */
class Deck(ctx: Context, private val store: Store) {
    var current by mutableStateOf<Track?>(null); private set
    var playing by mutableStateOf(false); private set
    var position by mutableLongStateOf(0L); private set
    var duration by mutableLongStateOf(0L); private set
    var status by mutableStateOf(""); private set
    var queue by mutableStateOf<List<Track>>(emptyList()); private set
    var index by mutableIntStateOf(0); private set
    var wave by mutableStateOf(false); private set
    var repeatOne by mutableStateOf(false); private set
    var sleepMinutes by mutableIntStateOf(0); private set

    private var player: MediaController? = null
    private var loading: Job? = null
    private var preload: Job? = null
    private var extend: Job? = null
    private var sleeper: Job? = null
    private var heard = 0L
    private var lastTick = 0L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    init {
        val token = SessionToken(ctx, ComponentName(ctx, PlayerService::class.java))
        val future = MediaController.Builder(ctx, token).buildAsync()
        future.addListener({
            player = future.get().also { c ->
                c.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) {
                        if (loading?.isActive == true) return
                        playing = player.isPlaying
                        val i = player.currentMediaItem?.mediaId?.toIntOrNull() ?: return
                        val t = queue.getOrNull(i) ?: return
                        if (current?.key != t.key) flush()
                        index = i; current = t
                        if (player.isPlaying) store.remember(t)
                        extendWave()
                        preloadNext()
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        status = "Не получилось воспроизвести. Нажми play ещё раз."
                    }
                })
            }
        }, ContextCompat.getMainExecutor(ctx))
    }

    private fun flush() {
        current?.let { store.listened(it, heard) }
        heard = 0
    }

    fun tick() {
        val c = player ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        if (c.isPlaying && lastTick > 0) heard += (now - lastTick).coerceAtMost(1000)
        lastTick = now
        if (loading?.isActive == true || current == null) return
        position = c.currentPosition
        duration = c.duration.takeIf { it > 0 } ?: current?.durationMs ?: 0
    }

    private suspend fun resolve(i: Int, t: Track): MediaItem {
        val (uri, hls) = if (t.sc != null) Sc.stream(t.sc).let { Uri.parse(it.first) to it.second }
            else t.uri!! to false
        return MediaItem.Builder()
            .setMediaId(i.toString()).setUri(uri)
            .setMimeType(if (hls) MimeTypes.APPLICATION_M3U8 else null)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(t.title).setArtist(t.artist)
                .setArtworkUri(t.art?.let(Uri::parse)).build())
            .build()
    }

    fun play(list: List<Track>, i: Int, isWave: Boolean = false) {
        val c = player ?: return
        val t = list.getOrNull(i) ?: return
        loading?.cancel(); preload?.cancel(); extend?.cancel()
        flush()
        queue = list; index = i; current = t; wave = isWave; status = ""
        position = 0; duration = t.durationMs; playing = false
        c.pause(); c.clearMediaItems()
        loading = scope.launch {
            try {
                val item = resolve(i, t)
                c.setMediaItem(item)
                c.repeatMode = if (repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                c.setPlaybackSpeed(store.speed)
                c.prepare(); c.play()
                loading = null
                playing = true
                store.remember(t)
                extendWave()
                preloadNext()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = e.message ?: "Ошибка SoundCloud"
            }
        }
    }

    private fun extendWave() {
        if (!wave || extend?.isActive == true || index < queue.size - 3) return
        val seed = current ?: return
        extend = scope.launch {
            val more = buildWave(store, around = seed, exclude = queue.map { it.key }.toSet())
            queue = queue + more
            preloadNext()
        }
    }

    private fun preloadNext() {
        val c = player ?: return
        val from = index
        if (preload?.isActive == true || c.mediaItemCount == 0 || c.hasNextMediaItem()) return
        val list = queue
        preload = scope.launch {
            for (n in from + 1..minOf(from + 5, list.lastIndex)) {
                val item = try { resolve(n, list[n]) }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { continue }
                val ended = c.playbackState == Player.STATE_ENDED
                c.addMediaItem(item)
                if (ended) { c.seekToNextMediaItem(); c.play() }
                return@launch
            }
        }
    }

    fun toggle() {
        val c = player ?: return
        when {
            c.playerError != null || c.mediaItemCount == 0 -> play(queue, index, wave)
            c.isPlaying -> c.pause()
            else -> c.play()
        }
    }
    fun next() {
        val c = player ?: return
        if (loading?.isActive != true && c.hasNextMediaItem()) c.seekToNextMediaItem() else play(queue, index + 1, wave)
    }
    fun prev() {
        val c = player ?: return
        if (c.currentPosition > 3000 || index == 0) c.seekTo(0) else play(queue, index - 1, wave)
    }
    fun seek(ms: Long) { position = ms; player?.seekTo(ms) }
    fun toggleRepeat() {
        repeatOne = !repeatOne
        player?.repeatMode = if (repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }
    fun applySpeed() { player?.setPlaybackSpeed(store.speed) }
    fun cycleSleep() {
        sleepMinutes = when (sleepMinutes) { 0 -> 15; 15 -> 30; 30 -> 60; else -> 0 }
        sleeper?.cancel()
        val m = sleepMinutes
        if (m > 0) sleeper = scope.launch {
            delay(m * 60_000L)
            player?.pause(); sleepMinutes = 0
        }
    }
}
