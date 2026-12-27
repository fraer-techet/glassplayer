package com.p1dor.glass

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Слушает звук прямо внутри плеера (микрофон и разрешения не нужны).
 * Звук обрабатывается чуть раньше, чем слышен, поэтому значения складываются в очередь по времени.
 */
object Beat : TeeAudioProcessor.AudioBufferSink {
    private class Point(var at: Long, val level: Float)
    private val queue = ArrayDeque<Point>()
    private var rate = 44100
    private var channels = 2
    private var encoding = C.ENCODING_PCM_16BIT
    private var low = 0f
    private var sum = 0f
    private var count = 0
    private var peak = .05f
    private var average = 0f
    private var next = 0L
    private var pausedAt = 0L
    private var last = 0f
    @Volatile var speed = 1f

    @Synchronized override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        rate = sampleRateHz; channels = channelCount; this.encoding = encoding
        queue.clear(); next = 0; sum = 0f; count = 0; low = 0f; last = 0f
    }

    @Synchronized override fun handleBuffer(buffer: ByteBuffer) {
        if (encoding != C.ENCODING_PCM_16BIT || channels < 1) return
        val data = buffer.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)
        val chunk = rate / 33 // около 30 мс
        val alpha = (2 * 3.14159f * 150f / rate).coerceAtMost(1f) // оставляем только бас
        while (data.remaining() >= channels * 2) {
            var mono = 0f
            repeat(channels) { mono += data.short / 32768f }
            low += alpha * (mono / channels - low)
            sum += low * low
            if (++count >= chunk) {
                val rms = sqrt(sum / count)
                peak = maxOf(rms, peak * .995f, .02f)
                val hit = ((rms - average) / peak).coerceIn(0f, 1f)
                average += (rms - average) * .12f
                val level = (rms / peak * .35f + hit * .9f).coerceIn(0f, 1f)
                next = maxOf(next, SystemClock.elapsedRealtime())
                queue.addLast(Point(next, level))
                next += (30 / speed).toLong()
                if (queue.size > 400) queue.removeFirst()
                sum = 0f; count = 0
            }
        }
    }

    @Synchronized fun setPlaying(playing: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!playing) pausedAt = now
        else if (pausedAt > 0) {
            val shift = now - pausedAt
            queue.forEach { it.at += shift }
            next += shift; pausedAt = 0
        }
    }

    /** Громкость баса, который звучит прямо сейчас: 0..1 */
    @Synchronized fun level(): Float {
        val now = SystemClock.elapsedRealtime()
        while (queue.isNotEmpty() && queue.first().at <= now) last = queue.removeFirst().level
        return last
    }
}
