package com.p1dor.glass

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

class Entry(val icon: ImageVector, val text: String, val danger: Boolean = false, val action: () -> Unit)

/** Все выпадающие меню и диалоги рисуются в одном месте поверх всего, чтобы стекло преломляло экран под собой */
class MenuState {
    var entries by mutableStateOf<List<Entry>?>(null)
    var anchor by mutableStateOf(Offset.Zero)
    var newPlaylistFor by mutableStateOf<Track?>(null)
    val visible get() = entries != null || newPlaylistFor != null
    fun open(at: Offset, list: List<Entry>) { anchor = at; entries = list }
    fun close() { entries = null; newPlaylistFor = null }
}

val LocalMenu = staticCompositionLocalOf { MenuState() }

/** Кнопка, из которой вырастает меню */
@Composable
fun MenuButton(modifier: Modifier = Modifier, icon: ImageVector = Icons.Rounded.MoreHoriz, glass: Boolean = false, entries: () -> List<Entry>) {
    val menu = LocalMenu.current
    var at by remember { mutableStateOf(Offset.Zero) }
    val place = modifier.onGloballyPositioned { at = it.positionInRoot() }
    if (glass) GlassButton(icon, 40.dp, "Ещё", place) { menu.open(at, entries()) }
    else Box(place.size(40.dp).clip(RoundedCornerShape(20.dp)).clickable { menu.open(at, entries()) }, Alignment.Center) {
        Icon(icon, "Ещё", tint = Color.White)
    }
}

fun trackEntries(t: Track, store: Store, deck: Deck, menu: MenuState, nav: (String) -> Unit, share: () -> Unit): List<Entry> = buildList {
    artistOf(t)?.let { url -> add(Entry(Icons.Rounded.AccountCircle, "Профиль артиста") { nav("artist:$url") }) }
    add(Entry(if (store.liked(t)) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
        if (store.liked(t)) "Убрать из любимых" else "В любимые") { store.toggleLike(t) })
    add(Entry(Icons.Rounded.PlaylistAdd, "Добавить в плейлист…") {
        menu.open(menu.anchor, listOf(Entry(Icons.Rounded.Add, "Новый плейлист") { menu.newPlaylistFor = t }) +
            store.playlists.keys.map { name -> Entry(Icons.Rounded.QueueMusic, name) { store.addTo(name, t) } })
    })
    add(Entry(Icons.Rounded.Sensors, if (store.ready) "Волна по этому треку" else "Волна: ещё ${store.left} треков") { deck.startStation(t) })
    add(Entry(Icons.Rounded.PlaylistPlay, "Играть следующим") { deck.playNext(t) })
    add(Entry(Icons.Rounded.Repeat, if (store.reposted(t)) "Убрать репост" else "Репост") { store.toggleRepost(t) })
    add(Entry(Icons.Rounded.Share, "Поделиться", action = share))
    t.artistUrl?.let { url ->
        add(Entry(Icons.Rounded.PersonAdd, if (url in store.follows) "Отписаться" else "Подписаться на артиста") { store.toggleFollow(url, t.artist) })
    }
    add(Entry(Icons.Rounded.ThumbDown, "Не предлагать", true) {
        store.dislike(t); if (deck.current?.key == t.key) deck.next()
    })
}

@Composable
fun TrackMenu(t: Track, store: Store, deck: Deck, modifier: Modifier = Modifier, glass: Boolean = false) {
    val menu = LocalMenu.current
    val ctx = LocalContext.current
    val nav = LocalNav.current
    MenuButton(modifier, glass = glass) { trackEntries(t, store, deck, menu, nav) { share(ctx, t) } }
}

@Composable
fun MenuOverlay(store: Store) {
    val menu = LocalMenu.current
    if (!menu.visible) return
    BackHandler { menu.close() }
    val accent = LocalAccent.current
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(.28f))
        .clickable(interactionSource = null, indication = null) { menu.close() }) {
        val d = LocalDensity.current
        val list = menu.entries
        if (list != null) {
            var size by remember { mutableStateOf(IntSize.Zero) }
            val grow = remember { Animatable(.5f) }
            LaunchedEffect(list) { grow.snapTo(.6f); grow.animateTo(1f, spring(.62f, 420f)) }
            val w = with(d) { 270.dp.toPx() }
            val edge = with(d) { 12.dp.toPx() }
            val maxW = constraints.maxWidth.toFloat()
            val maxH = constraints.maxHeight.toFloat()
            val x = (menu.anchor.x - w + edge * 4).coerceIn(edge, (maxW - w - edge).coerceAtLeast(edge))
            val up = menu.anchor.y + size.height > maxH - edge * 6
            val y = (if (up) menu.anchor.y - size.height else menu.anchor.y + edge * 3).coerceAtLeast(edge * 4)
            Column(Modifier.offset { IntOffset(x.toInt(), y.toInt()) }.width(270.dp).heightIn(max = 460.dp)
                .onSizeChanged { size = it }
                .graphicsLayer {
                    scaleX = grow.value; scaleY = grow.value
                    alpha = ((grow.value - .6f) * 3f).coerceIn(0f, 1f)
                    transformOrigin = TransformOrigin(.85f, if (up) 1f else 0f)
                }
                .liquidGlass(28.dp, 2f).verticalScroll(rememberScrollState()).padding(6.dp)) {
                list.forEach { e ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .clickable { menu.entries = null; e.action() }.padding(16.dp, 13.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Label(e.text, 16, if (e.danger) accent else Color.White, modifier = Modifier.weight(1f))
                        Icon(e.icon, null, Modifier.size(21.dp), if (e.danger) accent else Color.White)
                    }
                }
            }
        }
        menu.newPlaylistFor?.let { t ->
            var name by remember { mutableStateOf("") }
            Column(Modifier.align(Alignment.Center).padding(32.dp).fillMaxWidth().liquidGlass(34.dp, 2f)
                .clickable(interactionSource = null, indication = null) {}.padding(22.dp)) {
                Label("Новый плейлист", 20, weight = FontWeight.Bold)
                Box(Modifier.padding(vertical = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(.14f)).padding(16.dp, 13.dp)) {
                    if (name.isEmpty()) Label("Название", color = Dim)
                    BasicTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                        textStyle = TextStyle(Color.White, 16.sp), cursorBrush = SolidColor(accent))
                }
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                    GlassPill(Icons.Rounded.Close, "Отмена", Modifier.weight(1f)) { menu.close() }
                    GlassPill(Icons.Rounded.Check, "Создать", Modifier.weight(1f)) {
                        if (name.isNotBlank()) { store.addTo(name.trim(), t); menu.close() }
                    }
                }
            }
        }
    }
}
