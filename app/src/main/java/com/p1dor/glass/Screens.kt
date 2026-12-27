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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Состояние сети живёт здесь, чтобы не пропадать при переключении вкладок */
class Screen {
    var feed by mutableStateOf<List<Post>>(emptyList())
    var feedLoading by mutableStateOf(false)
    var waveLoading by mutableStateOf(false)
    var genre by mutableIntStateOf(0)
    var query by mutableStateOf("")
    var results by mutableStateOf(Feed(emptyList()))
    var searchStatus by mutableStateOf("")
    var mode by mutableStateOf(Mode.SEARCH)
    var library by mutableIntStateOf(0)
    var playlist by mutableStateOf<String?>(null)
    var local by mutableStateOf<List<Track>>(emptyList())
    var profile by mutableStateOf(Feed(emptyList()))
    var profileStatus by mutableStateOf("")
    var job: Job? = null
}

private val pad = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 200.dp)

@Composable
private fun Title(text: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp)
        action?.invoke()
    }
}

private val genres = listOf("Мой вкус" to null, "Фонк" to "phonk", "Рэп" to "rap", "Электроника" to "electronic",
    "Лоуфай" to "lofi", "Рок" to "rock", "Поп" to "pop")

@Composable
fun Home(s: Screen, store: Store, deck: Deck, settings: () -> Unit) {
    val scope = rememberCoroutineScope()
    fun start() {
        if (s.waveLoading) return
        s.waveLoading = true
        scope.launch {
            try {
                val list = buildWave(store, genres[s.genre].second)
                if (list.isNotEmpty()) deck.play(list, 0, true)
            } finally { s.waveLoading = false }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Title("Glass") { GlassButton(Icons.Rounded.Settings, 48.dp, "Настройки", onClick = settings) } }
        item {
            WaveHero(deck.wave && deck.playing, s.waveLoading,
                if (deck.wave) deck.current?.let { "${it.artist}: ${it.title}" } else null
            ) { if (deck.wave) deck.toggle() else start() }
        }
        item { Chips(genres.map { it.first }, s.genre) { s.genre = it; start() } }
        item { Chips(characters, store.character) { store.character = it; store.save() } }
        if (store.history.isNotEmpty()) {
            item { Label("Недавно слушал", 20, weight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp)) }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(store.history.take(20)) { i, t ->
                        Column(Modifier.width(132.dp).squish { deck.play(store.history, i) }) {
                            Art(t.art, Modifier.size(132.dp).clip(RoundedCornerShape(26.dp)))
                            Label(t.title, 14, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                            Label(t.artist, 12, Dim)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FeedScreen(s: Screen, store: Store, deck: Deck) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    fun load() {
        if (s.feedLoading) return
        s.feedLoading = true
        scope.launch { try { s.feed = buildFeed(store) } finally { s.feedLoading = false } }
    }
    LaunchedEffect(Unit) { if (s.feed.isEmpty()) load() }
    val tracks = s.feed.map { it.track }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Title("Лента") { GlassButton(Icons.Rounded.Refresh, 48.dp, "Обновить") { load() } } }
        if (s.feedLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth(), Color.White, Color.White.copy(.15f)) }
        if (!s.feedLoading && s.feed.isEmpty()) item { Text("Лента не загрузилась. Проверь интернет и нажми «Обновить».", color = Dim) }
        itemsIndexed(s.feed) { i, post ->
            val t = post.track
            Column(Modifier.fillMaxWidth().frost(32.dp).padding(14.dp)) {
                Label(post.reason, 13, Dim)
                Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(t.artist, 17, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    t.artistUrl?.let { url ->
                        val on = url in store.follows
                        Icon(if (on) Icons.Rounded.HowToReg else Icons.Rounded.PersonAdd, if (on) "Отписаться" else "Подписаться",
                            Modifier.clip(CircleShape).clickable { store.toggleFollow(url) }.padding(6.dp), Color.White)
                    }
                }
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp)).clickable { deck.play(tracks, i) }, Alignment.Center) {
                    Art(t.art, Modifier.fillMaxSize())
                    Box(Modifier.size(68.dp).clip(CircleShape).background(Color.Black.copy(.45f)), Alignment.Center) {
                        Icon(if (deck.current?.key == t.key && deck.playing) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow, "Играть", Modifier.size(36.dp), Color.White)
                    }
                }
                Label(t.title, 16, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceAround) {
                    Action(if (store.liked(t)) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Лайк", store.liked(t)) { store.toggleLike(t) }
                    Action(Icons.Rounded.Repeat, "Репост", store.reposted(t)) { store.toggleRepost(t) }
                    Action(Icons.Rounded.Share, "Отправить", false) { share(ctx, t) }
                }
            }
        }
    }
}

