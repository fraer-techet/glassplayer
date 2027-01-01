package com.p1dor.glass

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.*
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.downloader.*
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.*
import java.net.HttpURLConnection
import java.net.URL

private object Http : Downloader() {
    override fun execute(request: Request): Response {
        val c = URL(request.url()).openConnection() as HttpURLConnection
        try {
            c.requestMethod = request.httpMethod()
            c.connectTimeout = 15000; c.readTimeout = 15000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; rv:140.0) Gecko/20100101 Firefox/140.0")
            request.headers().forEach { (k, v) ->
                c.setRequestProperty(k, v.firstOrNull() ?: "")
                v.drop(1).forEach { c.addRequestProperty(k, it) }
            }
            request.dataToSend()?.let { c.doOutput = true; c.outputStream.use { o -> o.write(it) } }
            val code = c.responseCode
            val body = (if (code >= 400) c.errorStream else c.inputStream)?.bufferedReader()?.use { it.readText() } ?: ""
            val headers = c.headerFields.filterKeys { it != null }
            return Response(code, c.responseMessage ?: "", headers, body, c.url.toString())
        } finally { c.disconnect() }
    }
}

class Person(val name: String, val url: String, val avatar: String?, val followers: Long)
class SetItem(val name: String, val url: String, val art: String?, val count: Long)
class ArtistPage(val person: Person, val banner: String?, val about: String, val tracks: Feed, val sets: List<SetItem>)

enum class Mode(val title: String) { LIKES("Лайки"), TRACKS("Треки"), SEARCH("Поиск") }

/** Порция треков и способ догрузить следующую */
class Feed(val tracks: List<Track>, val more: (suspend () -> Feed)? = null)

object Sc {
    init { NewPipe.init(Http) }
    private val service get() = ServiceList.SoundCloud

    private fun convert(items: List<InfoItem>) = items.filterIsInstance<StreamInfoItem>().map {
        Track(
            it.name, it.uploaderName ?: "SoundCloud",
            it.thumbnails.lastOrNull()?.url, sc = it.url, artistUrl = it.uploaderUrl, durationMs = it.duration.coerceAtLeast(0) * 1000
        )
    }

    private fun feed(items: List<InfoItem>, next: Page?, load: (Page) -> Pair<List<InfoItem>, Page?>): Feed =
        Feed(convert(items), if (!Page.isValid(next)) null else suspend {
            withContext(Dispatchers.IO) { load(next!!).let { feed(it.first, it.second, load) } }
        })

    suspend fun load(input: String, mode: Mode): Feed = withContext(Dispatchers.IO) {
        val text = input.trim()
        val link = when {
            text.startsWith("http") -> text
            text.startsWith("soundcloud.com") -> "https://$text"
            else -> null
        }?.substringBefore('?')?.trimEnd('/')
        when {
            link != null && "/sets/" in link -> {
                val info = PlaylistInfo.getInfo(service, link)
                feed(info.relatedItems, info.nextPage) { p ->
                    PlaylistInfo.getMoreItems(service, link, p).let { it.items to it.nextPage }
                }
            }
            mode == Mode.SEARCH && link == null -> {
                val q = service.searchQHFactory.fromQuery(text, listOf("tracks"), "")
                val info = SearchInfo.getInfo(service, q)
                feed(info.relatedItems, info.nextPage) { p ->
                    SearchInfo.getMoreItems(service, q, p).let { it.items to it.nextPage }
                }
            }
            // ссылка на конкретный трек: soundcloud.com/ник/название
            link != null && link.substringAfter("soundcloud.com/").split('/').let {
                it.size == 2 && it[1] !in listOf("likes", "tracks")
            } -> {
                val s = StreamInfo.getInfo(service, link)
                Feed(listOf(Track(s.name, s.uploaderName, s.thumbnails.lastOrNull()?.url, sc = link, artistUrl = s.uploaderUrl, durationMs = s.duration * 1000)))
            }
            else -> {
                val profile = link?.removeSuffix("/likes")?.removeSuffix("/tracks")
                    ?: "https://soundcloud.com/${text.removePrefix("@")}"
                val wanted = if (mode == Mode.LIKES) "likes" else "tracks"
                val tab = ChannelInfo.getInfo(service, profile).tabs.firstOrNull { wanted in it.contentFilters }
                    ?: error("У профиля нет такой вкладки")
                val info = ChannelTabInfo.getInfo(service, tab)
                feed(info.relatedItems, info.nextPage) { p ->
                    ChannelTabInfo.getMoreItems(service, tab, p).let { it.items to it.nextPage }
                }
            }
        }
    }

    suspend fun people(text: String): List<Person> = withContext(Dispatchers.IO) {
        val q = service.searchQHFactory.fromQuery(text, listOf("users"), "")
        SearchInfo.getInfo(service, q).relatedItems.filterIsInstance<ChannelInfoItem>().map {
            Person(it.name, it.url, it.thumbnails.lastOrNull()?.url, it.subscriberCount)
        }
    }

    suspend fun artist(url: String): ArtistPage = withContext(Dispatchers.IO) {
        val info = ChannelInfo.getInfo(service, url)
        var tracks = Feed(emptyList())
        val sets = mutableListOf<SetItem>()
        info.tabs.forEach { tab ->
            if ("tracks" in tab.contentFilters) {
                val t = ChannelTabInfo.getInfo(service, tab)
                tracks = feed(t.relatedItems, t.nextPage) { p ->
                    ChannelTabInfo.getMoreItems(service, tab, p).let { it.items to it.nextPage }
                }
            } else if ("albums" in tab.contentFilters || "playlists" in tab.contentFilters) runCatching {
                ChannelTabInfo.getInfo(service, tab).relatedItems.filterIsInstance<PlaylistInfoItem>().forEach {
                    sets += SetItem(it.name, it.url, it.thumbnails.lastOrNull()?.url, it.streamCount)
                }
            }
        }
        ArtistPage(
            Person(info.name, url, info.avatars.lastOrNull()?.url, info.subscriberCount),
            info.banners.lastOrNull()?.url, info.description ?: "", tracks, sets.distinctBy { it.url }
        )
    }

    /** Похожие треки от самого SoundCloud */
    suspend fun related(url: String): List<Track> = withContext(Dispatchers.IO) {
        convert(StreamInfo.getInfo(service, url).relatedItems)
    }

    /** Прямая ссылка на аудио + признак HLS. Ссылки живут недолго, поэтому берём перед игрой. */
    suspend fun stream(url: String): Pair<String, Boolean> = withContext(Dispatchers.IO) {
        val streams = StreamInfo.getInfo(service, url).audioStreams.filter {
            it.isUrl && (it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP ||
                it.deliveryMethod == DeliveryMethod.HLS && it.format != MediaFormat.OPUS)
        }
        val best = streams.sortedWith(
            compareByDescending<AudioStream> { it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
                .thenByDescending { it.averageBitrate }
        ).firstOrNull() ?: error("Трек недоступен (Go+ или закрыт по региону)")
        best.content to (best.deliveryMethod == DeliveryMethod.HLS)
    }
}
