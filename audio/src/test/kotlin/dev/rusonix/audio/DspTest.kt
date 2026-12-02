package dev.rusonix.audio

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DspTest {
    @Test fun flatSignalPassesThroughAndPreampScalesIt() {
        val equalizer = Equalizer(44100, 2)
        equalizer.update(AudioSettings())
        assertEquals(0.25f, equalizer.process(0.25f, 0), 0.00001f)
        equalizer.update(AudioSettings(gain = -6f))
        assertEquals(0.125297f, equalizer.process(0.25f, 1), 0.00001f)
        assertEquals(2f, AudioSettings(pitch = 12f).pitchRatio, 0.00001f)
    }

    @Test fun bassShelfRaisesLowFrequenciesWithoutRaisingTreble() {
        fun rms(frequency: Int): Float {
            val equalizer = Equalizer(48_000, 1)
            equalizer.update(AudioSettings(bass = 10f))
            var energy = 0f
            for (index in 0 until 48_000) {
                val input = 0.1f * sin(2 * PI * frequency * index / 48_000).toFloat()
                val output = equalizer.process(input, 0)
                if (index >= 24_000) energy += output * output
            }
            return sqrt(energy / 24_000)
        }
        assertTrue(rms(35) > rms(3500) * 2.8f)
        assertEquals(0.07071f, rms(3500), 0.001f)
    }

    @Test fun hrirInterpolationRespectsRotationSeamAndDistance() {
        val grid = grid()
        val seam = grid.filters(SpatialPosition(azimuth = -1f), 48_000)
        val same = grid.filters(SpatialPosition(azimuth = 359f), 48_000)
        assertEquals(seam.left[0], same.left[0], 0.00001f)
        val far = grid.filters(SpatialPosition(azimuth = -1f, distance = 2f), 48_000)
        assertEquals(seam.right[0] / 2, far.right[0], 0.00001f)
        assertTrue(seam.left[0] != seam.right[0])
    }

    @Test fun convolverKeepsEarSpecificDelaysAndCanReturnToStereo() {
        val convolver = BinauralConvolver(1000, 4)
        val first = StereoImpulse(floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 0.5f, 0f))
        val second = StereoImpulse(floatArrayOf(0f, 1f, 0f), floatArrayOf(0.5f, 0f, 0f))
        convolver.setFilter(first)
        convolver.setFilter(second)
        repeat(40) { convolver.process(0f, 0f) }

        convolver.process(1f, 1f)
        assertEquals(0f, convolver.left, 0.00001f)
        assertEquals(0.5f, convolver.right, 0.00001f)
        convolver.process(0f, 0f)
        assertEquals(1f, convolver.left, 0.00001f)
        assertEquals(0f, convolver.right, 0.00001f)

        convolver.setFilter(null)
        repeat(25) { convolver.process(0f, 0f) }
        convolver.process(0.75f, -0.25f)
        assertEquals(0.75f, convolver.left, 0.00001f)
        assertEquals(-0.25f, convolver.right, 0.00001f)
    }

    @Test fun responseGraphAgreesWithTheConfiguredFilter() {
        val flat = equalizerResponse(AudioSettings(gain = -3f), 48000)
        assertTrue(flat.all { kotlin.math.abs(it.second + 3) < 0.0001 })
        val boost = equalizerResponse(AudioSettings(bands = listOf(0f, 0f, 9f, 0f, 0f)), 48000)
        val peak = boost.maxBy { it.second }
        assertTrue(peak.first in 850.0..970.0)
        assertTrue(peak.second > 8.7)
    }

    @Test fun roomAddsAnAudibleTailAndLimiterPreservesQuietAudio() {
        val effects = RoomAndLevel(48000, 1)
        repeat(24000) {
            effects.beginFrame(0f, level = false, wet = 0.65f)
            effects.apply(0f, 0)
        }
        effects.beginFrame(0.6f, level = false, wet = 0.65f)
        assertEquals(0.6f, effects.apply(0.6f, 0), 0.0001f)
        var peak = 0f
        repeat(4800) {
            effects.beginFrame(0f, level = false, wet = 0.65f)
            peak = maxOf(peak, effects.apply(0f, 0))
        }
        assertTrue(peak > 0.05f)
        assertEquals(0.4f, preventClipping(0.4f), 0f)
        assertTrue(preventClipping(5f) < 1f && preventClipping(-5f) > -1f)
    }

    @Test fun adaptiveLevelReducesSustainedPeaksWithSmoothGain() {
        val effects = RoomAndLevel(48000, 1)
        effects.beginFrame(0.8f, level = true, wet = 0f)
        assertEquals(0.8f, effects.apply(0.8f, 0), 0.001f)
        var output = 0f
        repeat(144000) {
            effects.beginFrame(0.8f, level = true, wet = 0f)
            output = effects.apply(0.8f, 0)
        }
        assertTrue(output in 0.30f..0.34f)
    }

    private fun grid(): HrirGrid {
        val raw = ByteArrayOutputStream()
        DataOutputStream(raw).use { out ->
            intArrayOf(0x52485249, 44100, 3, 4, 2, -40, 90).forEach(out::writeInt)
            repeat(8) { index ->
                floatArrayOf(0.9f + index * 0.02f, 0f, 0f, 0.4f + index * 0.02f, 0f, 0f).forEach(out::writeFloat)
            }
        }
        return HrirGrid.read(ByteArrayInputStream(raw.toByteArray()))
    }
}