@Composable
fun Action(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, on: Boolean, click: () -> Unit) {
    Row(Modifier.clip(CircleShape).background(Color.White.copy(if (on) .9f else 0f)).clickable(onClick = click)
        .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), if (on) Color.Black else Color.White)
        Spacer(Modifier.width(6.dp))
        Label(name, 13, if (on) Color.Black else Color.White, FontWeight.SemiBold)
    }
}

@Composable
private fun Field(value: String, hint: String, change: (String) -> Unit, go: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(54.dp).liquidGlass(27.dp).padding(horizontal = 22.dp), Alignment.CenterStart) {
        if (value.isEmpty()) Label(hint, color = Dim)
        BasicTextField(value, change, Modifier.fillMaxWidth(), singleLine = true,
            textStyle = TextStyle(Color.White, 16.sp), cursorBrush = SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { go() }))
    }
}

@Composable
fun SearchScreen(s: Screen, store: Store, deck: Deck) {
    val scope = rememberCoroutineScope()
    fun run(more: Boolean = false) {
        if (s.query.isBlank()) return
        val next = if (more) s.results.more ?: return else null
        s.job?.cancel()
        if (!more) s.results = Feed(emptyList())
        s.searchStatus = "Загружаю…"
        s.job = scope.launch {
            try {
                val page = next?.invoke() ?: Sc.load(s.query, s.mode)
                s.results = Feed(s.results.tracks + page.tracks, page.more)
                s.searchStatus = if (s.results.tracks.isEmpty()) "Ничего не нашлось" else ""
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { s.searchStatus = "Не загрузилось: ${e.message}" }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
        item { Title("Поиск") }
        item { Field(s.query, "Трек, артист или ссылка", { s.query = it }) { run() } }
        item { Box(Modifier.padding(vertical = 10.dp)) { Chips(listOf("Треки", "Треки профиля"), if (s.mode == Mode.SEARCH) 0 else 1) { s.mode = if (it == 0) Mode.SEARCH else Mode.TRACKS; run() } } }
        if (s.searchStatus.isNotEmpty()) item { Text(s.searchStatus, color = Dim, modifier = Modifier.padding(12.dp)) }
        itemsIndexed(s.results.tracks) { i, t -> TrackRow(t, store, deck) { deck.play(s.results.tracks, i) } }
        if (s.results.more != null) item { More { run(true) } }
    }
}

@Composable
private fun More(click: () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(CircleShape).clickable(onClick = click).padding(16.dp), Alignment.Center) {
        Label("Показать ещё", weight = FontWeight.SemiBold)
    }
}

@Composable
fun Library(s: Screen, store: Store, deck: Deck) {
    val scope = rememberCoroutineScope()
    fun loadProfile() {
        if (store.nick.isBlank()) { s.profileStatus = "Впиши свой ник SoundCloud в настройках."; return }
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
            try { val page = next(); s.profile = Feed(s.profile.tracks + page.tracks, page.more) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { s.profileStatus = "Не догрузилось: ${e.message}" }
        }
    }
    LaunchedEffect(s.library) { if (s.library == 1 && s.profile.tracks.isEmpty()) loadProfile() }
    val list = when (s.library) {
        0 -> store.likes; 1 -> s.profile.tracks; 2 -> store.reposts; 3 -> s.local; 4 -> store.history
        5 -> store.playlists[s.playlist].orEmpty(); else -> emptyList()
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad) {
        item { Title("Коллекция") { if (list.isNotEmpty()) GlassButton(Icons.Rounded.Shuffle, 48.dp, "Перемешать") { deck.play(list.shuffled(), 0) } } }
        item { Box(Modifier.padding(bottom = 10.dp)) { Chips(listOf("Лайки", "SoundCloud", "Репосты", "На телефоне", "История", "Плейлисты", "Итоги"), s.library) { s.library = it; s.playlist = null } } }
        if (s.library == 5) {
            item { Chips(store.playlists.keys.toList(), store.playlists.keys.indexOf(s.playlist)) { s.playlist = store.playlists.keys.toList()[it] } }
            if (store.playlists.isEmpty()) item { Text("Создай плейлист в плеере: кнопка «Ещё».", color = Dim, modifier = Modifier.padding(16.dp)) }
            s.playlist?.let { name ->
                item { Box(Modifier.padding(vertical = 8.dp)) { Action(Icons.Rounded.Delete, "Удалить плейлист", false) { store.removePlaylist(name); s.playlist = null } } }
            }
        }
        if (s.library == 6) item { Stats(store) }
        if (s.library == 1 && s.profileStatus.isNotEmpty()) item { Text(s.profileStatus, color = Dim, modifier = Modifier.padding(12.dp)) }
        if (list.isEmpty() && s.library !in listOf(1, 5, 6)) item {
            Text(if (s.library == 3) "Музыки на телефоне не видно. Проверь доступ в настройках Android." else "Пока пусто. Жми сердечко или репост на треках.",
                color = Dim, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(32.dp))
        }
        itemsIndexed(list) { i, t -> TrackRow(t, store, deck) { deck.play(list, i) } }
        if (s.library == 1 && s.profile.more != null) item { More { more() } }
    }
}

@Composable
private fun Setting(name: String, value: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit, done: () -> Unit) {
    Label(name, 15, weight = FontWeight.SemiBold)
    Slider(value, change, valueRange = range, onValueChangeFinished = done,
        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(.2f)))
}

