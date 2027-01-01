package com.p1dor.glass

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL

val Dim = Color.White.copy(.55f)
val Red = Color(0xFFFA2D48)
val LocalColorArt = compositionLocalOf { true }
val LocalAccent = compositionLocalOf { Red }
private val gray = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
private val artCache = LruCache<String, ImageBitmap>(100)

@Composable
fun Art(src: String?, modifier: Modifier) {
    val ctx = LocalContext.current
    val colored = LocalColorArt.current
    val bmp by produceState<ImageBitmap?>(null, src) {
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
    if (b != null) Image(b, null, modifier, contentScale = ContentScale.Crop, colorFilter = if (colored) null else gray)
    else Box(modifier.background(Brush.linearGradient(listOf(Color(0xFF48484A), Color(0xFF1C1C1E)))), Alignment.Center) {
        Icon(Icons.Rounded.MusicNote, null, tint = Dim)
    }
}

@Composable
fun Label(text: String, size: Int = 16, color: Color = Color.White, weight: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier) =
    Text(text, modifier, color = color, fontSize = size.sp, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
fun Modifier.squish(onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) .92f else 1f, spring(.45f, 500f), label = "squish")
    return scale(s).clickable(interactionSource = source, indication = null, onClick = onClick)
}

@Composable
fun GlassButton(icon: ImageVector, size: Dp, description: String, modifier: Modifier = Modifier, tint: Color = Color.White, onClick: () -> Unit) {
    Box(modifier.size(size).squish(onClick).liquidGlass(size / 2, .5f), Alignment.Center) {
        Icon(icon, description, Modifier.size(size * .5f), tint = tint)
    }
}

@Composable
fun GlassPill(icon: ImageVector, text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(modifier.height(50.dp).squish(onClick).liquidGlass(25.dp, .6f), Arrangement.Center, Alignment.CenterVertically) {
        Icon(icon, null, tint = LocalAccent.current)
        Spacer(Modifier.width(8.dp))
        Label(text, 16, LocalAccent.current, FontWeight.SemiBold)
    }
}

/** Переключатель как в iOS: капля растягивается на ходу */
@Composable
fun GlassSwitch(on: Boolean, change: (Boolean) -> Unit) {
    val x by animateDpAsState(if (on) 22.dp else 0.dp, spring(.6f, 400f), label = "x")
    val w by animateDpAsState(if ((x > 2.dp) && (x < 20.dp)) 38.dp else 30.dp, label = "w")
    Box(Modifier.width(56.dp).height(32.dp).clip(CircleShape)
        .background(if (on) LocalAccent.current else Color.White.copy(.18f))
        .clickable { change(!on) }.padding(2.dp)) {
        Box(Modifier.offset(x = x.coerceAtMost(52.dp - w)).width(w).fillMaxHeight().clip(CircleShape)
            .background(Brush.verticalGradient(listOf(Color.White, Color(0xFFDDDDE2)))))
    }
}

/** Слайдер с каплей-ползунком: при касании капля вырастает и становится прозрачной */
@Composable
fun GlassSlider(value: Float, change: (Float) -> Unit, done: () -> Unit = {}) {
    val onChange by rememberUpdatedState(change)
    val onDone by rememberUpdatedState(done)
    var held by remember { mutableStateOf(false) }
    val grow by animateFloatAsState(if (held) 1.35f else 1f, spring(.5f, 400f), label = "g")
    BoxWithConstraints(Modifier.fillMaxWidth().height(40.dp)
        .pointerInput(Unit) { detectTapGestures { onChange((it.x / size.width).coerceIn(0f, 1f)); onDone() } }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(onDragStart = { held = true },
                onDragEnd = { held = false; onDone() }, onDragCancel = { held = false }
            ) { c, _ -> onChange((c.position.x / size.width).coerceIn(0f, 1f)) }
        }, Alignment.CenterStart) {
        val x = (maxWidth - 38.dp) * value.coerceIn(0f, 1f)
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Color.White.copy(.18f)))
        Box(Modifier.width(x + 19.dp).height(6.dp).clip(CircleShape).background(LocalAccent.current))
        Box(Modifier.offset(x = x).width(38.dp).height(24.dp).scale(grow).clip(CircleShape)
            .background(Color.White.copy(if (held) .22f else 1f))
            .border(1.5.dp, Brush.verticalGradient(listOf(Color.White, Color.White.copy(.25f), Color.White.copy(.7f))), CircleShape))
    }
}

/** Тонкая полоса из Apple Music: толстеет под пальцем */
@Composable
fun AppleBar(value: Float, change: (Float) -> Unit, done: (Float) -> Unit) {
    val onChange by rememberUpdatedState(change)
    val onDone by rememberUpdatedState(done)
    var drag by remember { mutableStateOf<Float?>(null) }
    val h by animateDpAsState(if (drag != null) 16.dp else 7.dp, spring(.6f, 400f), label = "h")
    val shown = drag ?: value
    Box(Modifier.fillMaxWidth().height(30.dp)
        .pointerInput(Unit) { detectTapGestures { val f = (it.x / size.width).coerceIn(0f, 1f); onChange(f); onDone(f) } }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(onDragEnd = { drag?.let { onDone(it) }; drag = null }, onDragCancel = { drag = null }
            ) { c, _ -> val f = (c.position.x / size.width).coerceIn(0f, 1f); drag = f; onChange(f) }
        }, Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(h).clip(CircleShape).background(Color.White.copy(.22f))) {
            Box(Modifier.fillMaxWidth(shown.coerceIn(0f, 1f)).fillMaxHeight().background(Color.White.copy(if (drag != null) 1f else .75f)))
        }
    }
}

@Composable
fun Segmented(items: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(40.dp).liquidGlass(20.dp, .6f).padding(3.dp)) {
        val w = maxWidth / items.size
        val x by animateDpAsState(w * selected, spring(.65f, 350f), label = "seg")
        Box(Modifier.offset(x = x).width(w).fillMaxHeight().clip(CircleShape).background(Color.White.copy(.25f)))
        Row(Modifier.fillMaxSize()) {
            items.forEachIndexed { i, name ->
                Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).clickable { onSelect(i) }, Alignment.Center) {
                    Label(name, 14, weight = FontWeight.SemiBold)
                }
            }
        }
    }
}

fun share(ctx: Context, t: Track) {
    val text = t.sc ?: "${t.artist} — ${t.title}"
    ctx.startActivity(Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Поделиться"))
}

fun time(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
