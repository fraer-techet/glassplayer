package com.p1dor.glass

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

val LocalNav = staticCompositionLocalOf<(String) -> Unit> { {} }

fun artistOf(t: Track): String? = t.artistUrl ?: t.sc?.substringBeforeLast('/')

fun count(n: Long) = when {
    n >= 1_000_000 -> "%.1f млн".format(n / 1_000_000f)
    n >= 1_000 -> "%.1f тыс.".format(n / 1_000f)
    else -> n.coerceAtLeast(0).toString()
}

@Composable
fun PersonRow(name: String, sub: String, avatar: String?, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = click).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Art(avatar, Modifier.size(56.dp).clip(CircleShape))
        Column(Modifier.padding(start = 14.dp)) {
            Label(name, 17, weight = FontWeight.SemiBold)
            Label(sub, 13, Dim)
        }
    }
}

@Composable
fun ArtistScreen(url: String, store: Store, deck: Deck, back: () -> Unit) {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var page by remember(url) { mutableStateOf<ArtistPage?>(null) }
    var tracks by remember(url) { mutableStateOf(Feed(emptyList())) }
    var error by remember(url) { mutableStateOf("") }
    var about by remember(url) { mutableStateOf(false) }
    var attempt by remember(url) { mutableIntStateOf(0) }
    LaunchedEffect(url, attempt) {
        error = ""
        try { Sc.artist(url).let { page = it; tracks = it.tracks } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = "Профиль не загрузился: ${e.message}" }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 210.dp)) {
        item { GlassButton(Icons.Rounded.ChevronLeft, 44.dp, "Назад", onClick = back) }
        val p = page
        if (p == null) item {
            Column(Modifier.fillMaxWidth().padding(60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (error.isEmpty()) CircularProgressIndicator(color = Color.White)
                else {
                    Text(error, color = Dim, textAlign = TextAlign.Center)
                    GlassPill(Icons.Rounded.Refresh, "Повторить", Modifier.width(180.dp).padding(top = 14.dp)) { attempt++ }
                }
            }
        } else {
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(230.dp), Alignment.BottomCenter) {
                        Art(p.banner ?: p.person.avatar, Modifier.fillMaxWidth().height(170.dp).align(Alignment.TopCenter).clip(RoundedCornerShape(24.dp)))
                        Art(p.person.avatar, Modifier.size(128.dp).clip(CircleShape).border(3.dp, Color.White.copy(.6f), CircleShape))
                    }
                    Text(p.person.name, Modifier.padding(top = 10.dp), color = Color.White, fontSize = 28.sp,
                        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Label("${count(p.person.followers)} подписчиков", 14, Dim)
                    Row(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(12.dp)) {
                        GlassPill(Icons.Rounded.PlayArrow, "Слушать", Modifier.weight(1f)) { deck.play(tracks.tracks, 0) }
                        val on = url in store.follows
                        GlassPill(if (on) Icons.Rounded.Check else Icons.Rounded.PersonAdd, if (on) "Подписан" else "Подписаться", Modifier.weight(1f)) {
                            store.toggleFollow(url, p.person.name, p.person.avatar)
                        }
                    }
                    if (p.about.isNotBlank()) Text(p.about, Modifier.fillMaxWidth().clickable { about = !about },
                        color = Dim, fontSize = 14.sp, maxLines = if (about) 60 else 3)
                }
            }
            if (p.sets.isNotEmpty()) {
                item { Label("Альбомы и плейлисты", 22, weight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp, bottom = 10.dp)) }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(p.sets) { set ->
                            Column(Modifier.width(150.dp).squish { nav("set:" + set.url) }) {
                                Art(set.art, Modifier.size(150.dp).clip(RoundedCornerShape(12.dp)))
                                Label(set.name, 14, modifier = Modifier.padding(top = 6.dp))
                                if (set.count > 0) Label("Треков: ${set.count}", 13, Dim)
                            }
                        }
                    }
                }
            }
            item { Label("Треки", 22, weight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp, bottom = 6.dp)) }
            itemsIndexed(tracks.tracks) { i, t -> TrackRow(t, store, deck) { deck.play(tracks.tracks, i) } }
            tracks.more?.let { next ->
                item {
                    Box(Modifier.fillMaxWidth().clickable {
                        scope.launch {
                            try { val more = next(); tracks = Feed(tracks.tracks + more.tracks, more.more) }
                            catch (e: CancellationException) { throw e }
                            catch (e: Exception) { error = "Не догрузилось" }
                        }
                    }.padding(16.dp), Alignment.Center) { Label("Показать ещё", 16, LocalAccent.current, FontWeight.SemiBold) }
                }
            }
        }
    }
}

/** Плейлист или альбом артиста */
@Composable
fun SetScreen(url: String, store: Store, deck: Deck, back: () -> Unit) {
    var feed by remember(url) { mutableStateOf(Feed(emptyList())) }
    var status by remember(url) { mutableStateOf("Загружаю…") }
    LaunchedEffect(url) {
        try { feed = Sc.load(url, Mode.TRACKS); status = if (feed.tracks.isEmpty()) "Пусто" else "" }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { status = "Не загрузилось: ${e.message}" }
    }
    val scope = rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 210.dp)) {
        item { GlassButton(Icons.Rounded.ChevronLeft, 44.dp, "Назад", onClick = back) }
        if (status.isNotEmpty()) item { Text(status, color = Dim, modifier = Modifier.padding(24.dp)) }
        if (feed.tracks.isNotEmpty()) item {
            Row(Modifier.padding(vertical = 14.dp), Arrangement.spacedBy(12.dp)) {
                GlassPill(Icons.Rounded.PlayArrow, "Слушать", Modifier.weight(1f)) { deck.play(feed.tracks, 0) }
                GlassPill(Icons.Rounded.Shuffle, "Перемешать", Modifier.weight(1f)) { deck.play(feed.tracks.shuffled(), 0) }
            }
        }
        itemsIndexed(feed.tracks) { i, t -> TrackRow(t, store, deck) { deck.play(feed.tracks, i) } }
        feed.more?.let { next ->
            item {
                Box(Modifier.fillMaxWidth().clickable {
                    scope.launch {
                        try { val more = next(); feed = Feed(feed.tracks + more.tracks, more.more) }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { status = "Не догрузилось" }
                    }
                }.padding(16.dp), Alignment.Center) { Label("Показать ещё", 16, LocalAccent.current, FontWeight.SemiBold) }
            }
        }
    }
}
