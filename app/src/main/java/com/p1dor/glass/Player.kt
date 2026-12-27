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
    val uri: Uri? = null, val sc: String? = null, val durationMs: Long = 0
)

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

/** Один пульт на файлы и SoundCloud: всё играет один ExoPlayer */
class Deck(ctx: Context) {
    var current by mutableStateOf<Track?>(null); private set
    var playing by mutableStateOf(false); private set
    var position by mutableLongStateOf(0L); private set
    var duration by mutableLongStateOf(0L); private set
    var status by mutableStateOf(""); private set

    private var player: MediaController? = null
    private var queue: List<Track> = emptyList()
    private var index = 0
    private var loading: Job? = null
    private var preload: Job? = null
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
                        index = i; current = t
                        if (t.sc != null) preloadNext()
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        status = "Не получилось воспроизвести. Нажми play ещё раз."
                    }
                })
            }
        }, ContextCompat.getMainExecutor(ctx))
    }

    fun tick() {
        val c = player ?: return
        if (loading?.isActive == true || current == null) return
        position = c.currentPosition
        duration = c.duration.takeIf { it > 0 } ?: current?.durationMs ?: 0
    }

    private fun item(i: Int, t: Track, uri: Uri, hls: Boolean) = MediaItem.Builder()
        .setMediaId(i.toString()).setUri(uri)
        .setMimeType(if (hls) MimeTypes.APPLICATION_M3U8 else null)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(t.title).setArtist(t.artist)
            .setArtworkUri(t.art?.let(Uri::parse)).build())
        .build()

    fun play(list: List<Track>, i: Int) {
        val c = player ?: return
        val t = list.getOrNull(i) ?: return
        loading?.cancel(); preload?.cancel()
        queue = list; index = i; current = t; status = ""
        position = 0; duration = t.durationMs
        if (t.sc == null) {
            c.setMediaItems(list.mapIndexed { n, x -> item(n, x, x.uri!!, false) }, i, 0)
            c.prepare(); c.play()
            return
        }
        c.pause(); c.clearMediaItems(); playing = false
        loading = scope.launch {
            try {
                val (url, hls) = Sc.stream(t.sc)
                c.setMediaItem(item(i, t, Uri.parse(url), hls))
                c.prepare(); c.play()
                loading = null
                playing = true
                preloadNext()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = e.message ?: "Ошибка SoundCloud"
            }
        }
    }

    /** Заранее кладём следующий трек в очередь: тогда он переключается сам и из шторки */
    private fun preloadNext() {
        val c = player ?: return
        val from = index
        if (preload?.isActive == true || c.mediaItemCount == 0 || c.hasNextMediaItem()) return
        val list = queue
        preload = scope.launch {
            // недоступные треки пропускаем, но не бесконечно
            for (n in from + 1..minOf(from + 5, list.lastIndex)) {
                val t = list[n]
                val link = t.sc ?: return@launch
                val found = try { Sc.stream(link) }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { continue }
                val ended = c.playbackState == Player.STATE_ENDED
                c.addMediaItem(item(n, t, Uri.parse(found.first), found.second))
                if (ended) { c.seekToNextMediaItem(); c.play() }
                return@launch
            }
        }
    }

    fun toggle() {
        val c = player ?: return
        when {
            c.playerError != null || c.mediaItemCount == 0 -> play(queue, index)
            c.isPlaying -> c.pause()
            else -> c.play()
        }
    }
    fun next() {
        val c = player ?: return
        if (loading?.isActive != true && c.hasNextMediaItem()) c.seekToNextMediaItem() else play(queue, index + 1)
    }
    fun prev() {
        val c = player ?: return
        if (c.currentPosition > 3000 || index == 0) c.seekTo(0) else play(queue, index - 1)
    }
    fun seek(ms: Long) { position = ms; player?.seekTo(ms) }
}
