package dev.rusonix.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

val EqFrequencies = listOf(60, 230, 910, 3600, 14000)

data class SpatialPosition(
    val enabled: Boolean = false,
    val azimuth: Float = 0f,
    val elevation: Float = 0f,
    val distance: Float = 1f,
)

data class AudioSettings(
    val bands: List<Float> = List(EqFrequencies.size) { 0f },
    val bass: Float = 0f,
    val gain: Float = 0f,
    val speed: Float = 1f,
    val pitch: Float = 0f,
    val spatial: SpatialPosition = SpatialPosition(),
    val room: Float = 0f,
    val level: Boolean = false,
    val protect: Boolean = true,
) {
    val pitchRatio get() = 2f.pow(pitch / 12f)
}

internal fun decibels(db: Float): Float = 10f.pow(db / 20f)

internal class Biquad {
    private var b0 = 1f
    private var b1 = 0f
    private var b2 = 0f
    private var a1 = 0f
    private var a2 = 0f
    private var z1 = 0f
    private var z2 = 0f
    private var active = false

    fun configure(rate: Int, frequency: Int, db: Float, shelf: Boolean = false) {
        active = abs(db) > 0.001f && frequency < rate * 0.48
        if (!active) {
            z1 = 0f
            z2 = 0f
            return
        }
        val omega = 2 * PI * frequency / rate
        val sine = sin(omega)
        val cosine = cos(omega)
        val amplitude = 10.0.pow(db / 40.0)
        if (shelf) {
            val plus = amplitude + 1
            val minus = amplitude - 1
            val beta = sqrt(2 * amplitude) * sine
            coefficients(
                amplitude * (plus - minus * cosine + beta),
                2 * amplitude * (minus - plus * cosine),
                amplitude * (plus - minus * cosine - beta),
                plus + minus * cosine + beta,
                -2 * (minus + plus * cosine),
                plus + minus * cosine - beta,
            )
        } else {
            val alpha = sine / (2 * 1.1)
            coefficients(
                1 + alpha * amplitude, -2 * cosine, 1 - alpha * amplitude,
                1 + alpha / amplitude, -2 * cosine, 1 - alpha / amplitude,
            )
        }
    }

    private fun coefficients(
        numerator0: Double, numerator1: Double, numerator2: Double,
        denominator0: Double, denominator1: Double, denominator2: Double,
    ) {
        b0 = (numerator0 / denominator0).toFloat()
        b1 = (numerator1 / denominator0).toFloat()
        b2 = (numerator2 / denominator0).toFloat()
        a1 = (denominator1 / denominator0).toFloat()
        a2 = (denominator2 / denominator0).toFloat()
    }

    fun magnitude(rate: Int, frequency: Double): Double {
        if (!active) return 1.0
        val phase = 2 * PI * frequency / rate
        val c1 = cos(phase)
        val s1 = sin(phase)
        val c2 = cos(2 * phase)
        val s2 = sin(2 * phase)
        val nr = b0 + b1 * c1 + b2 * c2
        val ni = b1 * s1 + b2 * s2
        val dr = 1 + a1 * c1 + a2 * c2
        val di = a1 * s1 + a2 * s2
        return sqrt((nr * nr + ni * ni) / (dr * dr + di * di))
    }

    fun process(input: Float): Float {
        if (!active) return input
        val output = b0 * input + z1
        z1 = b1 * input - a1 * output + z2
        z2 = b2 * input - a2 * output
        return output
    }
}

class Equalizer(private val sampleRate: Int, channels: Int) {
    private val filters = Array(channels) { Array(EqFrequencies.size + 1) { Biquad() } }
    private var gain = 1f
    private var applied: AudioSettings? = null

    fun update(settings: AudioSettings) {
        val previous = applied
        if (previous?.bands == settings.bands && previous.bass == settings.bass &&
            previous.gain == settings.gain
        ) return
        applied = settings
        gain = decibels(settings.gain)
        for (channel in filters) {
            for (band in EqFrequencies.indices) {
                channel[band].configure(sampleRate, EqFrequencies[band], settings.bands[band])
            }
            channel.last().configure(sampleRate, 115, settings.bass, shelf = true)
        }
    }

    fun process(sample: Float, channel: Int): Float {
        var output = sample * gain
        for (filter in filters[channel]) output = filter.process(output)
        return output
    }
}


/** The same filters as playback, sampled at logarithmically spaced frequencies. */
fun equalizerResponse(settings: AudioSettings, rate: Int, points: Int = 96): List<Pair<Double, Double>> {
    val filters = EqFrequencies.mapIndexed { index, frequency ->
        Biquad().apply { configure(rate, frequency, settings.bands[index]) }
    } + Biquad().apply { configure(rate, 115, settings.bass, shelf = true) }
    val upper = minOf(20_000.0, rate * 0.48)
    return List(points) { index ->
        val frequency = 20 * (upper / 20).pow(index.toDouble() / (points - 1).coerceAtLeast(1))
        val gain = filters.fold(decibels(settings.gain).toDouble()) { value, filter ->
            value * filter.magnitude(rate, frequency)
        }
        frequency to (20 * kotlin.math.log10(gain.coerceAtLeast(1e-6)))
    }
}
