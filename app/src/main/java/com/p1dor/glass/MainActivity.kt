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
    val clock = rememberClock(store.animate)
    var tab by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var granted by remember { mutableStateOf(false) }

    val perms = if (Build.VERSION.SDK_INT >= 33)
        arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
    else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = it[perms[0]] == true
    }
    LaunchedEffect(Unit) { ask.launch(perms) }
    LaunchedEffect(granted) {
        if (granted) {
            screen.local = withContext(Dispatchers.IO) { loadLocal(ctx) }
            store.localTracks = screen.local
        }
    }
    LaunchedEffect(Unit) { while (true) { deck.tick(); delay(150) } }

    val bgLayer = rememberGraphicsLayer()
    val sceneLayer = rememberGraphicsLayer()

    CompositionLocalProvider(
        LocalTime provides clock,
        LocalGlass provides GlassStyle(store.blur, store.refraction, store.tint),
        LocalColorArt provides store.colorArt
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Box(Modifier.fillMaxSize().backdropSource(sceneLayer)) {
                LiveBackground(store.background, Modifier.fillMaxSize().backdropSource(bgLayer, cache = true))
                CompositionLocalProvider(LocalBackdrop provides bgLayer) {
                    Box(Modifier.fillMaxSize().statusBarsPadding()) {
                        if (settings) Settings(screen, store, deck) { settings = false }
                        else when (tab) {
                            0 -> Home(screen, store, deck) { settings = true }
                            1 -> FeedScreen(screen, store, deck)
                            2 -> SearchScreen(screen, store, deck)
                            else -> Library(screen, store, deck)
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
                        Column(Modifier.fillMaxWidth().liquidGlass(36.dp).clickable { open = true }.padding(9.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Art(t.art, Modifier.size(50.dp).clip(CircleShape))
                                Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
                                    Label(t.title, 15, weight = FontWeight.SemiBold); Label(t.artist, 12, Dim)
                                }
                                GlassButton(if (deck.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, 46.dp, "Пауза или играть") { deck.toggle() }
                                Spacer(Modifier.width(8.dp))
                                GlassButton(Icons.Rounded.SkipNext, 46.dp, "Следующий") { deck.next() }
                            }
                            val frac = if (deck.duration > 0) (deck.position.toFloat() / deck.duration).coerceIn(0f, 1f) else 0f
                            Box(Modifier.padding(start = 24.dp, end = 24.dp, top = 7.dp).fillMaxWidth().height(2.dp).background(Color.White.copy(.15f))) {
                                Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Color.White))
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth().height(68.dp).liquidGlass(34.dp).padding(6.dp)) {
                        val w = maxWidth / 4
                        val x by animateDpAsState(w * tab, spring(.6f, 320f), label = "drop")
                        Box(Modifier.offset(x = x).width(w).fillMaxHeight().clip(CircleShape).background(Color.White.copy(.22f)))
                        Row(Modifier.fillMaxSize()) {
                            listOf(Icons.Rounded.Home to "Главная", Icons.Rounded.DynamicFeed to "Лента",
                                Icons.Rounded.Search to "Поиск", Icons.Rounded.LibraryMusic to "Коллекция").forEachIndexed { i, (icon, name) ->
                                Column(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).clickable { tab = i; settings = false },
                                    Arrangement.Center, Alignment.CenterHorizontally) {
                                    Icon(icon, null, tint = Color.White)
                                    Label(name, 11, weight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(open && deck.current != null,
                enter = slideInVertically(spring(.82f, 280f)) { it }, exit = slideOutVertically { it }) {
                NowPlaying(deck, store) { open = false }
            }
            BackHandler(settings && !open) { settings = false }
            BackHandler(open) { open = false }
        }
    }
}
