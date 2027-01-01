package com.p1dor.glass

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun LyricsView(t: Track, deck: Deck, store: Store, modifier: Modifier) {
    val ctx = LocalContext.current
    val cache = remember { LyricsCache(ctx) }
    val scope = rememberCoroutineScope()
    var raw by remember(t.key) { mutableStateOf<String?>(null) }
    var status by remember(t.key) { mutableStateOf("Ищу текст…") }
    var attempt by remember(t.key) { mutableIntStateOf(0) }
    var manual by remember(t.key) { mutableStateOf(false) }
    var search by remember(t.key) { mutableStateOf(query(t)) }
    var variants by remember(t.key) { mutableStateOf<List<Variant>>(emptyList()) }
    var offset by remember(t.key) { mutableLongStateOf(cache.offset(t)) }

    LaunchedEffect(t.key, attempt) {
        status = "Ищу текст…"
        try {
            raw = findLyrics(t, cache)
            status = if (raw == null) "Текст не нашёлся" else ""
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { status = "Сервисы текстов не отвечают" }
    }

    // позиция обновляется каждый кадр, чтобы заливка шла плавно, а не рывками
    val smooth = remember { mutableLongStateOf(0L) }
    LaunchedEffect(deck.position, deck.playing) {
        val base = deck.position
        smooth.longValue = base
        var start = -1L
        while (deck.playing) withFrameNanos {
            if (start < 0) start = it
            smooth.longValue = base + ((it - start) / 1_000_000L * store.speed).toLong()
        }
    }

    val lines = remember(raw) { raw?.let(::parseLyrics) ?: emptyList() }
    val active by remember(lines) { derivedStateOf { lines.indexOfLast { it.timeMs >= 0 && it.timeMs <= smooth.longValue + offset } } }
    val state = rememberLazyListState()
    val dragged by state.interactionSource.collectIsDraggedAsState()
    var browsing by remember { mutableStateOf(false) }
    LaunchedEffect(dragged) { if (dragged) browsing = true else if (browsing) { delay(3000); browsing = false } }
    LaunchedEffect(active, browsing, manual) {
        if (active < 0 || browsing || manual) return@LaunchedEffect
        val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == active }
        if (item == null) state.animateScrollToItem(active)
        else state.animateScrollBy(item.offset.toFloat(), spring(.9f, 55f))
    }

    Box(modifier) {
        when {
            manual -> LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(end = 52.dp).liquidGlass(24.dp).padding(18.dp, 14.dp)) {
                        BasicTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
                            textStyle = TextStyle(Color.White, 16.sp), cursorBrush = SolidColor(Color.White),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                scope.launch {
                                    status = "Ищу…"
                                    try {
                                        variants = searchLyrics(search)
                                        status = if (variants.isEmpty()) "Ничего не нашлось" else ""
                                    } catch (e: CancellationException) { throw e }
                                    catch (e: Exception) { status = "Сервисы не отвечают" }
                                }
                            }))
                    }
                    Text(status.ifEmpty { "Выбери вариант и жми" }, color = Dim, modifier = Modifier.padding(12.dp))
                }
                items(variants) { v ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable {
                        scope.launch {
                            try {
                                val text = loadVariant(v)
                                if (text.isBlank()) status = "В этом варианте пусто"
                                else { cache.put(t, text); raw = text; status = ""; manual = false }
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { status = "Не скачалось" }
                        }
                    }.padding(12.dp)) {
                        Label(v.title, 16, weight = FontWeight.SemiBold)
                        Label("${v.artist}, ${time(v.seconds * 1000L)}, ${v.source}" + if (v.synced.isNotBlank()) ", с таймингами" else "", 13, Dim)
                    }
                }
            }
            lines.isEmpty() -> Text(status, color = Dim, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
            else -> LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(top = 72.dp, bottom = 420.dp)) {
                itemsIndexed(lines) { i, l ->
                    LyricLine(i, l, lines.getOrNull(i + 1)?.timeMs, active, browsing, { smooth.longValue + offset }) {
                        browsing = false; deck.seek((l.timeMs - offset).coerceAtLeast(0))
                    }
                }
            }
        }
        MenuButton(Modifier.align(Alignment.TopEnd), Icons.Rounded.Tune, glass = true) {
            listOf(
                Entry(Icons.Rounded.Search, if (manual) "Назад к тексту" else "Найти другой текст") { manual = !manual; variants = emptyList(); status = "" },
                Entry(Icons.Rounded.Refresh, "Повторить поиск") { attempt++ },
                Entry(Icons.Rounded.FastForward, "Текст опаздывает: +0,5 с") { offset += 500; cache.setOffset(t, offset) },
                Entry(Icons.Rounded.FastRewind, "Текст спешит: −0,5 с") { offset -= 500; cache.setOffset(t, offset) },
                Entry(Icons.Rounded.OpenInNew, "Открыть Genius") {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://genius.com/search?q=" + Uri.encode(query(t)))))
                }
            )
        }
    }
}

@Composable
private fun LyricLine(i: Int, l: Line, next: Long?, active: Int, browsing: Boolean, now: () -> Long, click: () -> Unit) {
    val timed = l.timeMs >= 0
    val on = timed && i == active
    val gap = if (active < 0) 0 else kotlin.math.abs(i - active)
    val alpha by animateFloatAsState(if (!timed || on) 1f else if (browsing) .6f else .38f, tween(450), label = "a")
    val soft by animateDpAsState(if (!timed || on || browsing || active < 0) 0.dp else (gap.coerceAtMost(4) * 1.1f).dp, tween(450), label = "b")
    val size by animateFloatAsState(if (on || !timed) 1f else .93f, spring(.6f, 160f), label = "s")
    // строки ниже активной чуть отстают при прокрутке и догоняют волной
    val lag = remember { Animatable(0f) }
    val push = with(LocalDensity.current) { 26.dp.toPx() }
    LaunchedEffect(active) {
        if (!browsing && i > active && active >= 0 && i - active < 8) {
            lag.snapTo(push)
            delay((i - active) * 45L)
            lag.animateTo(0f, spring(.75f, 110f))
        } else lag.snapTo(0f)
    }
    val text = buildAnnotatedString {
        if (l.text == "• • •") append(l.text)
        else if (!on) append(l.text)
        else {
            val end = next ?: (l.timeMs + 4000)
            val part = (now() - l.timeMs).toFloat() / ((end - l.timeMs) * .92f).coerceIn(600f, 7000f)
            val head = part * (l.text.length + 4)
            l.text.forEachIndexed { n, c ->
                withStyle(SpanStyle(color = Color.White.copy(.35f + .65f * ((head - n) / 4f).coerceIn(0f, 1f)))) { append(c) }
            }
        }
    }
    Text(text, color = Color.White, fontSize = if (timed) 32.sp else 21.sp, lineHeight = if (timed) 39.sp else 30.sp,
        fontWeight = FontWeight.ExtraBold,
        modifier = Modifier.fillMaxWidth()
            .graphicsLayer {
                this.alpha = alpha; translationY = lag.value
                scaleX = size; scaleY = size; transformOrigin = TransformOrigin(0f, .5f)
            }
            .blur(soft)
            .clickable(enabled = timed, interactionSource = null, indication = null, onClick = click)
            .padding(vertical = 13.dp))
}
