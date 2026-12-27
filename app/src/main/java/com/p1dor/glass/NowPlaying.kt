package com.p1dor.glass

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.abs

/** Плеер: обложка, название, полоса, три кнопки. Всё остальное спрятано в «ещё» */
@Composable
fun NowPlaying(deck: Deck, store: Store, close: () -> Unit) {
    val t = deck.current ?: return
    val layer = rememberGraphicsLayer()
    var panel by remember { mutableIntStateOf(0) } // 0 обложка, 1 текст, 2 очередь
    var more by remember { mutableStateOf(false) }
    val cover by animateFloatAsState(if (deck.playing) 1f else .84f, spring(.55f, 180f), label = "cover")
    val pulse = remember { mutableFloatStateOf(0f) }
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(store.beat, deck.playing) {
        var last = 0L
        // после паузы значение плавно затухает, и цикл останавливается
        while (store.beat && (deck.playing || pulse.floatValue > .005f)) withFrameNanos { now ->
            val dt = if (last == 0L) .016f else ((now - last) / 1e9f).coerceAtMost(.05f)
            last = now
            val target = if (deck.playing) Beat.level() else 0f
            val k = if (target > pulse.floatValue) 22f else 6f // быстрый удар, мягкий спад
            pulse.floatValue += (target - pulse.floatValue) * (k * dt).coerceAtMost(1f)
            phase.floatValue += dt * (1.2f + pulse.floatValue * 2f)
        }
        if (!store.beat) pulse.floatValue = 0f
    }

    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
        // фон: размытая обложка этого трека
        Box(Modifier.fillMaxSize().backdropSource(layer, cache = true).background(Color.Black)) {
            Art(t.art, Modifier.fillMaxSize().scale(1.5f).blur(70.dp).alpha(.6f))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(.15f), Color.Black.copy(.7f)))))
        }
        if (store.beat) BeatWaves(pulse, phase)
        CompositionLocalProvider(LocalBackdrop provides layer) {
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 28.dp)) {
                // ручка: тап или свайп вниз закрывает
                Box(Modifier.fillMaxWidth().height(36.dp).clickable(onClick = close).pointerInput(Unit) {
                    detectDragGestures { _, d -> if (d.y > 18f) close() }
                }, Alignment.Center) {
                    Box(Modifier.width(42.dp).height(5.dp).clip(CircleShape).background(Color.White.copy(.4f)))
                }
                if (panel != 0) Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Art(t.art, Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)))
                    Column(Modifier.padding(start = 12.dp)) {
                        Label(t.title, 16, weight = FontWeight.Bold); Label(t.artist, 13, Dim)
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                    when (panel) {
                        1 -> LyricsView(t, deck, Modifier.fillMaxSize())
                        2 -> LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(deck.index)) {
                            itemsIndexed(deck.queue) { i, q -> TrackRow(q, store, deck) { deck.play(deck.queue, i, deck.wave) } }
                        }
                        else -> {
                            var dx by remember { mutableFloatStateOf(0f) }
                            val x by animateFloatAsState(dx, label = "x")
                            Art(t.art, Modifier.fillMaxWidth().aspectRatio(1f, true)
                                .graphicsLayer { translationX = x; rotationZ = x / 60f; val s = cover * (1f + pulse.floatValue * .025f); scaleX = s; scaleY = s }
                                .shadow(40.dp, RoundedCornerShape(30.dp))
                                .clip(RoundedCornerShape(30.dp))
                                .pointerInput(t.key) { detectTapGestures(onDoubleTap = { store.toggleLike(t) }) }
                                .pointerInput(t.key) {
                                    detectDragGestures(
                                        onDragEnd = { if (dx < -140f) deck.next() else if (dx > 140f) deck.prev(); dx = 0f },
                                        onDragCancel = { dx = 0f }
                                    ) { _, d -> if (d.y > 30f && abs(d.y) > abs(d.x) * 2) close() else dx += d.x; Unit }
                                })
                        }
                    }
                }
                if (panel == 0) Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Label(t.title, 24, weight = FontWeight.Black)
                        Label(t.artist, 17, Dim)
                    }
                    Icon(if (store.liked(t)) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Лайк",
                        Modifier.clip(CircleShape).clickable { store.toggleLike(t) }.padding(10.dp).size(28.dp), Color.White)
                }
                Spacer(Modifier.height(10.dp))
                SeekBar(deck)
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Label(time(deck.position), 12, Dim); Label(time(deck.duration), 12, Dim)
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                    Plain(Icons.Rounded.SkipPrevious, "Назад") { deck.prev() }
                    GlassButton(if (deck.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, 84.dp, "Пауза или играть") { deck.toggle() }
                    Plain(Icons.Rounded.SkipNext, "Следующий") { deck.next() }
                }
                Row(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 14.dp).liquidGlass(30.dp).padding(6.dp)) {
                    Tool(Icons.Rounded.FormatQuote, "Текст", panel == 1) { panel = if (panel == 1) 0 else 1 }
                    Tool(Icons.Rounded.QueueMusic, "Очередь", panel == 2) { panel = if (panel == 2) 0 else 2 }
                    Tool(Icons.Rounded.MoreHoriz, "Ещё", more) { more = true }
                }
            }
            AnimatedVisibility(more, enter = fadeIn(), exit = fadeOut()) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(.55f)).clickable { more = false }, Alignment.BottomCenter) {
                    MoreSheet(t, deck, store) { more = false }
                }
            }
        }
    }
}

