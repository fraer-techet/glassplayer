package com.p1dor.glass

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Ловит удары бочки: ищет резкие скачки баса относительно последней секунды.
 * Время считается по «часам воспроизведения», которые стоят на паузе.
 */
object Beat : TeeAudioProcessor.AudioBufferSink {
    private class Point(val at: Long, val level: Float)
    private val queue = ArrayDeque<Point>()
    private var rate = 44100
    private var channels = 2
    private var encoding = C.ENCODING_PCM_16BIT
    private var low1 = 0f
    private var low2 = 0f
    private var sum = 0f
    private var count = 0
    private val history = FloatArray(86) // ~1,3 секунды
    private var slot = 0
    private var previous = 0f
    private var loud = .05f
    private var strongest = .01f
    private var quiet = 0
    private var next = 0L
    private var pausedTotal = 0L
    private var pausedAt = SystemClock.elapsedRealtime()
    private var playing = false
    @Volatile var speed = 1f
    @Volatile var delayMs = 150L

    private fun clock() = (if (playing) SystemClock.elapsedRealtime() else pausedAt) - pausedTotal

    @Synchronized override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        rate = sampleRateHz; channels = channelCount; this.encoding = encoding
        queue.clear(); next = 0; sum = 0f; count = 0; low1 = 0f; low2 = 0f; previous = 0f
    }

    @Synchronized override fun handleBuffer(buffer: ByteBuffer) {
        if (encoding != C.ENCODING_PCM_16BIT || channels < 1) return
        val data = buffer.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN)
        val chunk = rate / 66 // около 15 мс
        val alpha = (2 * 3.14159f * 140f / rate).coerceAtMost(1f)
        while (data.remaining() >= channels * 2) {
            var mono = 0f
            repeat(channels) { mono += data.short / 32768f }
            low1 += alpha * (mono / channels - low1)
            low2 += alpha * (low1 - low2)
            sum += low2 * low2
            if (++count >= chunk) {
                val energy = sqrt(sum / count)
                val rise = (energy - previous).coerceAtLeast(0f)
                previous = energy
                val usual = history.average().toFloat()
                history[slot] = rise; slot = (slot + 1) % history.size
                loud = maxOf(energy, loud * .998f, .02f)
                strongest = maxOf(rise, strongest * .995f, .006f)
                quiet++
                val hit = quiet >= 11 && rise > usual * 1.8f + strongest * .18f && energy > loud * .25f
                val level = if (hit) { quiet = 0; .6f + .4f * (rise / strongest) } else energy / loud * .16f
                next = maxOf(next, clock())
                queue.addLast(Point(next, level))
                next += (15 / speed).toLong()
                if (queue.size > 1200) queue.removeFirst()
                sum = 0f; count = 0
            }
        }
    }

    @Synchronized fun setPlaying(value: Boolean) {
        if (value == playing) return
        val now = SystemClock.elapsedRealtime()
        if (value) pausedTotal += now - pausedAt else pausedAt = now
        playing = value
    }

    /** Самый сильный удар с прошлого кадра: так короткие биты не теряются */
    @Synchronized fun level(): Float {
        val now = clock() - delayMs
        var max = 0f
        while (queue.isNotEmpty() && queue.first().at <= now) max = maxOf(max, queue.removeFirst().level)
        return max
    }
}
