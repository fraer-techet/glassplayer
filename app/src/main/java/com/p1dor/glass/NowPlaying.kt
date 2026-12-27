package com.p1dor.glass

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.abs

@Composable
fun NowPlaying(deck: Deck, store: Store, close: () -> Unit) {
    val t = deck.current ?: return
    val ctx = LocalContext.current
    val layer = rememberGraphicsLayer()
    var panel by remember { mutableIntStateOf(0) } // 0 обложка, 1 текст, 2 очередь
    var lines by remember { mutableStateOf<List<Line>?>(null) }
    LaunchedEffect(t.key) {
        lines = null
        lines = try { fetchLyrics(t) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { emptyList() }
    }
    val cover by animateFloatAsState(if (deck.playing) 1f else .82f, spring(.5f, 200f), label = "cover")

    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
        Box(Modifier.fillMaxSize().backdropSource(layer)) {
            LiveBackground(store.background, Modifier.fillMaxSize())
            Art(t.art, Modifier.fillMaxSize().scale(1.2f).alpha(.34f))
        }
        CompositionLocalProvider(LocalBackdrop provides layer) {
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    GlassButton(Icons.Rounded.KeyboardArrowDown, 48.dp, "Свернуть", onClick = close)
                    Label(if (deck.wave) "Моя волна" else "Сейчас играет", 14, Dim, FontWeight.SemiBold)
                    GlassButton(Icons.Rounded.Share, 48.dp, "Поделиться") { share(ctx, t) }
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 14.dp), Alignment.Center) {
                    when (panel) {
                        1 -> LyricsPanel(lines, deck) {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://genius.com/search?q=" + Uri.encode(query(t)))))
                        }
                        2 -> LazyColumn(Modifier.fillMaxSize().liquidGlass(36.dp, 1.6f).padding(8.dp),
                            rememberLazyListState(deck.index)) {
                            itemsIndexed(deck.queue) { i, q -> TrackRow(q, store, deck) { deck.play(deck.queue, i, deck.wave) } }
                        }
                        else -> {
                            // свайп в стороны: треки, вниз: свернуть, двойной тап: лайк
                            var dx by remember { mutableFloatStateOf(0f) }
                            var dy by remember { mutableFloatStateOf(0f) }
                            Box(Modifier.fillMaxWidth().aspectRatio(1f, true)
                                .offset { IntOffset(dx.toInt(), 0) }
                                .pointerInput(t.key) { detectTapGestures(onDoubleTap = { store.toggleLike(t) }) }
                                .pointerInput(t.key) {
                                    detectDragGestures(
                                        onDragEnd = {
                                            if (dy > 220f && dy > abs(dx)) close()
                                            else if (dx < -160f) deck.next()
                                            else if (dx > 160f) deck.prev()
                                            dx = 0f; dy = 0f
                                        },
                                        onDragCancel = { dx = 0f; dy = 0f }
                                    ) { _, d -> dx += d.x; dy += d.y }
                                }
                                .scale(cover).liquidGlass(46.dp).padding(12.dp)) {
                                Art(t.art, Modifier.fillMaxSize().clip(RoundedCornerShape(36.dp)))
                            }
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().liquidGlass(38.dp, 1.4f).padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Label(t.title, 22, weight = FontWeight.Black)
                            Label(t.artist, 15, Dim)
                        }
                        GlassButton(Icons.Rounded.ThumbDown, 42.dp, "Не нравится") { store.dislike(t); deck.next() }
                        Spacer(Modifier.width(8.dp))
                        GlassButton(if (store.liked(t)) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, 42.dp, "Лайк") { store.toggleLike(t) }
                    }
                    Spacer(Modifier.height(10.dp))
                    SeekBar(deck)
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Label(time(deck.position), 12, Dim); Label(time(deck.duration), 12, Dim)
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                        GlassButton(Icons.Rounded.SkipPrevious, 58.dp, "Назад") { deck.prev() }
                        GlassButton(if (deck.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, 80.dp, "Пауза или играть") { deck.toggle() }
                        GlassButton(Icons.Rounded.SkipNext, 58.dp, "Следующий") { deck.next() }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.SpaceBetween) {
                        Toggled(Icons.Rounded.FormatQuote, "Текст", panel == 1) { panel = if (panel == 1) 0 else 1 }
                        Toggled(Icons.Rounded.QueueMusic, "Очередь", panel == 2) { panel = if (panel == 2) 0 else 2 }
                        Toggled(Icons.Rounded.Repeat, "Репост", store.reposted(t)) { store.toggleRepost(t) }
                        Toggled(Icons.Rounded.RepeatOne, "Повтор", deck.repeatOne) { deck.toggleRepeat() }
                        Toggled(Icons.Rounded.Bedtime, if (deck.sleepMinutes == 0) "Сон" else "${deck.sleepMinutes} мин", deck.sleepMinutes > 0) { deck.cycleSleep() }
                    }
                }
            }
        }
    }
}

@Composable
private fun Toggled(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, on: Boolean, click: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White.copy(if (on) .9f else 0f))
        .clickable(onClick = click).padding(horizontal = 8.dp, vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.material3.Icon(icon, null, Modifier.size(22.dp), if (on) Color.Black else Color.White)
        Label(name, 11, if (on) Color.Black else Dim)
    }
}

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
    Column(Modifier.fillMaxSize().liquidGlass(36.dp, 1.6f).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            when {
                lines == null -> Text("Ищу текст…", color = Dim)
                lines.isEmpty() -> Text("Текст не нашёлся. Попробуй Genius.", color = Dim)
                else -> LazyColumn(Modifier.fillMaxSize(), state) {
                    itemsIndexed(lines) { i, l ->
                        val on = i == active || l.timeMs < 0
                        val a by animateFloatAsState(if (on) 1f else .3f, label = "line")
                        Text(l.text, color = Color.White.copy(a), fontSize = if (l.timeMs < 0) 19.sp else 26.sp,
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
