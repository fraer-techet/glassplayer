package com.p1dor.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/** Что лежит «под стеклом» */
val LocalBackdrop = compositionLocalOf<GraphicsLayer?> { null }
/** Общие часы для всех шейдеров */
val LocalTime = compositionLocalOf<State<Float>> { mutableFloatStateOf(0f) }

class GlassStyle(val blur: Float = 16f, val refraction: Float = 1.4f, val tint: Float = .08f)
val LocalGlass = compositionLocalOf { GlassStyle() }

/** ~30 кадров в секунду: плавно и не жрёт батарею */
@Composable
fun rememberClock(animate: Boolean): State<Float> = produceState(0f, animate) {
    if (!animate) return@produceState
    var last = 0L
    while (true) withFrameNanos {
        if (it - last > 32_000_000L) {
            if (last != 0L) value += (it - last) / 1e9f
            last = it
        }
    }
}

/** Рисует содержимое и заодно записывает его в слой, чтобы стекло могло его преломлять */
fun Modifier.backdropSource(layer: GraphicsLayer, cache: Boolean = false) = drawWithContent {
    if (cache) layer.compositingStrategy = CompositingStrategy.Offscreen
    layer.record { this@drawWithContent.drawContent() }
    drawLayer(layer)
}

private const val LENS = """
uniform shader content;
uniform float2 res;
uniform float radius;
uniform float bezel;
uniform float power;
uniform float time;

float sdf(float2 p) {
    float2 q = abs(p) - res * 0.5 + radius;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
}
half4 main(float2 c) {
    float2 p = c - res * 0.5;
    float d = sdf(p);
    float e = clamp(1.0 + d / bezel, 0.0, 1.0);
    float2 g = float2(sdf(p + float2(1, 0)) - sdf(p - float2(1, 0)),
                      sdf(p + float2(0, 1)) - sdf(p - float2(0, 1)));
    float2 n = g / max(length(g), 0.001);
    float2 uv = clamp(c - n * e * e * bezel * power, float2(0.0), res);
    half3 col = content.eval(uv).rgb;
    float lum = dot(col, half3(0.299, 0.587, 0.114));
    float2 light = float2(cos(time * 0.6), sin(time * 0.6));
    float spec = pow(e, 4.0) * pow(abs(dot(n, light)), 2.0);
    float sheen = smoothstep(0.08, 0.0, abs((c.x + c.y) / (res.x + res.y) - fract(time * 0.07) * 2.0 + 0.5));
    float top = (1.0 - smoothstep(0.0, 0.45, c.y / res.y)) * 0.05;
    float inner = smoothstep(0.55, 1.0, e) * 0.07;
    half3 rich = mix(half3(lum), col, 1.55);
    return half4(rich * 1.08 + half3(spec * 0.6 + sheen * 0.05 + top + inner), 1.0);
}
"""

@Composable
fun Modifier.liquidGlass(radius: Dp = 28.dp, frost: Float = 1f): Modifier {
    val style = LocalGlass.current
    val backdrop = LocalBackdrop.current
    val time = LocalTime.current
    val glass = rememberGraphicsLayer()
    var pos by remember { mutableStateOf(Offset.Zero) }
    val shader = remember { if (Build.VERSION.SDK_INT >= 33) RuntimeShader(LENS) else null }

    return onGloballyPositioned { pos = it.positionInRoot() }.drawWithContent {
        val t = time.value
        val r = radius.toPx().coerceAtMost(size.minDimension / 2f)
        val corner = CornerRadius(r)
        val path = Path().apply { addRoundRect(RoundRect(size.toRect(), corner)) }
        if (backdrop != null && size.minDimension > 0f) {
            val b = (style.blur * frost).coerceAtLeast(.5f)
            val blurFx = RenderEffect.createBlurEffect(b, b, Shader.TileMode.CLAMP)
            val fx = if (Build.VERSION.SDK_INT >= 33 && shader != null) {
                shader.setFloatUniform("res", size.width, size.height)
                shader.setFloatUniform("radius", r)
                shader.setFloatUniform("bezel", (size.minDimension * 0.32f).coerceAtMost(28.dp.toPx()))
                shader.setFloatUniform("time", t)
                shader.setFloatUniform("power", style.refraction)
                RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"), blurFx)
            } else blurFx
            glass.renderEffect = fx.asComposeRenderEffect()
            glass.record { translate(-pos.x, -pos.y) { drawLayer(backdrop) } }
            clipPath(path) { drawLayer(glass) }
        }
        drawRoundRect(Color.White.copy(alpha = style.tint), cornerRadius = corner)
        // переливающийся кант
        val dx = cos(t * 0.5f) * size.width / 2
        val dy = sin(t * 0.5f) * size.height / 2
        drawRoundRect(
            Brush.linearGradient(
                listOf(Color.White.copy(.75f), Color.White.copy(.08f), Color.White.copy(.02f), Color.White.copy(.45f)),
                start = center + Offset(-dx - size.width / 4, -dy - size.height / 4),
                end = center + Offset(dx + size.width / 4, dy + size.height / 4)
            ),
            cornerRadius = corner, style = Stroke(1.2.dp.toPx())
        )
        drawContent()
    }
}