@Composable
private fun MoreSheet(t: Track, deck: Deck, store: Store, done: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp).liquidGlass(36.dp, 2f)
        .clickable { }.padding(18.dp).verticalScroll(rememberScrollState())) {
        Item(Icons.Rounded.Repeat, if (store.reposted(t)) "Убрать репост" else "Репост") { store.toggleRepost(t) }
        Item(Icons.Rounded.Share, "Отправить") { share(ctx, t) }
        Item(Icons.Rounded.RepeatOne, if (deck.repeatOne) "Повтор включён" else "Повторять трек") { deck.toggleRepeat() }
        Item(Icons.Rounded.Bedtime, if (deck.sleepMinutes == 0) "Таймер сна" else "Выключить через ${deck.sleepMinutes} мин") { deck.cycleSleep() }
        t.artistUrl?.let { url ->
            Item(Icons.Rounded.PersonAdd, if (url in store.follows) "Отписаться от артиста" else "Подписаться на артиста") { store.toggleFollow(url) }
        }
        Item(Icons.Rounded.ThumbDown, "Больше не предлагать") { store.dislike(t); deck.next(); done() }
        Label("Добавить в плейлист", 14, Dim, modifier = Modifier.padding(top = 10.dp, bottom = 8.dp))
        val names = store.playlists.keys.toList()
        if (names.isNotEmpty()) Chips(names, -1) { store.addTo(names[it], t); done() }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).frost(20.dp).padding(16.dp, 11.dp)) {
                if (name.isEmpty()) Label("Новый плейлист", color = Dim)
                androidx.compose.foundation.text.BasicTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(Color.White, 16.sp), cursorBrush = SolidColor(Color.White))
            }
            Spacer(Modifier.width(8.dp))
            GlassButton(Icons.Rounded.Add, 44.dp, "Создать") { if (name.isNotBlank()) { store.addTo(name.trim(), t); done() } }
        }
    }
}

@Composable
private fun Item(icon: ImageVector, text: String, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = click).padding(10.dp, 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Color.White)
        Label(text, 16, weight = FontWeight.SemiBold, modifier = Modifier.padding(start = 16.dp))
    }
}

@Composable
private fun Plain(icon: ImageVector, name: String, click: () -> Unit) {
    Icon(icon, name, Modifier.squish(click).padding(8.dp).size(46.dp), Color.White)
}

@Composable
private fun Tool(icon: ImageVector, name: String, on: Boolean, click: () -> Unit) {
    Box(Modifier.width(68.dp).height(44.dp).clip(CircleShape).background(Color.White.copy(if (on) .9f else 0f)).clickable(onClick = click), Alignment.Center) {
        Icon(icon, name, tint = if (on) Color.Black else Color.White)
    }
}

@Composable
private fun SeekBar(deck: Deck) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val frac = drag ?: if (deck.duration > 0) (deck.position.toFloat() / deck.duration).coerceIn(0f, 1f) else 0f
    val h by animateDpAsState(if (drag != null) 14.dp else 6.dp, label = "bar")
    Box(
        Modifier.fillMaxWidth().height(26.dp)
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

/** Мягкое свечение и волны, которые приподнимаются на басу */
@Composable
private fun BeatWaves(pulse: FloatState, phase: FloatState) {
    Canvas(Modifier.fillMaxSize()) {
        val p = pulse.floatValue
        val t = phase.floatValue
        val center = Offset(size.width / 2, size.height * .36f)
        val radius = size.width * (.72f + p * .18f)
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(.04f + p * .14f), Color.Transparent), center, radius), radius, center)
        repeat(3) { n ->
            val path = Path()
            val base = size.height * (.66f + n * .035f)
            var x = 0f
            path.moveTo(0f, size.height)
            while (x <= size.width + 16f) {
                val u = x / size.width
                val y = base - (8.dp.toPx() + p * 34.dp.toPx()) *
                    kotlin.math.sin(u * (5f + n * 1.7f) + t * (1f + n * .35f) + n * 2f)
                path.lineTo(x, y); x += 16f
            }
            path.lineTo(size.width, size.height)
            path.close()
            drawPath(path, Color.White.copy(.025f + p * .035f))
        }
    }
}
