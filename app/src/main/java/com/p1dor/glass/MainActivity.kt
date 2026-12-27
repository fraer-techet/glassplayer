package com.p1dor.glass

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.LruCache
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.SystemBarStyle
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.rememberGraphicsLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent { App() }
    }
}

private val Dim = Color.White.copy(.55f)
private val gray = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
private val artCache = LruCache<String, ImageBitmap>(60)

@Composable
fun Art(src: String?, modifier: Modifier) {
    val ctx = LocalContext.current
    val bmp by produceState(src?.let { artCache.get(it) }, src) {
        value = src?.let { artCache.get(it) }
        if (value == null && src != null) value = withContext(Dispatchers.IO) {
            runCatching {
                val stream = if (src.startsWith("http")) URL(src).openStream()
                else ctx.contentResolver.openInputStream(Uri.parse(src))
                val b: Bitmap? = stream?.use { BitmapFactory.decodeStream(it) }
                b?.asImageBitmap()?.also { artCache.put(src, it) }
            }.getOrNull()
        }
    }
    val b = bmp
    if (b != null) Image(b, null, modifier, contentScale = ContentScale.Crop, colorFilter = gray)
    else Box(modifier.background(Brush.linearGradient(listOf(Color(0xFF555555), Color(0xFF151515)))), Alignment.Center) {
        Icon(Icons.Rounded.MusicNote, null, tint = Dim)
    }
}

@Composable
private fun Label(text: String, size: Int = 16, color: Color = Color.White, weight: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier) =
    Text(text, modifier, color = color, fontSize = size.sp, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
private fun GlassButton(icon: ImageVector, size: Dp, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(size).liquidGlass(size / 2, blur = 8f).clip(CircleShape).clickable(onClick = onClick),
        Alignment.Center
    ) { Icon(icon, description, Modifier.size(size * .5f), tint = Color.White) }
}

@Composable
private fun TrackRow(t: Track, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(Color.White.copy(if (active) .18f else 0f))
            .clickable(onClick = onClick).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Art(t.art, Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)))
        Column(Modifier.padding(start = 14.dp).weight(1f)) {
            Label(t.title, 16, weight = FontWeight.SemiBold)
            Label(t.artist, 13, Dim)
        }
        if (active) Icon(Icons.Rounded.GraphicEq, "Играет", tint = Color.White)
    }
}