private const val SILK = """
uniform float2 res;
uniform float time;
float hash(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }
float noise(float2 p) {
    float2 i = floor(p); float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1, 0)), f.x), mix(hash(i + float2(0, 1)), hash(i + float2(1, 1)), f.x), f.y);
}
float fbm(float2 p) {
    float v = 0.0; float a = 0.5;
    for (int i = 0; i < 4; i++) { v += a * noise(p); p = p * 2.02 + float2(1.7, 9.2); a *= 0.5; }
    return v;
}
half4 main(float2 xy) {
    float2 p = xy / res.x * 1.3;
    float t = time * 0.05;
    float2 q = float2(fbm(p + t), fbm(p + float2(5.2, 1.3) - t));
    float f = fbm(p + 2.4 * q + float2(t, -t));
    float fold = pow(0.5 + 0.5 * sin(f * 12.0 + q.x * 5.0), 5.0);
    float v = smoothstep(0.3, 0.9, f) * 0.20 + fold * smoothstep(0.3, 0.7, f) * 0.30;
    v *= 1.0 - 0.5 * length(xy / res - 0.5);
    return half4(half3(v), 1.0);
}
"""

val backgrounds = listOf("Шёлк", "Волны", "Звёзды", "Чёрный")

@Composable
fun LiveBackground(style: Int, modifier: Modifier) {
    val time = LocalTime.current
    val shader = remember { if (Build.VERSION.SDK_INT >= 33) RuntimeShader(SILK) else null }
    Canvas(modifier) {
        val t = time.value
        drawRect(Color.Black)
        when (style) {
            0 -> if (Build.VERSION.SDK_INT >= 33 && shader != null) {
                shader.setFloatUniform("res", size.width, size.height)
                shader.setFloatUniform("time", t)
                drawRect(ShaderBrush(shader))
            } else drawRect(Brush.verticalGradient(listOf(Color(0xFF303030), Color.Black, Color(0xFF1A1A1A))))
            1 -> repeat(14) { n ->
                val path = Path()
                val base = size.height * (.25f + n * .045f)
                var x = 0f
                path.moveTo(0f, base)
                while (x <= size.width + 24f) {
                    val k = x / size.width
                    val y = base + sin(k * 4f + t * .5f + n * .35f) * size.height * .07f * sin(k * 2f + t * .2f + n * .1f)
                    path.lineTo(x, y); x += 24f
                }
                drawPath(path, Color.White.copy(.05f + n * .016f), style = Stroke(1.5.dp.toPx()))
            }
            2 -> repeat(150) { n ->
                val depth = (n % 5 + 1) / 5f
                val x = (n * 7919 % 997) / 997f * size.width
                val y = ((n * 6131 % 991) / 991f * size.height + t * 14f * depth) % size.height
                val a = depth * (.35f + .35f * sin(t * 1.5f + n))
                drawCircle(Color.White.copy(a.coerceIn(0f, 1f)), depth * 1.6.dp.toPx(), Offset(x, y))
            }
        }
    }
}
