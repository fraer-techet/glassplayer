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

@Composable
fun rememberClock(): State<Float> = produceState(0f) {
    val start = withFrameNanos { it }
    while (true) withFrameNanos { value = (it - start) / 1e9f }
}

/** Рисует содержимое и заодно записывает его в слой, чтобы стекло могло его преломлять */
fun Modifier.backdropSource(layer: GraphicsLayer) = drawWithContent {
    layer.record { this@drawWithContent.drawContent() }
    drawLayer(layer)
}

private const val LENS = """
uniform shader content;
uniform float2 res;
uniform float radius;
uniform float bezel;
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
    float2 uv = clamp(c - n * e * e * bezel * 1.4, float2(0.0), res);
    half3 col = content.eval(uv).rgb;
    float lum = dot(col, half3(0.299, 0.587, 0.114));
    float2 light = float2(cos(time * 0.6), sin(time * 0.6));
    float spec = pow(e, 4.0) * pow(abs(dot(n, light)), 2.0);
    float sheen = smoothstep(0.08, 0.0, abs((c.x + c.y) / (res.x + res.y) - fract(time * 0.07) * 2.0 + 0.5));
    return half4(half3(lum * 1.08 + spec * 0.55 + sheen * 0.05), 1.0);
}
"""

@Composable
fun Modifier.liquidGlass(radius: Dp = 28.dp, blur: Float = 14f, tint: Float = 0.09f): Modifier {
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
            val blurFx = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
            val fx = if (Build.VERSION.SDK_INT >= 33 && shader != null) {
                shader.setFloatUniform("res", size.width, size.height)
                shader.setFloatUniform("radius", r)
                shader.setFloatUniform("bezel", (size.minDimension * 0.32f).coerceAtMost(28.dp.toPx()))
                shader.setFloatUniform("time", t)
                RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"), blurFx)
            } else blurFx
            glass.renderEffect = fx.asComposeRenderEffect()
            glass.record { translate(-pos.x, -pos.y) { drawLayer(backdrop) } }
            clipPath(path) { drawLayer(glass) }
        }
        drawRoundRect(Color.White.copy(alpha = tint), cornerRadius = corner)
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

private const val FLUID = """
uniform float2 res;
uniform float time;
float blob(float2 p, float2 c, float r) { return r * r / max(dot(p - c, p - c), 0.0001); }
half4 main(float2 xy) {
    float2 p = (xy - res * 0.5) / res.x;
    float h = res.y / res.x;
    float t = time * 0.22;
    p += 0.04 * float2(sin(p.y * 7.0 + t * 3.0), cos(p.x * 6.0 - t * 2.0));
    float f = blob(p, float2(sin(t) * 0.35, cos(t * 0.8) * h * 0.34), 0.19)
            + blob(p, float2(cos(t * 1.3) * 0.4, sin(t * 0.7) * h * 0.4), 0.16)
            + blob(p, float2(sin(t * 0.6 + 2.0) * 0.3, sin(t * 1.1) * h * 0.25), 0.13);
    float body = smoothstep(0.9, 1.15, f);
    float rim = smoothstep(0.2, 0.0, abs(f - 1.05));
    float shade = 0.5 + 0.5 * sin(f * 2.2 - t * 4.0);
    float v = body * (0.10 + 0.38 * shade) + rim * 0.55;
    return half4(half3(v), 1.0);
}
"""

/** Живой ч/б фон: жидкие «капли хрома» */
@Composable
fun FluidBackground(modifier: Modifier) {
    val time = LocalTime.current
    val shader = remember { if (Build.VERSION.SDK_INT >= 33) RuntimeShader(FLUID) else null }
    Canvas(modifier) {
        val t = time.value
        drawRect(Color.Black)
        if (Build.VERSION.SDK_INT >= 33 && shader != null) {
            shader.setFloatUniform("res", size.width, size.height)
            shader.setFloatUniform("time", t)
            drawRect(ShaderBrush(shader))
        } else {
            val c = Offset(size.width * (.5f + .3f * sin(t * .3f)), size.height * (.35f + .2f * cos(t * .2f)))
            drawCircle(Brush.radialGradient(listOf(Color.Gray, Color.Transparent), c, size.width), size.width, c)
        }
    }
}
