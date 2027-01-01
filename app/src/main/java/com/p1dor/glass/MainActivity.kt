package com.p1dor.glass

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent { App() }
    }
}

@Composable
fun App() {
    val ctx = LocalContext.current
    val store = remember { Store(ctx) }
    val deck = remember { Deck(ctx, store) }
    val screen = remember { Screen() }
    val menu = remember { MenuState() }
    val clock = rememberClock(store.animate)
    var tab by remember { mutableIntStateOf(0) }
    var stack by remember { mutableStateOf(listOf<String>()) }
    val page = stack.lastOrNull()
    var open by remember { mutableStateOf(false) }

    // нужно только для кнопок плеера в шторке
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        Beat.delayMs = store.beatDelay.toLong()
    }
    LaunchedEffect(Unit) { while (true) { deck.tick(); delay(150) } }

    val bgLayer = rememberGraphicsLayer()
    val sceneLayer = rememberGraphicsLayer()
    val appLayer = rememberGraphicsLayer()
    val accent = if (store.redAccent) Red else Color.White

    val nav: (String) -> Unit = { open = false; menu.close(); stack = stack + it }
    val back = { stack = stack.dropLast(1) }

    CompositionLocalProvider(
        LocalNav provides nav,
        LocalTime provides clock,
        LocalGlass provides GlassStyle(store.blur, store.refraction, store.tint),
        LocalColorArt provides store.colorArt,
        LocalAccent provides accent,
        LocalMenu provides menu
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Box(Modifier.fillMaxSize().backdropSource(appLayer)) {
                Box(Modifier.fillMaxSize().backdropSource(sceneLayer)) {
                    Box(Modifier.fillMaxSize().backdropSource(bgLayer, cache = true)) {
                        LiveBackground(store.background, Modifier.fillMaxSize())
                        // лёгкий цвет от обложки сверху, чтобы стеклу было что преломлять
                        deck.current?.let { Art(it.art, Modifier.fillMaxWidth().height(380.dp).blur(90.dp).alpha(.35f)) }
                    }
                    CompositionLocalProvider(LocalBackdrop provides bgLayer) {
                        Box(Modifier.fillMaxSize().statusBarsPadding()) {
                            val p = page
                            if (p == "settings") Settings(screen, store, deck, back)
                            else if (p != null && p.startsWith("artist:")) ArtistScreen(p.removePrefix("artist:"), store, deck, back)
                            else if (p != null && p.startsWith("set:")) SetScreen(p.removePrefix("set:"), store, deck, back)
                            else if (p != null) Collection(p, screen, store, deck, back, nav)
                            else when (tab) {
                                0 -> Home(screen, store, deck) { nav("settings") }
                                1 -> FeedScreen(screen, store, deck)
                                2 -> Radio(screen, store, deck)
                                3 -> Library(screen, store, deck, nav)
                                else -> SearchScreen(screen, store, deck)
                            }
                        }
                    }
                }

                CompositionLocalProvider(LocalBackdrop provides sceneLayer) {
                    Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        if (deck.status.isNotEmpty()) Box(Modifier.align(Alignment.CenterHorizontally).liquidGlass(18.dp).padding(14.dp, 8.dp)) {
                            Text(deck.status, color = Color.White, fontSize = 13.sp)
                        }
                        deck.current?.let { t ->
                            Row(Modifier.padding(bottom = 8.dp).fillMaxWidth().height(58.dp).squish { open = true }.liquidGlass(29.dp)
                                .padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                Art(t.art, Modifier.size(40.dp).clip(CircleShape))
                                Column(Modifier.padding(horizontal = 11.dp).weight(1f)) {
                                    Label(t.title, 15, weight = FontWeight.SemiBold); Label(t.artist, 12, Dim)
                                }
                                Icon(if (deck.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Пауза или играть",
                                    Modifier.squish { deck.toggle() }.padding(6.dp).size(30.dp), Color.White)
                                Icon(Icons.Rounded.FastForward, "Следующий", Modifier.squish { deck.next() }.padding(6.dp).size(30.dp), Color.White)
                            }
                        }
                        // четыре вкладки в капсуле и отдельная круглая кнопка поиска
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BoxWithConstraints(Modifier.weight(1f).height(64.dp).liquidGlass(32.dp).padding(4.dp)) {
                                val w = maxWidth / 4
                                val x by animateDpAsState(w * tab.coerceAtMost(3), spring(.6f, 320f), label = "drop")
                                val seen by animateFloatAsState(if (tab < 4) .2f else 0f, label = "seen")
                                Box(Modifier.offset(x = x).width(w).fillMaxHeight().clip(CircleShape).background(Color.White.copy(seen)))
                                Row(Modifier.fillMaxSize()) {
                                    listOf(Icons.Rounded.Home to "Главная", Icons.Rounded.GridView to "Новое",
                                        Icons.Rounded.Sensors to "Радио", Icons.Rounded.LibraryMusic to "Медиатека").forEachIndexed { i, (icon, name) ->
                                        val color = if (i == tab) accent else Color.White
                                        Column(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).clickable { tab = i; stack = emptyList() },
                                            Arrangement.Center, Alignment.CenterHorizontally) {
                                            Icon(icon, null, tint = color)
                                            Label(name, 10, color, FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            GlassButton(Icons.Rounded.Search, 64.dp, "Поиск", tint = if (tab == 4) accent else Color.White) { tab = 4; stack = emptyList() }
                        }
                    }
                }

                BackHandler(page != null && !open) { back() }
                BackHandler(open) { open = false }
                AnimatedVisibility(open && deck.current != null,
                    enter = slideInVertically(spring(.86f, 260f)) { it }, exit = slideOutVertically(tween(280)) { it }) {
                    NowPlaying(deck, store) { open = false }
                }
            }
            CompositionLocalProvider(LocalBackdrop provides appLayer) { MenuOverlay(store) }
        }
    }
}
