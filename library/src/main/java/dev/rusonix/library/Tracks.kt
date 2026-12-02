package dev.rusonix.library

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class Track(
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val mime: String,
    val source: TrackSource,
    val artwork: Uri? = null,
    val addedAt: Long = 0,
) {
    val id: String get() = uri.toString()
    val subtitle: String get() = artist.ifBlank { "Unknown artist" }
}

enum class TrackSource { DEVICE, PICKED, OFFLINE, ONLINE }

class LocalLibrary(private val context: Context) {
    private val resolver = context.contentResolver
    private val audio = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val offlineFolder: File get() = File(context.filesDir, "offline").apply { mkdirs() }

    suspend fun deviceTracks(): List<Track> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DATE_ADDED,
        )
        resolver.query(
            audio, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE",
        )?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val trackUri = ContentUris.withAppendedId(audio, id)
                    val artwork = if (Build.VERSION.SDK_INT >= 29) trackUri else
                        ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), cursor.getLong(6))
                    add(
                        Track(
                            trackUri, cleanTag(cursor.getString(1)).ifBlank { "Track $id" },
                            cleanTag(cursor.getString(2)), cleanTag(cursor.getString(3)), cursor.getLong(4),
                            cursor.getString(5) ?: "audio/*", TrackSource.DEVICE, artwork, cursor.getLong(7) * 1000,
                        )
                    )
                }
            }
        }.orEmpty()
    }

    suspend fun import(uri: Uri): SavedTrack = withContext(Dispatchers.IO) {
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        val track = inspect(uri, name ?: "Imported track", resolver.getType(uri), null)
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        track
    }

    fun inspect(uri: Uri, name: String, mime: String?, file: File?): SavedTrack {
        val retriever = MediaMetadataRetriever()
        try {
            if (file == null) retriever.setDataSource(context, uri) else retriever.setDataSource(file.path)
            require(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes" &&
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != "yes"
            ) { "Choose a supported audio-only file." }
            val title = cleanTag(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE))
            val detected = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
            return SavedTrack(
                uri.toString(),
                title.ifBlank { name.substringBeforeLast('.').ifBlank { "Untitled" } },
                cleanTag(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)),
                cleanTag(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)),
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                file?.let(::sniffContainer) ?: audioMime(mime, detected, name),
                file?.name,
            )
        } finally {
            retriever.release()
        }
    }

    fun managedFile(uri: Uri): File? {
        val path = uri.path ?: return null
        if (uri.scheme != "file") return null
        val file = File(path)
        return file.takeIf { it.parentFile == offlineFolder }
    }

    suspend fun publishToMusic(track: Track) = withContext(Dispatchers.IO) {
        require(Build.VERSION.SDK_INT >= 29 && track.source == TrackSource.OFFLINE) {
            "Use Export original audio to choose a destination."
        }
        val name = track.title.map { if (it in "/\\:*?\"<>|" || it.isISOControl()) '_' else it }
            .joinToString("").take(90).trim().ifBlank { "Rusonix track" }
        val entry = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, "$name.${extensionFor(track.mime)}")
            put(MediaStore.Audio.Media.MIME_TYPE, track.mime)
            put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/Rusonix")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val target = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), entry)
            ?: error("Android could not create a Music file.")
        try {
            copy(track.uri, target)
            check(resolver.update(target, ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }, null, null) == 1) { "Android could not publish the file." }
        } catch (failure: Exception) {
            resolver.delete(target, null, null)
            throw failure
        }
        target
    }

    suspend fun copy(uri: Uri, target: Uri) = withContext(Dispatchers.IO) {
        val source = resolver.openInputStream(uri) ?: error("Could not open the audio file.")
        source.use { input ->
            val destination = resolver.openOutputStream(target, "wt") ?: error("Could not open the destination.")
            destination.use { output -> input.copyTo(output) }
        }
        Unit
    }
}

fun SavedTrack.toTrack(): Track = Track(
    Uri.parse(uri), title, artist, album, durationMs, mime,
    when {
        offlineFile != null -> TrackSource.OFFLINE
        uri.startsWith("https://", ignoreCase = true) -> TrackSource.ONLINE
        else -> TrackSource.PICKED
    },
    Uri.parse(uri).takeUnless { it.scheme == "https" }, addedAt,
)

private val searchSeparators = Regex("\\s+")

fun Track.matches(query: String): Boolean =
    query.trim().split(searchSeparators).all { word ->
        sequenceOf(title, artist, album).any { it.contains(word, ignoreCase = true) }
    }

fun formatTime(milliseconds: Long): String {
    val seconds = (milliseconds / 1000).coerceAtLeast(0)
    return if (seconds >= 3600) {
        String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    } else {
        String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    }
}

fun extensionFor(mime: String): String = when (mime.lowercase(Locale.ROOT)) {
    "audio/mpeg", "audio/mp3" -> "mp3"
    "audio/mp4", "audio/m4a", "audio/x-m4a", "video/mp4" -> "m4a"
    "audio/aac", "audio/aac-adts" -> "aac"
    "audio/flac", "audio/x-flac" -> "flac"
    "audio/wav", "audio/x-wav" -> "wav"
    "audio/ogg", "application/ogg", "audio/vorbis", "audio/opus" -> "ogg"
    "audio/webm" -> "webm"
    "audio/x-matroska" -> "mka"
    "audio/amr", "audio/amr-wb" -> "amr"
    "audio/3gpp" -> "3gp"
    else -> "audio"
}

private fun audioMime(supplied: String?, detected: String?, name: String): String {
    val known = listOfNotNull(detected, supplied).firstOrNull { it.startsWith("audio/") && it != "audio/*" }
    return known ?: when (name.substringAfterLast('.').lowercase(Locale.ROOT)) {
        "mp3" -> "audio/mpeg"
        "m4a", "mp4" -> "audio/mp4"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "opus", "ogg" -> "audio/ogg"
        "webm" -> "audio/webm"
        "aac" -> "audio/aac"
        else -> if (detected == "video/mp4") "audio/mp4" else "application/octet-stream"
    }
}

private fun cleanTag(tag: String?): String = tag.orEmpty().take(400)
    .map { if (it.isISOControl()) ' ' else it }.joinToString("").trim().takeUnless { it == "<unknown>" }.orEmpty()


private fun sniffContainer(file: File): String? {
    val probe = ByteArray(64)
    val header = file.inputStream().use { stream ->
        var length = 0
        while (length < probe.size) {
            val read = stream.read(probe, length, probe.size - length)
            if (read < 0) break
            length += read
        }
        probe.copyOf(length)
    }
    fun at(position: Int, magic: String): Boolean =
        position + magic.length <= header.size && magic.indices.all { header[position + it] == magic[it].code.toByte() }
    return when {
        at(0, "OggS") -> "audio/ogg"
        at(0, "fLaC") -> "audio/flac"
        at(0, "RIFF") && at(8, "WAVE") -> "audio/wav"
        at(4, "ftyp") -> "audio/mp4"
        header.size >= 4 && header.take(4) == listOf(0x1a.toByte(), 0x45.toByte(), 0xdf.toByte(), 0xa3.toByte()) ->
            if (String(header, Charsets.ISO_8859_1).contains("webm")) "audio/webm" else "audio/x-matroska"
        else -> null
    }
}
