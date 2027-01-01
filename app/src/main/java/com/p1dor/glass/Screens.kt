package com.p1dor.glass

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class Screen {
    var feed by mutableStateOf<List<Post>>(emptyList())
    var feedLoading by mutableStateOf(false)
    var waveLoading by mutableStateOf(false)
    var query by mutableStateOf("")
    var results by mutableStateOf(Feed(emptyList()))
    var searchStatus by mutableStateOf("")
    var people by mutableStateOf<List<Person>>(emptyList())
    var artistSearch by mutableStateOf(false)
    var feedReady = false
    var profile by mutableStateOf(Feed(emptyList()))
    var profileStatus by mutableStateOf("")
    var job: Job? = null
}

private val pad = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 210.dp)

@Composable
private fun PageTitle(text: String, back: (() -> Unit)? = null, action: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp)) {
        if (back != null) GlassButton(Icons.Rounded.ChevronLeft, 44.dp, "Назад", onClick = back)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f), color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.5).sp)
            action?.invoke()
        }
    }
}

@Composable
private fun Section(text: String) = Label(text, 22, weight = FontWeight.Bold, modifier = Modifier.padding(top = 22.dp, bottom = 10.dp))

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun TrackRow(t: Track, store: Store, deck: Deck, onClick: () -> Unit) {
    val active = deck.current?.key == t.key
    val menu = LocalMenu.current
    val ctx = LocalContext.current
    val nav = LocalNav.current
    Column {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = {
                menu.open(androidx.compose.ui.geometry.Offset(600f, 700f), trackEntries(t, store, deck, menu, nav) { share(ctx, t) })
            }).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(50.dp).clip(RoundedCornerShape(7.dp)), Alignment.Center) {
                Art(t.art, Modifier.fillMaxSize())
                if (active) Box(Modifier.fillMaxSize().background(Color.Black.copy(.5f)), Alignment.Center) {
                    Icon(Icons.Rounded.GraphicEq, "Играет", tint = Color.White)
                }
            }
            Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
                Label(t.title, 16, if (active) LocalAccent.current else Color.White, FontWeight.Medium)
                Label(t.artist, 14, Dim)
            }
            if (store.liked(t)) Icon(Icons.Rounded.Star, "В любимых", Modifier.size(14.dp), LocalAccent.current)
            TrackMenu(t, store, deck)
        }
        Box(Modifier.padding(start = 62.dp).fillMaxWidth().height(.5.dp).background(Color.White.copy(.13f)))
    }
}

@Composable
private fun Shelf(list: List<Track>, store: Store, deck: Deck, size: Dp = 156.dp) {
    val menu = LocalMenu.current
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(list) { i, t ->
            Column(Modifier.width(size).squish { deck.play(list, i) }) {
                Art(t.art, Modifier.size(size).clip(RoundedCornerShape(12.dp)))
                Label(t.title, 14, modifier = Modifier.padding(top = 6.dp))
                Label(t.artist, 14, Dim)
            }
        }
    }
}

/** Высокая карточка из подборки «Лучшее для тебя» */
@Composable
private fun PickCard(caption: String, title: String, art: String?, click: () -> Unit) {
    Column(Modifier.width(250.dp)) {
        Label(caption, 13, Dim)
        Box(Modifier.padding(top = 6.dp).size(250.dp, 320.dp).squish(click).clip(RoundedCornerShape(18.dp))) {
            Art(art, Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(110.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(.85f)))))
            Text(title, Modifier.align(Alignment.BottomStart).padding(16.dp), color = Color.White, fontSize = 20.sp,
                fontWeight = FontWeight.Bold, maxLines = 2)
        }
    }
}

private fun startWave(s: Screen, store: Store, deck: Deck, scope: kotlinx.coroutines.CoroutineScope, genre: String?) {
    if (s.waveLoading) return
    s.waveLoading = true
    scope.launch {
        try {
            val list = buildWave(store, genre)
            if (list.isNotEmpty()) deck.play(list, 0, true)
        } finally { s.waveLoading = false }
    }
}

