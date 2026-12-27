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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL

val Dim = Color.White.copy(.55f)
val LocalColorArt = compositionLocalOf { false }
private val gray = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
private val artCache = LruCache<String, ImageBitmap>(80)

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
    else Box(modifier.background(Brush.linearGradient(listOf(Color(0xFF555555), Color(0xFF151515)))), Alignment.Center) {
        Icon(Icons.Rounded.MusicNote, null, tint = Dim)
    }
}

@Composable
fun Label(text: String, size: Int = 16, color: Color = Color.White, weight: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier) =
    Text(text, modifier, color = color, fontSize = size.sp, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** Нажатие «продавливает» элемент, как каплю */
@Composable
fun Modifier.squish(onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) .9f else 1f, spring(.4f, 500f), label = "squish")
    return scale(s).clickable(interactionSource = source, indication = null, onClick = onClick)
}

@Composable
fun GlassButton(icon: ImageVector, size: Dp, description: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.size(size).squish(onClick).liquidGlass(size / 2, .5f), Alignment.Center) {
        Icon(icon, description, Modifier.size(size * .5f), tint = Color.White)
    }
}

/** Лёгкое «матовое стекло» для списков: без шейдера, чтобы скролл не тормозил */
fun Modifier.frost(radius: Dp) = clip(RoundedCornerShape(radius))
    .background(Brush.linearGradient(listOf(Color.White.copy(.16f), Color.White.copy(.06f))))
    .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(.35f), Color.Transparent, Color.White.copy(.14f))), RoundedCornerShape(radius))

@Composable
fun Chips(items: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        items.forEachIndexed { i, name ->
            Box(Modifier.clip(CircleShape).background(Color.White.copy(if (i == selected) .95f else .12f))
                .clickable { onSelect(i) }.padding(horizontal = 16.dp, vertical = 9.dp)) {
                Label(name, 14, if (i == selected) Color.Black else Color.White, FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun TrackRow(t: Track, store: Store, deck: Deck, onClick: () -> Unit) {
    val active = deck.current?.key == t.key
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(Color.White.copy(if (active) .18f else 0f))
            .clickable(onClick = onClick).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Art(t.art, Modifier.size(54.dp).clip(RoundedCornerShape(16.dp)))
        Column(Modifier.padding(horizontal = 14.dp).weight(1f)) {
            Label(t.title, 16, weight = FontWeight.SemiBold)
            Label(t.artist, 13, Dim)
        }
        if (active) Icon(Icons.Rounded.GraphicEq, "Играет", tint = Color.White)
        Icon(
            if (store.liked(t)) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Лайк",
            Modifier.clip(CircleShape).clickable { store.toggleLike(t) }.padding(8.dp).size(22.dp),
            tint = if (store.liked(t)) Color.White else Dim
        )
    }
}

fun share(ctx: Context, t: Track) {
    val text = t.sc ?: "${t.artist} — ${t.title}"
    ctx.startActivity(Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Поделиться"))
}

fun time(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
