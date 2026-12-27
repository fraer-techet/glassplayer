package com.p1dor.glass

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
private fun Pill(text: String, click: () -> Unit) {
    Box(Modifier.clip(CircleShape).background(Color.White.copy(.14f)).clickable(onClick = click).padding(14.dp, 9.dp)) {
        Label(text, 13, weight = FontWeight.SemiBold)
    }
}

/** Текст песни на весь экран: активная строка загорается по словам, остальные уходят в расфокус */
@Composable
fun LyricsView(t: Track, deck: Deck, modifier: Modifier) {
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
            status = if (raw == null) "Текст не нашёлся. Попробуй поискать вручную." else ""
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { status = "Сервисы текстов не отвечают. Нажми «Повторить»." }
    }
    val lines = remember(raw) { raw?.let(::parseLyrics) ?: emptyList() }
    val pos = deck.position + offset
    val active = lines.indexOfLast { it.timeMs in 0..pos }
    val state = rememberLazyListState()
    LaunchedEffect(active, manual) { if (active >= 0 && !manual) state.animateScrollToItem(active, -260) }

    Column(modifier) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                manual -> LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Box(Modifier.fillMaxWidth().frost(24.dp).padding(18.dp, 14.dp)) {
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
                        Text(status.ifEmpty { "Выбери подходящий вариант" }, color = Dim, modifier = Modifier.padding(12.dp))
                    }
                    items(variants) { v ->
                        Column(Modifier.fillMaxWidth().clickable {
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
                lines.isEmpty() -> Text(status, color = Dim, fontSize = 18.sp, modifier = Modifier.align(Alignment.Center))
                else -> LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(top = 40.dp, bottom = 260.dp)) {
                    itemsIndexed(lines) { i, l ->
                        val timed = l.timeMs >= 0
                        val on = i == active
                        val a by animateFloatAsState(if (!timed || on) 1f else .34f, label = "a")
                        val soft by animateDpAsState(
                            if (!timed || on || active < 0) 0.dp else (kotlin.math.abs(i - active).coerceAtMost(4) * .9f).dp, label = "b")
                        val text = buildAnnotatedString {
                            if (!on) append(l.text) else {
                                val end = lines.getOrNull(i + 1)?.timeMs ?: (l.timeMs + 4000)
                                val part = (pos - l.timeMs).toFloat() / (end - l.timeMs).coerceIn(600, 7000)
                                val words = l.text.split(" ")
                                val lit = (part * words.size * 1.15f).toInt() + 1
                                words.forEachIndexed { n, w ->
                                    withStyle(SpanStyle(color = Color.White.copy(if (n < lit) 1f else .38f))) { append("$w ") }
                                }
                            }
                        }
                        Text(text, color = Color.White.copy(a), fontSize = if (timed) 30.sp else 20.sp,
                            lineHeight = if (timed) 37.sp else 29.sp, fontWeight = FontWeight.Black,
                            modifier = Modifier.fillMaxWidth().blur(soft)
                                .clickable(enabled = timed) { deck.seek((l.timeMs - offset).coerceAtLeast(0)) }
                                .padding(vertical = 10.dp))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
            Pill(if (manual) "Назад к тексту" else "Найти другой") { manual = !manual; variants = emptyList(); status = "" }
            if (raw == null) Pill("Повторить") { attempt++ }
            if (lines.any { it.timeMs >= 0 }) {
                Pill("Раньше 0,5 с") { offset += 500; cache.setOffset(t, offset) }
                Pill("Позже 0,5 с") { offset -= 500; cache.setOffset(t, offset) }
            }
            Pill("Genius") { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://genius.com/search?q=" + Uri.encode(query(t))))) }
        }
    }
}