@Composable
fun Home(s: Screen, store: Store, deck: Deck, settings: () -> Unit) {
    val scope = rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
        item { PageTitle("Главная") { GlassButton(Icons.Rounded.Person, 40.dp, "Настройки", tint = LocalAccent.current, onClick = settings) } }
        item {
            WaveHero(deck.wave && deck.playing, s.waveLoading,
                if (deck.wave) deck.current?.let { "${it.artist}: ${it.title}" } else null, store.learned.size
            ) { if (deck.wave) deck.toggle() else startWave(s, store, deck, scope, null) }
        }
        if (store.ready) {
            item { Section("Лучшее для тебя") }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (store.likes.isNotEmpty()) item { PickCard("Собрано для тебя", "Микс из любимого", store.likes.first().art) { deck.play(store.likes.shuffled(), 0) } }
                    items(store.history.distinctBy { it.artist }.take(5)) { t ->
                        PickCard("Потому что слушаешь", "Похожее на ${t.artist}", t.art) { deck.startStation(t) }
                    }
                }
            }
        } else {
            item { Section("С чего начать") }
            items(stations.chunked(2)) { pair ->
                Row(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(12.dp)) {
                    pair.forEach { (name, q, color) -> Tile(name, color, Modifier.weight(1f)) { startWave(s, store, deck, scope, q) } }
                }
            }
        }
        if (store.history.isNotEmpty()) {
            item { Section("Недавно прослушанные") }
            item { Shelf(store.history.take(20), store, deck) }
        }
    }
}

private val stations = listOf(
    Triple("Фонк", "phonk", Color(0xFF7B2FF7)), Triple("Рэп", "rap", Color(0xFFE8590C)),
    Triple("Электроника", "electronic", Color(0xFF0C8CE9)), Triple("Лоуфай", "lofi", Color(0xFF2B8A6E)),
    Triple("Рок", "rock", Color(0xFFC92A2A)), Triple("Поп", "pop", Color(0xFFD6336C))
)

@Composable
private fun Tile(name: String, color: Color, modifier: Modifier, click: () -> Unit) {
    Box(modifier.height(104.dp).squish(click).clip(RoundedCornerShape(16.dp))
        .background(Brush.linearGradient(listOf(color, color.copy(.45f))))) {
        Box(Modifier.align(Alignment.TopEnd).offset(18.dp, (-18).dp).size(78.dp).liquidGlass(39.dp, .4f))
        Label(name, 18, weight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomStart).padding(12.dp))
    }
}

@Composable
fun Radio(s: Screen, store: Store, deck: Deck) {
    val scope = rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
        item { PageTitle("Радио") }
        item {
            WaveHero(deck.wave && deck.playing, s.waveLoading,
                if (deck.wave) deck.current?.let { "${it.artist}: ${it.title}" } else null, store.learned.size
            ) { if (deck.wave) deck.toggle() else startWave(s, store, deck, scope, null) }
        }
        item { Box(Modifier.padding(top = 14.dp)) { Segmented(characters, store.character) { store.character = it; store.save() } } }
        item { Section("Станции") }
        items(stations.chunked(2)) { pair ->
            Row(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(12.dp)) {
                pair.forEach { (name, q, color) -> Tile(name, color, Modifier.weight(1f)) { startWave(s, store, deck, scope, q) } }
            }
        }
    }
}

