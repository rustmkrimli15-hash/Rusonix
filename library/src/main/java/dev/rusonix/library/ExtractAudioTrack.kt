package dev.rusonix.library

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Preserve the compressed audio samples when the source only offers a combined MP4. */
internal suspend fun extractAudioTrack(file: File) {
    val reader = MediaExtractor()
    val output = File.createTempFile(".download-audio-", ".partial", file.parentFile)
    try {
        reader.setDataSource(file.path)
        val index = (0 until reader.trackCount).first { reader.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        reader.selectTrack(index)
        val muxer = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val audio = muxer.addTrack(reader.getTrackFormat(index))
            muxer.start()
            val buffer = ByteBuffer.allocateDirect(1024 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                currentCoroutineContext().ensureActive()
                buffer.clear()
                val size = reader.readSampleData(buffer, 0)
                if (size < 0) break
                info.set(0, size, reader.sampleTime, if (reader.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(audio, buffer, info)
                reader.advance()
            }
            muxer.stop()
        } finally { muxer.release() }
        Files.move(output.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    } finally {
        reader.release()
        output.delete()
    }
}
