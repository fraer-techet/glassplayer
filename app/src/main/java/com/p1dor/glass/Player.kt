package com.p1dor.glass

import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.media3.common.*
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.*
import kotlinx.coroutines.*

class PlayerService : MediaSessionService() {
    private var session: MediaSession? = null
    override fun onCreate() {
        super.onCreate()
        // ответвляем копию звука в анализатор битов
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf<AudioProcessor>(TeeAudioProcessor(Beat)))
                    .build()
        }
        val player = ExoPlayer.Builder(this, renderers)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true).build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = Beat.setPlaying(isPlaying)
            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                Beat.speed = playbackParameters.speed
            }
        })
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
    private var failures = 0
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
                        if (player.isPlaying) { failures = 0; status = "" }
                        extendWave()
                        preloadNext()
                        if (player.playbackState == Player.STATE_ENDED && preload?.isActive != true) advance()
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        status = "Трек не играет, переключаю…"
                        skipBroken()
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
        c.pause(); c.clearMediaItems()
        flush()
        queue = list; index = i; current = t; wave = isWave; status = ""
        position = 0; duration = t.durationMs; playing = false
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
                loading = null
                skipBroken()
            }
        }
    }

    private fun extendWave() {
        // волна подгружается заранее, обычный список продолжается похожими, когда дошёл до конца
        val edge = if (wave) queue.size - 3 else queue.lastIndex
        if (repeatOne || extend?.isActive == true || index < edge) return
        val seed = current ?: return
        extend = scope.launch {
            val more = buildWave(store, around = seed, exclude = queue.map { it.key }.toSet())
            queue = queue + more
            preloadNext()
            if (player?.playbackState == Player.STATE_ENDED && preload?.isActive != true) advance()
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
            // ни один из следующих не загрузился: если уже тишина, прыгаем дальше
            if (c.playbackState == Player.STATE_ENDED && from + 6 <= list.lastIndex) play(list, from + 6, wave)
        }
    }

    private fun advance() {
        val c = player ?: return
        if (loading?.isActive == true) return
        if (c.hasNextMediaItem()) { c.seekToNextMediaItem(); c.play() }
        else if (index < queue.lastIndex) play(queue, index + 1, wave)
    }

    /** Нерабочий трек пропускаем, но не больше трёх подряд (вдруг просто нет сети) */
    private fun skipBroken() {
        if (++failures > 3 || index >= queue.lastIndex) return
        val at = index
        scope.launch {
            delay(800)
            if (index == at) play(queue, at + 1, wave)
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
    /** Волна от конкретного трека: сначала он, потом похожие */
    fun startStation(t: Track) {
        if (current?.key != t.key) play(listOf(t), 0, true)
        else {
            wave = true
            queue = queue.take(index + 1)
            player?.let { c -> if (c.mediaItemCount > c.currentMediaItemIndex + 1) c.removeMediaItems(c.currentMediaItemIndex + 1, c.mediaItemCount) }
            preload?.cancel(); extend?.cancel(); extend = null
            extendWave()
        }
    }

    fun playNext(t: Track) {
        val c = player ?: return
        if (current == null) { play(listOf(t), 0); return }
        preload?.cancel(); preload = null
        queue = queue.take(index + 1) + t + queue.drop(index + 1)
        if (c.mediaItemCount > c.currentMediaItemIndex + 1) c.removeMediaItems(c.currentMediaItemIndex + 1, c.mediaItemCount)
        preloadNext()
    }

    fun sleep(m: Int) {
        sleepMinutes = m
        sleeper?.cancel()
        if (m > 0) sleeper = scope.launch {
            delay(m * 60_000L)
            player?.pause(); sleepMinutes = 0
        }
    }
}