@Composable
fun FeedScreen(s: Screen, store: Store, deck: Deck) {
    val scope = rememberCoroutineScope()
    fun load() {
        if (s.feedLoading) return
        s.feedLoading = true
        scope.launch { try { val ready = store.ready; s.feed = buildFeed(store); s.feedReady = ready } finally { s.feedLoading = false } }
    }
    LaunchedEffect(store.ready) { if (s.feed.isEmpty() || s.feedReady != store.ready) load() }
    val tracks = s.feed.map { it.track }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
        item { PageTitle("Новое") { GlassButton(Icons.Rounded.Refresh, 40.dp, "Обновить") { load() } } }
        if (s.feedLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth(), LocalAccentColor(), Color.White.copy(.15f)) }
        if (!store.ready) item {
            Column(Modifier.fillMaxWidth().padding(bottom = 18.dp).frost(24.dp).padding(20.dp)) {
                Label("Рекомендации пока учатся", 20, weight = FontWeight.Bold)
                Text("Дослушай ещё ${store.left} треков из поиска или станций. Подписки на артистов появятся здесь сразу.", color = Dim)
            }
        }
        if (store.ready && !s.feedLoading && s.feed.isEmpty()) item { Text("Не загрузилось. Проверь интернет и нажми обновить.", color = Dim) }
        itemsIndexed(s.feed.take(6)) { i, post ->
            val t = post.track
            Column(Modifier.fillMaxWidth().padding(bottom = 22.dp)) {
                Label(post.reason, 12, Dim, FontWeight.Bold)
                Label(t.title, 20)
                Label(t.artist, 20, Dim)
                Box(Modifier.padding(top = 8.dp).fillMaxWidth().aspectRatio(1.35f).clip(RoundedCornerShape(16.dp)).clickable { deck.play(tracks, i) }) {
                    Art(t.art, Modifier.fillMaxSize())
                    Box(Modifier.align(Alignment.BottomEnd).padding(12.dp)) { TrackMenu(t, store, deck, glass = true) }
                }
            }
        }
        if (s.feed.size > 6) item { Section("Ещё для тебя") }
        itemsIndexed(s.feed.drop(6)) { i, post -> TrackRow(post.track, store, deck) { deck.play(tracks, i + 6) } }
    }
}

@Composable
private fun LocalAccentColor() = LocalAccent.current

@Composable
private fun Field(value: String, hint: String, change: (String) -> Unit, go: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(50.dp).liquidGlass(25.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Search, null, tint = Dim)
        Box(Modifier.padding(start = 10.dp).weight(1f)) {
            if (value.isEmpty()) Label(hint, color = Dim)
            BasicTextField(value, change, Modifier.fillMaxWidth(), singleLine = true,
                textStyle = TextStyle(Color.White, 16.sp), cursorBrush = SolidColor(LocalAccent.current),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { go() }))
        }
        if (value.isNotEmpty()) Icon(Icons.Rounded.Cancel, "Очистить", Modifier.clickable { change("") }, Dim)
    }
}

@Composable
fun SearchScreen(s: Screen, store: Store, deck: Deck) {
    val scope = rememberCoroutineScope()
    val nav = LocalNav.current
    fun run(more: Boolean = false) {
        if (s.query.isBlank()) return
        val next = if (more) s.results.more ?: return else null
        s.job?.cancel()
        if (!more) { s.results = Feed(emptyList()); s.people = emptyList() }
        s.searchStatus = "Загружаю…"
        s.job = scope.launch {
            try {
                if (s.artistSearch) {
                    s.people = Sc.people(s.query)
                    s.searchStatus = if (s.people.isEmpty()) "Никого не нашлось" else ""
                } else {
                    val page = next?.invoke() ?: Sc.load(s.query, Mode.SEARCH)
                    s.results = Feed(s.results.tracks + page.tracks, page.more)
                    s.searchStatus = if (s.results.tracks.isEmpty()) "Ничего не нашлось" else ""
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { s.searchStatus = "Не загрузилось: ${e.message}" }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
        item { PageTitle("Поиск") }
        item { Field(s.query, "Артисты, треки, ссылки", { s.query = it; if (it.isEmpty()) { s.results = Feed(emptyList()); s.people = emptyList() } }) { run() } }
        item { Box(Modifier.padding(vertical = 12.dp)) { Segmented(listOf("Треки", "Артисты"), if (s.artistSearch) 1 else 0) { s.artistSearch = it == 1; run() } } }
        if (s.searchStatus.isNotEmpty()) item { Text(s.searchStatus, color = Dim, modifier = Modifier.padding(8.dp)) }
        if (s.results.tracks.isEmpty() && s.people.isEmpty()) items(stations.chunked(2)) { pair ->
            Row(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(12.dp)) {
                pair.forEach { (name, q, color) -> Tile(name, color, Modifier.weight(1f)) { s.query = q; s.artistSearch = false; run() } }
            }
        }
        if (s.artistSearch) items(s.people) { p -> PersonRow(p.name, "${count(p.followers)} подписчиков", p.avatar) { nav("artist:" + p.url) } }
        else {
            itemsIndexed(s.results.tracks) { i, t -> TrackRow(t, store, deck) { deck.play(s.results.tracks, i) } }
            if (s.results.more != null) item { More { run(true) } }
        }
    }
}

@Composable
private fun More(click: () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(CircleShape).clickable(onClick = click).padding(16.dp), Alignment.Center) {
        Label("Показать ещё", 16, LocalAccent.current, FontWeight.SemiBold)
    }
}

@Composable
private fun NavRow(icon: ImageVector, name: String, click: () -> Unit) {
    Column(Modifier.clickable(onClick = click)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(26.dp), LocalAccent.current)
            Label(name, 20, modifier = Modifier.padding(start = 14.dp).weight(1f))
            Icon(Icons.Rounded.ChevronRight, null, tint = Dim)
        }
        Box(Modifier.padding(start = 40.dp).fillMaxWidth().height(.5.dp).background(Color.White.copy(.13f)))
    }
}

