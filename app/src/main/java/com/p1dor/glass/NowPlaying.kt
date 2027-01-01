package com.p1dor.glass

import android.media.AudioManager
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

@Composable
fun NowPlaying(deck: Deck, store: Store, close: () -> Unit) {
    val t = deck.current ?: return
    val layer = rememberGraphicsLayer()
    val accent = LocalAccent.current
    var panel by remember { mutableIntStateOf(0) } // 0 обложка, 1 текст, 2 очередь
    var pull by remember { mutableFloatStateOf(0f) }
    val shift by animateFloatAsState(pull, spring(.8f, 400f), label = "pull")
    val cover by animateFloatAsState(if (deck.playing) 1f else .8f, spring(.58f, 170f), label = "cover")
    val pulse = remember { mutableFloatStateOf(0f) }
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(store.beat, store.animate, deck.playing) {
        var last = 0L
        while ((store.animate || store.beat) && (deck.playing || pulse.floatValue > .005f)) withFrameNanos { now ->
            val dt = if (last == 0L) .016f else ((now - last) / 1e9f).coerceAtMost(.05f)
            last = now
            val target = if (deck.playing && store.beat) Beat.level() else 0f
            // удар появляется сразу, затухает плавно
            pulse.floatValue = maxOf(target, pulse.floatValue * kotlin.math.exp(-dt * 7.5f))
            phase.floatValue += dt * (1f + pulse.floatValue * 2f)
        }
    }

    Box(Modifier.fillMaxSize().graphicsLayer { translationY = shift }.clip(RoundedCornerShape(36.dp))
        .pointerInput(Unit) { detectTapGestures { } }) {
        // как в Apple Music: цвета обложки медленно переливаются на фоне
        Box(Modifier.fillMaxSize().backdropSource(layer, cache = true).background(Color.Black)) {
            Box(Modifier.fillMaxSize().blur(80.dp)) {
                Art(t.art, Modifier.fillMaxSize().graphicsLayer { scaleX = 1.6f; scaleY = 1.6f })
                Art(t.art, Modifier.size(420.dp).align(Alignment.TopStart).graphicsLayer {
                    rotationZ = phase.floatValue * 9f; val s = 1.1f + pulse.floatValue * .12f; scaleX = s; scaleY = s
                }.clip(CircleShape))
                Art(t.art, Modifier.size(380.dp).align(Alignment.BottomEnd).alpha(.85f).graphicsLayer {
                    rotationZ = -phase.floatValue * 13f; val s = 1.15f + pulse.floatValue * .16f; scaleX = s; scaleY = s
                }.clip(CircleShape))
            }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(.42f)))
            if (store.beat) BeatWaves(pulse, phase)
        }
        CompositionLocalProvider(LocalBackdrop provides layer) {
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 28.dp)) {
                Box(Modifier.fillMaxWidth().height(34.dp).clickable(interactionSource = null, indication = null, onClick = close)
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = { if (pull > 150f) close(); pull = 0f }, onDragCancel = { pull = 0f }
                        ) { _, d -> pull = (pull + d).coerceAtLeast(0f) }
                    }, Alignment.Center) {
                    Box(Modifier.width(38.dp).height(5.dp).clip(CircleShape).background(Color.White.copy(.45f)))
                }
                AnimatedContent(panel, Modifier.weight(1f).fillMaxWidth(), transitionSpec = {
                    (fadeIn(tween(350)) + scaleIn(spring(.8f, 250f), initialScale = .94f)) togetherWith fadeOut(tween(180))
                }, label = "panel") { p ->
                    if (p == 0) Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                            var dx by remember { mutableFloatStateOf(0f) }
                            val x by animateFloatAsState(dx, spring(.7f, 300f), label = "x")
                            Art(t.art, Modifier.fillMaxWidth().aspectRatio(1f, true)
                                .graphicsLayer {
                                    val s = cover * (1f + pulse.floatValue * .022f)
                                    translationX = x; scaleX = s; scaleY = s
                                }
                                .shadow(36.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp))
                                .pointerInput(t.key) { detectTapGestures(onDoubleTap = { store.toggleLike(t) }) }
                                .pointerInput(t.key) {
                                    detectHorizontalDragGestures(
                                        onDragEnd = { if (dx < -140f) deck.next() else if (dx > 140f) deck.prev(); dx = 0f },
                                        onDragCancel = { dx = 0f }
                                    ) { _, d -> dx += d }
                                })
                        }
                        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Label(t.title, 23, weight = FontWeight.Bold)
                                val nav = LocalNav.current
                                Label(t.artist, 20, Color.White.copy(.6f), modifier = Modifier.clickable { artistOf(t)?.let { nav("artist:$it") } })
                            }
                            GlassButton(if (store.liked(t)) Icons.Rounded.Star else Icons.Rounded.StarBorder, 40.dp, "В любимые") { store.toggleLike(t) }
                            Spacer(Modifier.width(10.dp))
                            TrackMenu(t, store, deck, glass = true)
                        }
                    } else Column(Modifier.fillMaxSize()) {
                        Row(Modifier.padding(top = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Art(t.art, Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)).clickable { panel = 0 })
                            Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
                                Label(t.title, 17, weight = FontWeight.Bold); Label(t.artist, 15, Dim)
                            }
                            TrackMenu(t, store, deck, glass = true)
                        }
                        if (p == 1) LyricsView(t, deck, store, Modifier.weight(1f).fillMaxWidth())
                        else {
                            Segmented(listOf("По порядку", if (deck.repeatOne) "Повтор ✓" else "Повтор", "Похожие"),
                                if (deck.repeatOne) 1 else if (deck.wave) 2 else 0) {
                                if (it == 2) deck.startStation(t)
                                else if ((it == 1) != deck.repeatOne) deck.toggleRepeat()
                            }
                            Label("Далее", 20, weight = FontWeight.Bold, modifier = Modifier.padding(vertical = 10.dp))
                            LazyColumn(Modifier.weight(1f), rememberLazyListState(deck.index)) {
                                itemsIndexed(deck.queue) { i, q -> TrackRow(q, store, deck) { deck.play(deck.queue, i, deck.wave) } }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                val dur = deck.duration.coerceAtLeast(1)
                var seeking by remember { mutableStateOf<Float?>(null) }
                AppleBar((deck.position.toFloat() / dur).coerceIn(0f, 1f), { seeking = it }) { deck.seek((it * dur).toLong()); seeking = null }
                val shown = seeking?.let { (it * dur).toLong() } ?: deck.position
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Label(time(shown), 12, Dim); Label("−" + time((deck.duration - shown).coerceAtLeast(0)), 12, Dim)
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                    Big(Icons.Rounded.FastRewind, 52.dp, "Назад") { deck.prev() }
                    Big(if (deck.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, 72.dp, "Пауза или играть") { deck.toggle() }
                    Big(Icons.Rounded.FastForward, 52.dp, "Следующий") { deck.next() }
                }
                Volume()
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.SpaceEvenly) {
                    Tool(Icons.Rounded.FormatQuote, "Текст", panel == 1) { panel = if (panel == 1) 0 else 1 }
                    MenuButton(icon = Icons.Rounded.Speed, glass = true) {
                        soundModes.mapIndexed { i, mode ->
                            Entry(if (store.sound == i) Icons.Rounded.Check else Icons.Rounded.Speed, mode.first) {
                                store.sound = i; store.save(); deck.applySpeed()
                            }
                        }
                    }
                    MenuButton(icon = Icons.Rounded.Bedtime, glass = true) {
                        listOf(0, 15, 30, 60).map { m ->
                            Entry(if (deck.sleepMinutes == m) Icons.Rounded.Check else Icons.Rounded.Bedtime,
                                if (m == 0) "Таймер сна выключен" else "Через $m минут") { deck.sleep(m) }
                        }
                    }
                    Tool(Icons.Rounded.QueueMusic, "Очередь", panel == 2) { panel = if (panel == 2) 0 else 2 }
                }
                if (deck.sleepMinutes > 0) Label("Выключится через ${deck.sleepMinutes} мин", 12, accent,
                    modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

@Composable
private fun Volume() {
    val ctx = LocalContext.current
    val audio = remember { ctx.getSystemService(AudioManager::class.java) }
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    fun read() = audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()
    var value by remember { mutableFloatStateOf(read()) }
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { if (!held) value = read(); delay(500) } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.VolumeMute, null, Modifier.size(18.dp), Dim)
        Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            AppleBar(value, {
                held = true; value = it
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, (it * max + .5f).toInt(), 0)
            }) { held = false }
        }
        Icon(Icons.Rounded.VolumeUp, null, Modifier.size(20.dp), Dim)
    }
}

