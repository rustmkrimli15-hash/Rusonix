package dev.rusonix.audio

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

class HrirGrid private constructor(
    private val sourceRate: Int,
    private val taps: Int,
    private val azimuthCount: Int,
    private val elevations: IntArray,
    private val responses: Array<FloatArray>,
) {
    fun filters(position: SpatialPosition, sampleRate: Int): StereoImpulse {
        require(sampleRate > 0)
        val circularAzimuth = ((position.azimuth % 360) + 360) % 360
        val azimuthIndex = circularAzimuth * azimuthCount / 360
        val lowAzimuth = azimuthIndex.toInt()
        val highAzimuth = (lowAzimuth + 1) % azimuthCount
        val azimuthMix = azimuthIndex - lowAzimuth
        val elevation = position.elevation.coerceIn(elevations.first().toFloat(), elevations.last().toFloat())
        val highElevation = elevations.indexOfFirst { it >= elevation }
        val lowElevation = (highElevation - 1).coerceAtLeast(0)
        val elevationMix = if (highElevation == lowElevation) 0f
        else (elevation - elevations[lowElevation]) / (elevations[highElevation] - elevations[lowElevation])
        val ratio = sourceRate.toFloat() / sampleRate
        val outputTaps = ceil(taps / ratio).toInt()
        val gain = 0.65f / position.distance.coerceIn(0.65f, 3f)
        fun ear(channel: Int): FloatArray {
            val lowerLeft = responses[(lowElevation * azimuthCount + lowAzimuth) * 2 + channel]
            val lowerRight = responses[(lowElevation * azimuthCount + highAzimuth) * 2 + channel]
            val upperLeft = responses[(highElevation * azimuthCount + lowAzimuth) * 2 + channel]
            val upperRight = responses[(highElevation * azimuthCount + highAzimuth) * 2 + channel]
            fun response(index: Int): Float {
                if (index >= taps) return 0f
                val low = mix(lowerLeft[index], lowerRight[index], azimuthMix)
                val high = mix(upperLeft[index], upperRight[index], azimuthMix)
                return mix(low, high, elevationMix)
            }
            return FloatArray(outputTaps) { index ->
                val source = index * ratio
                val base = floor(source).toInt()
                mix(response(base), response(base + 1), source - base) * ratio * gain
            }
        }
        return StereoImpulse(ear(0), ear(1))
    }

    companion object {
        fun read(stream: InputStream): HrirGrid = DataInputStream(stream.buffered()).use { input ->
            require(input.readInt() == 0x52485249) { "Invalid HRIR grid" }
            val rate = input.readInt()
            val taps = input.readInt()
            val azimuths = input.readInt()
            val rows = input.readInt()
            require(rate in 8000..192000 && taps in 1..512 && azimuths in 2..72 && rows in 2..48)
            val elevations = IntArray(rows) { input.readInt() }
            require(elevations.toList().zipWithNext().all { (a, b) -> a < b })
            val responses = Array(azimuths * rows * 2) { FloatArray(taps) { input.readFloat() } }
            require(responses.all { response -> response.all { abs(it) <= 8f } })
            HrirGrid(rate, taps, azimuths, elevations, responses)
        }
    }
}

private fun mix(a: Float, b: Float, mix: Float) = a + (b - a) * mix

class StereoImpulse(internal val left: FloatArray, internal val right: FloatArray) {
    init { require(left.isNotEmpty() && left.size == right.size) }
}

/** Causal time-domain convolution with continuous input history and an 18 ms filter crossfade. */
class BinauralConvolver(private val sampleRate: Int, maxTaps: Int) {
    private val size = Integer.highestOneBit(maxTaps - 1).let { if (it == 0) 1 else it * 2 }
    private val history = FloatArray(size * 2)
    private val mask = size - 1
    private val fadeFrames = (sampleRate * 0.018f).toInt().coerceAtLeast(1)
    private var cursor = -1
    private var from: StereoImpulse? = null
    private var to: StereoImpulse? = null
    private var pending: StereoImpulse? = null
    private var hasPending = false
    private var fade = fadeFrames

    var left: Float = 0f
        private set
    var right: Float = 0f
        private set

    fun setFilter(impulse: StereoImpulse?) {
        require(impulse == null || impulse.left.size <= size)
        if (fade < fadeFrames) {
            pending = impulse
            hasPending = true
        } else {
            startFade(impulse)
        }
    }

    private fun startFade(impulse: StereoImpulse?) {
        if (impulse == null && to == null) return
        from = to
        to = impulse
        fade = 0
    }

    fun process(dryLeft: Float, dryRight: Float) {
        cursor = (cursor + 1) and mask
        val sample = (dryLeft + dryRight) * 0.5f
        history[cursor] = sample
        history[cursor + size] = sample
        val target = to
        val wetLeft = target?.let { convolve(it.left) } ?: dryLeft
        val wetRight = target?.let { convolve(it.right) } ?: dryRight
        if (fade >= fadeFrames) {
            left = wetLeft
            right = wetRight
            return
        }
        fade++
        val blend = fade.toFloat() / fadeFrames
        val previous = from
        left = mix(previous?.let { convolve(it.left) } ?: dryLeft, wetLeft, blend)
        right = mix(previous?.let { convolve(it.right) } ?: dryRight, wetRight, blend)
        if (fade == fadeFrames) {
            from = null
            if (hasPending) {
                startFade(pending)
                pending = null
                hasPending = false
            }
        }
    }

    private fun convolve(filter: FloatArray): Float {
        var index = cursor + size
        var result = 0f
        for (coefficient in filter) result += coefficient * history[index--]
        return result
    }
}
