package dev.rusonix.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import dev.rusonix.audio.AudioSettings
import dev.rusonix.audio.BinauralConvolver
import dev.rusonix.audio.Equalizer
import dev.rusonix.audio.HrirGrid
import dev.rusonix.audio.SpatialPosition
import dev.rusonix.audio.RoomAndLevel
import dev.rusonix.audio.preventClipping
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

data class AudioSignal(val sampleRate: Int, val waveform: FloatArray, val peak: Float, val channels: Int)

object PlaybackDsp {
    val settings = MutableStateFlow(AudioSettings())
    val profile = MutableStateFlow("Personal")
    val quality = MutableStateFlow<String?>(null)
    private val mutableSignal = MutableStateFlow<AudioSignal?>(null)
    val signal = mutableSignal.asStateFlow()

    internal fun publish(signal: AudioSignal?) {
        mutableSignal.value = signal
    }
}

@UnstableApi
internal class PcmProcessor(
    private val grid: HrirGrid?,
    private val settings: () -> AudioSettings,
    private val onSignal: ((AudioSignal?) -> Unit)? = null,
) : BaseAudioProcessor() {
    private var eq: Equalizer? = null
    private var master: RoomAndLevel? = null
    private var frame = FloatArray(0)
    private var convolver: BinauralConvolver? = null
    private var position: SpatialPosition? = null
    private val waveform = FloatArray(256)
    private var waveformIndex = 0
    private var elapsedFrames = 0
    private var peak = 0f

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioFormat.NOT_SET
        return if (grid != null && inputAudioFormat.channelCount == 1 &&
            inputAudioFormat.sampleRate in 8000..192000
        ) AudioFormat(inputAudioFormat.sampleRate, 2, inputAudioFormat.encoding) else inputAudioFormat
    }

    override fun onFlush() {
        val format = inputAudioFormat
        eq = if (format == AudioFormat.NOT_SET) null else Equalizer(format.sampleRate, format.channelCount)
        convolver = if (grid != null && format.channelCount in 1..2 && format.sampleRate in 8000..192000) {
            BinauralConvolver(format.sampleRate, ceil(192 * format.sampleRate / 44100.0).toInt())
        } else null
        master = if (format == AudioFormat.NOT_SET) null
            else RoomAndLevel(format.sampleRate, outputAudioFormat.channelCount)
        frame = FloatArray(outputAudioFormat.channelCount.coerceAtLeast(0))
        position = null
        elapsedFrames = 0
        waveformIndex = 0
        waveform.fill(0f)
        peak = 0f
        onSignal?.invoke(null)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val format = inputAudioFormat
        val filter = eq ?: return
        val audioSettings = settings()
        val spatial = convolver
        filter.update(audioSettings)
        if (spatial != null && position != audioSettings.spatial) {
            position = audioSettings.spatial
            spatial.setFilter(
                if (audioSettings.spatial.enabled) grid?.filters(audioSettings.spatial, format.sampleRate) else null
            )
        }
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        val frames = input.remaining() / format.bytesPerFrame
        val output = replaceOutputBuffer(frames * outputAudioFormat.bytesPerFrame)
        val effects = master ?: return
        while (input.remaining() >= format.bytesPerFrame) {
            if (spatial == null) {
                for (channel in 0 until format.channelCount) {
                    frame[channel] = filter.process(input.short / 32768f, channel)
                }
            } else {
                val left = filter.process(input.short / 32768f, 0)
                val right = if (format.channelCount == 1) left else filter.process(input.short / 32768f, 1)
                spatial.process(left, right)
                frame[0] = spatial.left
                frame[1] = spatial.right
            }
            var inputPeak = 0f
            for (sample in frame) inputPeak = maxOf(inputPeak, abs(sample))
            effects.beginFrame(inputPeak, audioSettings.level, audioSettings.room)
            var preLimit = 0f
            var visual = 0f
            for (channel in frame.indices) {
                val processed = effects.apply(frame[channel], channel)
                preLimit = maxOf(preLimit, abs(processed))
                val sample = if (audioSettings.protect) preventClipping(processed) else processed
                if (abs(sample) > abs(visual)) visual = sample
                output.putShort(pcm(sample))
            }
            measure(visual, preLimit, format)
        }
        output.flip()
    }

    private fun measure(sample: Float, amplitude: Float, format: AudioFormat) {
        val consumer = onSignal ?: return
        waveform[waveformIndex] = sample.coerceIn(-1f, 1f)
        waveformIndex = (waveformIndex + 1) % waveform.size
        peak = maxOf(peak, amplitude)
        elapsedFrames++
        if (elapsedFrames >= format.sampleRate / 25) {
            consumer(
                AudioSignal(
                    format.sampleRate, FloatArray(waveform.size) { waveform[(waveformIndex + it) % waveform.size] },
                    peak, format.channelCount,
                )
            )
            peak = 0f
            elapsedFrames = 0
        }
    }

    private fun pcm(sample: Float): Short =
        (sample.coerceIn(-1f, 32767f / 32768) * 32768f).roundToInt().toShort()
}