@Composable
private fun Big(icon: ImageVector, size: Dp, name: String, click: () -> Unit) {
    Icon(icon, name, Modifier.squish(click).padding(6.dp).size(size), Color.White)
}

@Composable
private fun Tool(icon: ImageVector, name: String, on: Boolean, click: () -> Unit) {
    Box(Modifier.size(40.dp).squish(click).liquidGlass(20.dp, .5f)
        .background(Color.White.copy(if (on) .85f else 0f), CircleShape), Alignment.Center) {
        Icon(icon, name, Modifier.size(22.dp), if (on) Color.Black else Color.White)
    }
}

@Composable
private fun BeatWaves(pulse: FloatState, phase: FloatState) {
    Canvas(Modifier.fillMaxSize()) {
        val p = pulse.floatValue
        val t = phase.floatValue
        val center = Offset(size.width / 2, size.height * .34f)
        val radius = size.width * (.72f + p * .18f)
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(.02f + p * .13f), Color.Transparent), center, radius), radius, center)
        repeat(3) { n ->
            val path = Path()
            val base = size.height * (.7f + n * .035f)
            var x = 0f
            path.moveTo(0f, size.height)
            while (x <= size.width + 16f) {
                val u = x / size.width
                path.lineTo(x, base - (8.dp.toPx() + p * 34.dp.toPx()) * kotlin.math.sin(u * (5f + n * 1.7f) + t * (1f + n * .35f) + n * 2f))
                x += 16f
            }
            path.lineTo(size.width, size.height)
            path.close()
            drawPath(path, Color.White.copy(.015f + p * .03f))
        }
    }
}
