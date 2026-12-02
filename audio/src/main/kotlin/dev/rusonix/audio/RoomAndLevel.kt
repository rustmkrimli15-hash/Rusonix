package dev.rusonix.audio

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** Small diffuse room with damped, staggered reflections. One state bank per output channel. */
class RoomAndLevel(private val sampleRate: Int, channels: Int) {
    private val room = Array(channels) { channel ->
        intArrayOf(31, 43, 59).map { time -> Delay((sampleRate * (time + channel * 3) / 1000).coerceAtLeast(1)) }
    }
    private val powerSmoothing = (1.0 - exp(-1.0 / (sampleRate * 0.6))).toFloat()
    private val gainSmoothing = (1.0 - exp(-1.0 / (sampleRate * 0.15))).toFloat()
    private var power = 0f
    private var gain = 1f
    private var roomMix = 0f

    /** Update once per frame so all channels retain the same level adjustment. */
    fun beginFrame(peak: Float, level: Boolean, wet: Float) {
        power += (peak * peak - power) * powerSmoothing
        val target = if (level && power > 0.0001f) (0.16f / sqrt(power)).coerceIn(0.4f, 2f) else 1f
        gain += (target - gain) * gainSmoothing
        roomMix += (wet.coerceIn(0f, 0.65f) - roomMix) * gainSmoothing
    }

    fun apply(input: Float, channel: Int): Float {
        val dry = input * gain
        var reflected = 0f
        for (delay in room[channel]) reflected += delay.process(dry)
        return dry + reflected * (roomMix / 3f)
    }

    private class Delay(length: Int) {
        private val samples = FloatArray(length)
        private var cursor = 0
        private var damped = 0f

        fun process(input: Float): Float {
            val echo = samples[cursor]
            damped += (echo - damped) * 0.52f
            samples[cursor] = input + damped * 0.48f
            cursor++
            if (cursor == samples.size) cursor = 0
            return echo
        }
    }
}

fun preventClipping(sample: Float): Float {
    val knee = 0.9f
    val amplitude = abs(sample)
    if (amplitude <= knee) return sample
    val above = amplitude - knee
    val limited = knee + 0.1f * (above / (above + 0.1f))
    return if (sample < 0) -limited else limited
}