@Composable
fun Library(s: Screen, store: Store, deck: Deck, open: (String) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
        item { PageTitle("Медиатека") }
        item { NavRow(Icons.Rounded.QueueMusic, "Плейлисты") { open("playlists") } }
        item { NavRow(Icons.Rounded.Star, "Любимые") { open("likes") } }
        item { NavRow(Icons.Rounded.Cloud, "SoundCloud") { open("sc") } }
        item { NavRow(Icons.Rounded.Repeat, "Репосты") { open("reposts") } }
        item { NavRow(Icons.Rounded.People, "Артисты") { open("artists") } }
        item { NavRow(Icons.Rounded.History, "История") { open("history") } }
        item { NavRow(Icons.Rounded.BarChart, "Итоги") { open("stats") } }
        val recent = store.likes.take(20)
        if (recent.isNotEmpty()) item { Section("Недавно добавленные") }
        items(recent.chunked(2)) { pair ->
            Row(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy(14.dp)) {
                pair.forEach { t ->
                    Column(Modifier.weight(1f).squish { deck.play(recent, recent.indexOf(t)) }) {
                        Art(t.art, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp)))
                        Label(t.title, 14, modifier = Modifier.padding(top = 6.dp))
                        Label(t.artist, 14, Dim)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** Страница внутри медиатеки: шапка как у альбома, «Слушать» и «Перемешать», список */
@Composable
fun Collection(page: String, s: Screen, store: Store, deck: Deck, back: () -> Unit, open: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    fun loadProfile() {
        if (store.nick.isBlank()) { s.profileStatus = "Впиши ник SoundCloud в настройках."; return }
        s.profileStatus = "Загружаю…"
        scope.launch {
            try {
                s.profile = Sc.load(store.nick, Mode.LIKES)
                s.profileStatus = if (s.profile.tracks.isEmpty()) "Лайков не видно. Они открыты?" else ""
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { s.profileStatus = "Не загрузилось: ${e.message}" }
        }
    }
    fun more() {
        val next = s.profile.more ?: return
        scope.launch {
            try { val p = next(); s.profile = Feed(s.profile.tracks + p.tracks, p.more) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { s.profileStatus = "Не догрузилось: ${e.message}" }
        }
    }
    LaunchedEffect(page) { if (page == "sc" && s.profile.tracks.isEmpty()) loadProfile() }
    val playlist = if (page.startsWith("pl:")) page.removePrefix("pl:") else null
    val title = playlist ?: when (page) {
        "likes" -> "Любимые"; "sc" -> "SoundCloud"; "reposts" -> "Репосты"; "artists" -> "Артисты"
        "history" -> "История"; "stats" -> "Итоги"; else -> "Плейлисты"
    }
    val list = if (playlist != null) store.playlists[playlist].orEmpty() else when (page) {
        "likes" -> store.likes; "sc" -> s.profile.tracks; "reposts" -> store.reposts
        "history" -> store.history; else -> emptyList()
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
        item {
            PageTitle(title, back) {
                if (playlist != null) MenuButton(glass = true) {
                    listOf(Entry(Icons.Rounded.Delete, "Удалить плейлист", true) { store.removePlaylist(playlist); back() })
                }
            }
        }
        if (page == "stats") item { Stats(store) }
        if (page == "artists") {
            if (store.follows.isEmpty()) item { Text("Подпишись на артиста в его профиле.", color = Dim) }
            items(store.follows.toList()) { url ->
                val info = store.artists[url]
                PersonRow(info?.first ?: url.substringAfterLast('/'), "Открыть профиль", info?.second?.ifEmpty { null }) { open("artist:$url") }
            }
        }
        if (page == "playlists") {
            if (store.playlists.isEmpty()) item { Text("Нажми ⋯ у любого трека и выбери «Добавить в плейлист».", color = Dim) }
            items(store.playlists.keys.toList()) { name -> NavRow(Icons.Rounded.QueueMusic, name) { open("pl:$name") } }
        }
        if (list.isNotEmpty()) {
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Art(list.first().art, Modifier.size(230.dp).shadow(28.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)))
                    Label("Треков: ${list.size}", 13, Dim, modifier = Modifier.padding(10.dp))
                    Row(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(12.dp)) {
                        GlassPill(Icons.Rounded.PlayArrow, "Слушать", Modifier.weight(1f)) { deck.play(list, 0) }
                        GlassPill(Icons.Rounded.Shuffle, "Перемешать", Modifier.weight(1f)) { deck.play(list.shuffled(), 0) }
                    }
                }
            }
        } else if (page != "stats" && page != "playlists" && page != "artists") item {
            Text(if (page == "sc") s.profileStatus else "Пока пусто", color = Dim, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(32.dp))
        }
        itemsIndexed(list) { i, t -> TrackRow(t, store, deck) { deck.play(list, i) } }
        if (page == "sc" && s.profile.more != null) item { More { more() } }
    }
}

@Composable
private fun WaveHero(active: Boolean, loading: Boolean, now: String?, learned: Int, click: () -> Unit) {
    val locked = learned < LEARN && !active && now == null
    val time = LocalTime.current
    val energy by animateFloatAsState(if (active) 1f else .42f, tween(900), label = "energy")
    val accent = LocalAccent.current
    Box(Modifier.fillMaxWidth().height(250.dp).squish(click).clip(RoundedCornerShape(24.dp))
        .background(Brush.linearGradient(listOf(accent.copy(.75f), Color(0xFF5E1AA8).copy(.6f), Color(0xFF101014))))) {
        Canvas(Modifier.fillMaxSize()) {
            val t = time.value
            val mid = size.height * .45f
            repeat(28) { n ->
                val k = n / 27f
                val path = Path()
                var x = 0f
                while (x <= size.width + 16f) {
                    val u = x / size.width
                    val y = mid + kotlin.math.sin(u * 3.14159f).coerceAtLeast(0f) * energy * size.height * .27f *
                        (kotlin.math.sin(u * 7f + t * 1.3f + k * 2.6f) * .7f + kotlin.math.sin(u * 13f - t * 2.1f + k * 5f) * .3f) +
                        (k - .5f) * size.height * .22f * kotlin.math.sin(u * 4f + t * .7f)
                    if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                    x += 16f
                }
                val glow = 1f - kotlin.math.abs(k - .5f) * 2f
                drawPath(path, Color.White.copy(.08f + glow * .35f), style = androidx.compose.ui.graphics.drawscope.Stroke((.6f + glow).dp.toPx()))
            }
        }
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("Моя волна", 24, weight = FontWeight.Bold)
                Label(now ?: if (locked) "Учусь: дослушай ещё ${LEARN - learned} треков" else "Подстраивается под твой вкус", 13, Color.White.copy(.7f))
                if (locked) Box(Modifier.padding(top = 8.dp, end = 16.dp).fillMaxWidth().height(5.dp).clip(CircleShape).background(Color.White.copy(.22f))) {
                    Box(Modifier.fillMaxWidth(learned / LEARN.toFloat()).fillMaxHeight().background(Color.White))
                }
            }
            Box(Modifier.size(56.dp).liquidGlass(28.dp, .5f), Alignment.Center) {
                if (loading) CircularProgressIndicator(Modifier.size(26.dp), Color.White)
                else Icon(if (locked) Icons.Rounded.Lock else if (active) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Моя волна", Modifier.size(34.dp), Color.White)
            }
        }
    }
}

@Composable
private fun Stats(store: Store) {
    Column(Modifier.fillMaxWidth().frost(24.dp).padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("${store.totalMs / 60000}", color = LocalAccent.current, fontSize = 72.sp, fontWeight = FontWeight.Black)
        Label("минут музыки", 15, Dim)
        val top = store.plays.entries.sortedByDescending { it.value }.take(5)
        if (top.isNotEmpty()) Label("Чаще всего слушаешь", 20, weight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
        top.forEach { (artist, n) ->
            Column {
                Label("$artist: $n", 15, weight = FontWeight.SemiBold)
                Box(Modifier.padding(top = 4.dp).fillMaxWidth(n.toFloat() / top.first().value).height(6.dp).clip(CircleShape).background(LocalAccent.current))
            }
        }
    }
}

fun Modifier.frost(radius: Dp) = clip(RoundedCornerShape(radius)).background(Color.White.copy(.09f))
    .border(.8.dp, Brush.linearGradient(listOf(Color.White.copy(.28f), Color.Transparent, Color.White.copy(.1f))), RoundedCornerShape(radius))

@Composable
private fun Setting(name: String, value: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit, done: () -> Unit) {
    Label(name, 16)
    val span = range.endInclusive - range.start
    GlassSlider((value - range.start) / span, { change(range.start + it * span) }, done)
}

@Composable
private fun Toggle(name: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(name, 16, modifier = Modifier.weight(1f))
        GlassSwitch(value, change)
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Label(title, 13, Dim, FontWeight.SemiBold, Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp))
    Column(Modifier.fillMaxWidth().frost(24.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@Composable
fun Settings(s: Screen, store: Store, deck: Deck, back: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
        item { PageTitle("Настройки", back) }
        item {
            Column {
                Group("SOUNDCLOUD") {
                    Field(store.nick, "Твой ник из адреса профиля", { store.nick = it; s.profile = Feed(emptyList()); store.save() }) {}
                }
            }
        }
        item {
            Column {
                Group("ЖИДКОЕ СТЕКЛО") {
                    Setting("Матовость", store.blur, 2f..40f, { store.blur = it }) { store.save() }
                    Setting("Преломление", store.refraction, 0f..2.5f, { store.refraction = it }) { store.save() }
                    Setting("Белизна", store.tint, 0f..0.25f, { store.tint = it }) { store.save() }
                }
            }
        }
        item {
            Column {
                Group("ОФОРМЛЕНИЕ") {
                    Segmented(backgrounds, store.background) { store.background = it; store.save() }
                    Toggle("Красный акцент", store.redAccent) { store.redAccent = it; store.save() }
                    Toggle("Цветные обложки", store.colorArt) { store.colorArt = it; store.save() }
                    Toggle("Живой фон", store.animate) { store.animate = it; store.save() }
                    Toggle("Биты в плеере", store.beat) { store.beat = it; store.save() }
                    Setting("Задержка битов: ${store.beatDelay.toInt()} мс", store.beatDelay, 0f..500f, { store.beatDelay = it; Beat.delayMs = it.toLong() }) { store.save() }
                }
            }
        }
        item {
            Column {
                Group("ЗВУК") {
                    Setting("Скорость: ${"%.2f".format(store.speed)}×", store.speed, 0.5f..1.5f, { store.speed = it; deck.applySpeed() }) { store.save() }
                }
            }
        }
        item {
            Column {
                Group("ДАННЫЕ") {
                    GlassPill(Icons.Rounded.Delete, "Очистить историю", Modifier.fillMaxWidth()) { store.clearHistory() }
                    GlassPill(Icons.Rounded.Restore, "Вернуть скрытые (${store.dislikes.size})", Modifier.fillMaxWidth()) { store.clearDislikes() }
                }
            }
        }
    }
}