@Composable
fun App() {
    val ctx = LocalContext.current
    val deck = remember { Deck(ctx) }
    val prefs = remember { ctx.getSharedPreferences("glass", Context.MODE_PRIVATE) }
    val clock = rememberClock()
    var tab by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf(false) }
    var local by remember { mutableStateOf<List<Track>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var link by remember { mutableStateOf(prefs.getString("sc", "") ?: "") }
    var granted by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(Mode.LIKES) }
    var feed by remember { mutableStateOf(Feed(emptyList())) }
    var scStatus by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var request by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun loadSc() {
        if (link.isBlank()) return
        prefs.edit().putString("sc", link).apply()
        request?.cancel()
        feed = Feed(emptyList()); scStatus = "Загружаю…"
        request = scope.launch {
            try {
                feed = Sc.load(link, mode)
                scStatus = if (feed.tracks.isEmpty()) "Пусто. Проверь ник и открыты ли лайки." else ""
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                scStatus = "Не загрузилось: ${e.message}"
            }
        }
    }
    fun more() {
        val next = feed.more ?: return
        if (request?.isActive == true) return
        request = scope.launch {
            try {
                val page = next()
                feed = Feed(feed.tracks + page.tracks, page.more); scStatus = ""
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                scStatus = "Не догрузилось: ${e.message}"
            }
        }
    }

    val perms = if (Build.VERSION.SDK_INT >= 33)
        arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
    else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = it[perms[0]] == true
    }
    LaunchedEffect(Unit) { ask.launch(perms); loadSc() }
    LaunchedEffect(granted) { if (granted) local = withContext(Dispatchers.IO) { loadLocal(ctx) } }
    LaunchedEffect(Unit) { while (true) { deck.tick(); delay(250) } }

    val bgLayer = rememberGraphicsLayer()
    val sceneLayer = rememberGraphicsLayer()

    CompositionLocalProvider(LocalTime provides clock) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            // Сцена = фон + списки. Нижние панели преломляют её целиком.
            Box(Modifier.fillMaxSize().backdropSource(sceneLayer)) {
                FluidBackground(Modifier.fillMaxSize().backdropSource(bgLayer))
                CompositionLocalProvider(LocalBackdrop provides bgLayer) {
                    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
                        Text(if (tab == 0) "Моя музыка" else "SoundCloud", color = Color.White,
                            fontSize = 36.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp,
                            modifier = Modifier.padding(top = 20.dp, bottom = 14.dp))

                        val value = if (tab == 0) search else link
                        Box(Modifier.fillMaxWidth().height(52.dp).liquidGlass(26.dp).padding(horizontal = 20.dp), Alignment.CenterStart) {
                            if (value.isEmpty()) Label(if (tab == 0) "Поиск" else if (mode == Mode.SEARCH) "Название трека" else "Ник или ссылка", color = Dim)
                            BasicTextField(
                                value, { if (tab == 0) search = it else link = it },
                                Modifier.fillMaxWidth(), singleLine = true,
                                textStyle = TextStyle(Color.White, 16.sp), cursorBrush = SolidColor(Color.White),
                                keyboardOptions = KeyboardOptions(imeAction = if (tab == 0) ImeAction.Search else ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { loadSc() })
                            )
                        }
                        Spacer(Modifier.height(12.dp))

                        if (tab == 1) {
                            Row(Modifier.fillMaxWidth().liquidGlass(22.dp).padding(4.dp)) {
                                Mode.entries.forEach { m ->
                                    Box(Modifier.weight(1f).clip(CircleShape)
                                        .background(Color.White.copy(if (m == mode) .22f else 0f))
                                        .clickable { mode = m; loadSc() }.padding(vertical = 9.dp), Alignment.Center) {
                                        Label(m.title, 14, weight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            if (scStatus.isNotEmpty()) Text(scStatus, color = Dim, modifier = Modifier.padding(12.dp))
                        }

                        val list = if (tab == 0) local.filter { "${it.title} ${it.artist}".contains(search, true) } else feed.tracks
                        if (tab == 0 && local.isEmpty()) Text(
                            if (granted) "На телефоне не нашлось музыки. Закинь файлы в папку Music и перезапусти."
                            else "Нажми сюда и разреши доступ к музыке.",
                            color = Dim, modifier = Modifier.clickable { ask.launch(perms) }.padding(12.dp))
                        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 8.dp, bottom = 190.dp)) {
                            itemsIndexed(list) { i, t -> TrackRow(t, deck.current == t) { deck.play(list, i) } }
                            if (tab == 1 && feed.more != null) item {
                                Box(Modifier.fillMaxWidth().clip(CircleShape).clickable { more() }.padding(16.dp), Alignment.Center) {
                                    Label("Показать ещё", weight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }

            CompositionLocalProvider(LocalBackdrop provides sceneLayer) {
                Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (deck.status.isNotEmpty()) Box(Modifier.liquidGlass(18.dp).padding(14.dp, 8.dp)) {
                        Text(deck.status, color = Color.White, fontSize = 13.sp)
                    }
                    deck.current?.let { t ->
                        Row(Modifier.fillMaxWidth().liquidGlass(34.dp).clickable { open = true }.padding(9.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Art(t.art, Modifier.size(50.dp).clip(CircleShape))
                            Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
                                Label(t.title, 15, weight = FontWeight.SemiBold); Label(t.artist, 12, Dim)
                            }
                            GlassButton(if (deck.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, 46.dp, "Пауза или играть") { deck.toggle() }
                            Spacer(Modifier.width(8.dp))
                            GlassButton(Icons.Rounded.SkipNext, 46.dp, "Следующий") { deck.next() }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    // таб-бар с перетекающей «каплей»
                    Box(Modifier.width(240.dp).height(64.dp).liquidGlass(32.dp).padding(6.dp)) {
                        val x by animateDpAsState(if (tab == 0) 0.dp else 114.dp, spring(.62f, 320f), label = "drop")
                        Box(Modifier.offset(x = x).width(114.dp).fillMaxHeight().clip(CircleShape).background(Color.White.copy(.22f)))
                        Row(Modifier.fillMaxSize()) {
                            listOf(Icons.Rounded.LibraryMusic to "Моя", Icons.Rounded.Cloud to "Cloud").forEachIndexed { i, (icon, name) ->
                                Row(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).clickable { tab = i },
                                    Arrangement.Center, Alignment.CenterVertically) {
                                    Icon(icon, null, tint = Color.White)
                                    Label("  $name", 14, weight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(open && deck.current != null,
                enter = slideInVertically(spring(.82f, 280f)) { it }, exit = slideOutVertically { it }) {
                NowPlaying(deck) { open = false }
            }
            BackHandler(open) { open = false }
        }
    }
}

@Composable
fun NowPlaying(deck: Deck, close: () -> Unit) {
    val t = deck.current ?: return
    val ctx = LocalContext.current
    val layer = rememberGraphicsLayer()
    var showText by remember { mutableStateOf(false) }
    var lines by remember { mutableStateOf<List<Line>?>(null) }
    LaunchedEffect(t.title, t.artist) {
        lines = null
        lines = runCatching { fetchLyrics(t) }.getOrDefault(emptyList())
    }
    val cover by animateFloatAsState(if (deck.playing) 1f else .82f, spring(.55f, 200f), label = "cover")

    // pointerInput гасит тапы, чтобы они не проваливались в список под плеером
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
        Box(Modifier.fillMaxSize().backdropSource(layer)) {
            FluidBackground(Modifier.fillMaxSize())
            Art(t.art, Modifier.fillMaxSize().scale(1.2f).alpha(.38f))
        }
        CompositionLocalProvider(LocalBackdrop provides layer) {
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    GlassButton(Icons.Rounded.KeyboardArrowDown, 48.dp, "Свернуть", close)
                    GlassButton(if (showText) Icons.Rounded.Album else Icons.Rounded.FormatQuote, 48.dp, "Текст песни") { showText = !showText }
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 16.dp), Alignment.Center) {
                    if (!showText) Box(Modifier.fillMaxWidth().aspectRatio(1f, true).scale(cover).liquidGlass(44.dp).padding(12.dp)) {
                        Art(t.art, Modifier.fillMaxSize().clip(RoundedCornerShape(34.dp)))
                    } else LyricsPanel(lines, deck) {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://genius.com/search?q=" + Uri.encode(query(t)))))
                    }
                }
                Column(Modifier.fillMaxWidth().liquidGlass(36.dp, blur = 22f).padding(22.dp)) {
                    Label(t.title, 22, weight = FontWeight.Black)
                    Label(t.artist, 15, Dim)
                    Spacer(Modifier.height(12.dp))
                    SeekBar(deck)
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Label(time(deck.position), 12, Dim); Label(time(deck.duration), 12, Dim)
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                        GlassButton(Icons.Rounded.SkipPrevious, 58.dp, "Назад") { deck.prev() }
                        GlassButton(if (deck.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, 82.dp, "Пауза или играть") { deck.toggle() }
                        GlassButton(Icons.Rounded.SkipNext, 58.dp, "Следующий") { deck.next() }
                    }
                }
            }
        }
    }
}

private fun time(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

@Composable
private fun SeekBar(deck: Deck) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val frac = drag ?: if (deck.duration > 0) (deck.position.toFloat() / deck.duration).coerceIn(0f, 1f) else 0f
    val h by animateDpAsState(if (drag != null) 16.dp else 8.dp, label = "bar")
    Box(
        Modifier.fillMaxWidth().height(28.dp)
            .pointerInput(Unit) { detectTapGestures { deck.seek((it.x / size.width * deck.duration).toLong()) } }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = { drag?.let { deck.seek((it * deck.duration).toLong()) }; drag = null },
                    onDragCancel = { drag = null }
                ) { change, _ -> drag = (change.position.x / size.width).coerceIn(0f, 1f) }
            },
        Alignment.CenterStart
    ) {
        Box(Modifier.fillMaxWidth().height(h).clip(CircleShape).background(Color.White.copy(.2f))) {
            Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Color.White))
        }
    }
}

@Composable
private fun LyricsPanel(lines: List<Line>?, deck: Deck, genius: () -> Unit) {
    val state = rememberLazyListState()
    val active = lines?.indexOfLast { it.timeMs in 0..deck.position } ?: -1
    LaunchedEffect(active) { if (active >= 0) state.animateScrollToItem((active - 2).coerceAtLeast(0)) }
    Column(Modifier.fillMaxSize().liquidGlass(36.dp, blur = 26f).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            when {
                lines == null -> Text("Ищу текст…", color = Dim)
                lines.isEmpty() -> Text("Текст не нашёлся. Попробуй Genius.", color = Dim)
                else -> LazyColumn(Modifier.fillMaxSize(), state) {
                    itemsIndexed(lines) { i, l ->
                        val on = i == active || l.timeMs < 0
                        val alpha by animateFloatAsState(if (on) 1f else .32f, label = "line")
                        Text(l.text, color = Color.White.copy(alpha), fontSize = if (l.timeMs < 0) 19.sp else 26.sp,
                            lineHeight = 32.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.fillMaxWidth().clickable(enabled = l.timeMs >= 0) { deck.seek(l.timeMs) }.padding(vertical = 8.dp))
                    }
                }
            }
        }
        Text("Открыть на Genius", color = Color.White, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(CircleShape).background(Color.White.copy(.16f)).clickable(onClick = genius).padding(18.dp, 10.dp))
    }
}