@Composable
private fun Toggle(name: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Label(name, 15, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Switch(value, change, colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = Color.White))
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().frost(30.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label(title, 20, weight = FontWeight.Black)
        content()
    }
}

@Composable
fun Settings(s: Screen, store: Store, deck: Deck, back: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Title("Настройки") { GlassButton(Icons.Rounded.Close, 48.dp, "Закрыть", onClick = back) } }
        item {
            Group("SoundCloud") {
                Field(store.nick, "Твой ник из адреса профиля", { store.nick = it; s.profile = Feed(emptyList()); store.save() }) {}
                Label("Читаются только открытые лайки", 12, Dim)
            }
        }
        item {
            Group("Стекло") {
                Setting("Матовость", store.blur, 2f..40f, { store.blur = it }) { store.save() }
                Setting("Преломление", store.refraction, 0f..2.5f, { store.refraction = it }) { store.save() }
                Setting("Белизна", store.tint, 0f..0.25f, { store.tint = it }) { store.save() }
            }
        }
        item {
            Group("Вид") {
                Chips(backgrounds, store.background) { store.background = it; store.save() }
                Toggle("Живой фон", store.animate) { store.animate = it; store.save() }
                Toggle("Цветные обложки", store.colorArt) { store.colorArt = it; store.save() }
                Toggle("Биты в плеере", store.beat) { store.beat = it; store.save() }
            }
        }
        item {
            Group("Звук") {
                Setting("Скорость: ${"%.2f".format(store.speed)}×", store.speed, 0.5f..1.5f, { store.speed = it; deck.applySpeed() }) { store.save() }
            }
        }
        item {
            Group("Данные") {
                Action(Icons.Rounded.Delete, "Очистить историю", false) { store.clearHistory() }
                Action(Icons.Rounded.Restore, "Вернуть скрытые треки (${store.dislikes.size})", false) { store.clearDislikes() }
            }
        }
    }
}

/** Волна: пучок тонких нитей, которые скручиваются и разгоняются, когда играет музыка */
@Composable
private fun WaveHero(active: Boolean, loading: Boolean, now: String?, click: () -> Unit) {
    val time = LocalTime.current
    val energy by animateFloatAsState(if (active) 1f else .42f, tween(900), label = "energy")
    Box(Modifier.fillMaxWidth().height(330.dp).clip(RoundedCornerShape(36.dp)).clickable(onClick = click), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val t = time.value
            val mid = size.height / 2
            repeat(34) { n ->
                val k = n / 33f
                val path = Path()
                var x = 0f
                while (x <= size.width + 16f) {
                    val u = x / size.width
                    val envelope = kotlin.math.sin(u * 3.14159f).coerceAtLeast(0f)
                    val y = mid + envelope * energy * size.height * .27f * (
                        kotlin.math.sin(u * 7f + t * 1.3f + k * 2.6f) * .7f +
                        kotlin.math.sin(u * 13f - t * 2.1f + k * 5f) * .3f * energy) +
                        (k - .5f) * size.height * .22f * kotlin.math.sin(u * 4f + t * .7f)
                    if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                    x += 16f
                }
                val glow = 1f - kotlin.math.abs(k - .5f) * 2f
                drawPath(path, Color.White.copy(.07f + glow * .38f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke((.6f + glow).dp.toPx()))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(92.dp).liquidGlass(46.dp, .5f), Alignment.Center) {
                if (loading) CircularProgressIndicator(color = Color.White)
                else Icon(if (active) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Моя волна", Modifier.size(52.dp), Color.White)
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Label("Моя волна", 30, weight = FontWeight.Black)
            Label(now ?: "Подстраивается под то, что ты слушаешь", 13, Dim)
        }
    }
}

@Composable
private fun Stats(store: Store) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).frost(32.dp).padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("${store.totalMs / 60000}", color = Color.White, fontSize = 72.sp, fontWeight = FontWeight.Black)
        Label("минут музыки с этой версии", 15, Dim)
        val top = store.plays.entries.sortedByDescending { it.value }.take(5)
        if (top.isNotEmpty()) Label("Чаще всего слушаешь", 20, weight = FontWeight.Black, modifier = Modifier.padding(top = 12.dp))
        top.forEach { (artist, n) ->
            Column {
                Label("$artist: $n", 15, weight = FontWeight.SemiBold)
                Box(Modifier.padding(top = 4.dp).fillMaxWidth(n.toFloat() / top.first().value).height(6.dp).clip(CircleShape).background(Color.White))
            }
        }
    }
}
