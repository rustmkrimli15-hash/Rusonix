package dev.rusonix.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import dev.rusonix.audio.AudioSettings
import dev.rusonix.library.LocalLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@UnstableApi
class AudioExport(private val context: Context) {
    suspend fun render(
        source: Uri, target: Uri, startMs: Long, endMs: Long, effects: AudioSettings?,
    ) {
        require(startMs >= 0 && endMs > startMs) { "Choose a valid start and end time." }
        val temporary = withContext(Dispatchers.IO) {
            File.createTempFile("rusonix-export-", ".m4a", context.cacheDir)
        }
        try {
            val grid = if (effects?.spatial?.enabled == true) withContext(Dispatchers.IO) { loadHrir(context) } else null
            withContext(Dispatchers.Main.immediate) {
                suspendCancellableCoroutine { continuation ->
                    val media = MediaItem.Builder().setUri(source).setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs)
                            .setEndPositionMs(endMs).build()
                    ).build()
                    val edit = EditedMediaItem.Builder(media).setRemoveVideo(true)
                    if (effects != null) {
                        edit.setEffects(Effects(listOf(PcmProcessor(grid, { effects })), emptyList()))
                    }
                    val transformer = Transformer.Builder(context).setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                if (continuation.isActive) continuation.resume(Unit)
                            }

                            override fun onError(
                                composition: Composition, exportResult: ExportResult, exportException: ExportException,
                            ) {
                                if (continuation.isActive) continuation.resumeWithException(
                                    IllegalStateException("Could not encode this file as AAC.", exportException)
                                )
                            }
                        }).build()
                    val handler = android.os.Handler(transformer.applicationLooper)
                    continuation.invokeOnCancellation { handler.post { transformer.cancel() } }
                    transformer.start(edit.build(), temporary.path)
                }
            }
            LocalLibrary(context).copy(Uri.fromFile(temporary), target)
        } finally {
            temporary.delete()
        }
    }
}
