package dev.rusonix.library

import android.content.Context
import android.net.Uri
import com.mpatric.mp3agic.ID3v22Tag
import com.mpatric.mp3agic.ID3v24Tag
import com.mpatric.mp3agic.Mp3File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

class Mp3Export(private val context: Context) {
    suspend fun write(track: Track, destination: Uri) = withContext(Dispatchers.IO) {
        require(extensionFor(track.mime) == "mp3") { "Choose an MP3 file to embed track details." }
        val original = File.createTempFile("rusonix-tags-source-", ".mp3", context.cacheDir)
        var tagged: File? = null
        try {
            val copy = File.createTempFile("rusonix-tags-copy-", ".mp3", context.cacheDir)
            tagged = copy
            val input = context.contentResolver.openInputStream(track.uri) ?: error("Could not open the MP3.")
            input.use { stream ->
                original.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var bytes = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = stream.read(buffer)
                        if (read < 0) break
                        bytes += read
                        require(bytes <= 250_000_000L) { "Embedded tag export supports MP3s up to 250 MB." }
                        output.write(buffer, 0, read)
                    }
                }
            }
            val mp3 = Mp3File(original.path)
            val tag = mp3.id3v2Tag ?: ID3v24Tag().also { mp3.id3v2Tag = it }
            require(tag !is ID3v22Tag) { "This MP3 uses legacy ID3v2.2 tags. Use original export to keep them." }
            tag.title = track.title
            if (track.artist.isBlank()) tag.clearFrameSet("TPE1") else tag.artist = track.artist
            if (track.album.isBlank()) tag.clearFrameSet("TALB") else tag.album = track.album
            mp3.id3v1Tag?.let {
                it.title = track.title
                it.artist = track.artist
                it.album = track.album
            }
            mp3.save(copy.path)
            LocalLibrary(context).copy(Uri.fromFile(copy), destination)
        } finally {
            original.delete()
            tagged?.delete()
        }
    }
}
