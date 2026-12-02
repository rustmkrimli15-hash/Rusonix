package dev.rusonix.library

import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

/** A verified transfer into app-private storage. A strong validator is required to reuse partial bytes. */
class DirectAudio(private val library: LocalLibrary, private val dao: LibraryDao) {
    suspend fun download(
        rawUrl: String, resumeKey: String? = null, tags: DownloadTags? = null, progress: (received: Long, total: Long?) -> Unit,
    ): SavedTrack = transferGate.withLock {
        withContext(Dispatchers.IO) {
            val source = AudioHttp.canonicalSource(rawUrl)
            dao.offline(source)?.let { existing ->
                if (library.managedFile(Uri.parse(existing.uri))?.let { it.isFile && it.length() > 0 } == true)
                    return@withContext existing
                dao.forget(existing.uri)
            }
            val folder = library.offlineFolder
            val pending = resumeKey?.let(::partial) ?: File.createTempFile(".download-", ".partial", folder)
            val checkpoint = resumeKey?.let(::checkpoint)
            folder.listFiles()?.filter { file ->
                file != pending && (file.name.startsWith(".download-") && file.name.endsWith(".partial") ||
                    file.name.startsWith(".resume-") && file.lastModified() < System.currentTimeMillis() - PARTIAL_RETENTION)
            }?.forEach { it.delete() }
            var installed: File? = null
            var retain = false
            try {
                val previous = loadCheckpoint(checkpoint, pending)
                val response = openResponse(rawUrl, previous)
                val name: String
                val mime: String
                try {
                    mime = response.connection.contentType.orEmpty().substringBefore(';').trim().lowercase(Locale.ROOT)
                    require(response.total == null || response.total <= MAX_FILE_BYTES) {
                        "The file exceeds the 250 MB download limit."
                    }
                    val required = response.total?.minus(response.start) ?: 0L
                    check(folder.usableSpace > required + 4L * 1024 * 1024) { "Free some storage, then retry the download." }
                    name = Uri.parse(response.connection.url.toString()).lastPathSegment ?: "Offline track"
                    val validation = response.connection.getHeaderField("ETag")?.takeIf(::strongEtag)
                    checkpoint?.delete()
                    // Truncate stale bytes before recording a validator for a new representation.
                    response.connection.inputStream.buffered().use { input ->
                        pending.outputStreamFor(response.start).buffered().use { output ->
                            if (validation != null && response.total != null) checkpoint?.writeText(
                                JSONObject().put("etag", validation).put("url", response.connection.url.toString())
                                    .put("total", response.total).toString()
                            )
                            val buffer = ByteArray(64 * 1024)
                            var received = response.start
                            var checkedSpace = response.start
                            var reported = -1L
                            progress(received, response.total)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                received += count
                                check(received <= MAX_FILE_BYTES) { "The file exceeds the 250 MB download limit." }
                                if (received - checkedSpace >= 1024 * 1024) {
                                    check(folder.usableSpace > 4L * 1024 * 1024) { "Free some storage, then retry the download." }
                                    checkedSpace = received
                                }
                                output.write(buffer, 0, count)
                                if (received - reported >= 128 * 1024) {
                                    progress(received, response.total)
                                    reported = received
                                }
                            }
                            if (received <= 0 || response.total != null && received != response.total) {
                                throw IOException("The audio download was incomplete.")
                            }
                            progress(received, response.total)
                        }
                    }
                } finally {
                    response.connection.disconnect()
                }
                currentCoroutineContext().ensureActive()
                if (mime == "video/mp4") {
                    checkpoint?.delete()
                    extractAudioTrack(pending)
                }
                var parsed = library.inspect(Uri.fromFile(pending), name, mime, pending)
                if (tags != null) {
                    checkpoint?.delete()
                    val typed = File.createTempFile(".tags-", ".${extensionFor(parsed.mime)}", folder)
                    try {
                        pending.copyTo(typed, overwrite = true)
                        tags.write(typed)
                        parsed = library.inspect(Uri.fromFile(typed), name, parsed.mime, typed)
                        check(typed.renameTo(pending)) { "Could not finalize tagged audio." }
                    } finally { typed.delete() }
                }
                val digest = MessageDigest.getInstance("SHA-256")
                pending.inputStream().buffered().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val size = input.read(buffer)
                        if (size < 0) break
                        digest.update(buffer, 0, size)
                    }
                }
                val hash = digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
                val file = File(folder, "$hash.${extensionFor(parsed.mime)}")
                if (!file.isFile) {
                    check(pending.renameTo(file)) { "Could not save the offline copy." }
                    installed = file
                }
                val saved = parsed.copy(uri = Uri.fromFile(file).toString(), offlineFile = file.name)
                withContext(NonCancellable) {
                    dao.saveDownload(saved, source)
                    installed = null
                }
                saved
            } catch (failure: Exception) {
                retain = (failure is IOException || failure is CancellationException) &&
                    loadCheckpoint(checkpoint, pending) != null
                throw failure
            } finally {
                if (!retain) {
                    pending.delete()
                    checkpoint?.delete()
                }
                installed?.delete()
            }
        }
    }

    suspend fun discard(key: String) = transferGate.withLock {
        withContext(Dispatchers.IO) {
            partial(key).delete()
            checkpoint(key).delete()
        }
    }

    suspend fun forget(track: Track) = transferGate.withLock {
        withContext(Dispatchers.IO) {
            dao.forget(track.id)
            library.managedFile(track.uri)?.delete()
        }
    }

    private fun partial(key: String) = resumeFile(key, "partial")
    private fun checkpoint(key: String) = resumeFile(key, "json")

    private fun resumeFile(key: String, extension: String): File {
        require(key.matches(Regex("[a-f0-9]{64}")))
        return File(library.offlineFolder, ".resume-$key.$extension")
    }

    private fun loadCheckpoint(metadata: File?, pending: File): Checkpoint? {
        if (metadata == null || !metadata.isFile || metadata.length() > 10_000) return null
        val length = pending.length()
        return runCatching {
            val json = JSONObject(metadata.readText())
            val etag = json.getString("etag")
            val total = json.getLong("total")
            if (length <= 0 || length >= total || total > MAX_FILE_BYTES || !strongEtag(etag)) null
            else Checkpoint(json.getString("url"), etag, length, total)
        }.getOrNull()
    }

    private fun openResponse(url: String, previous: Checkpoint?): Response {
        if (previous != null) {
            val ranged = try {
                AudioHttp.connect(url, "bytes=${previous.offset}-", previous.etag)
            } catch (failure: IllegalStateException) {
                if (failure.message != "Audio server returned HTTP 416.") throw failure
                null
            }
            if (ranged != null) {
                if (ranged.responseCode == 200) return Response(ranged, 0, total(ranged))
                val expectedRange = "bytes ${previous.offset}-${previous.total - 1}/${previous.total}"
                if (ranged.getHeaderField("Content-Range") == expectedRange &&
                    ranged.getHeaderField("ETag") == previous.etag && ranged.url.toString() == previous.url
                ) return Response(ranged, previous.offset, previous.total)
                ranged.disconnect()
            }
        }
        val full = AudioHttp.connect(url)
        if (full.responseCode != 200) {
            full.disconnect()
            error("The host returned an incomplete file.")
        }
        return Response(full, 0, total(full))
    }

    private fun total(connection: HttpsURLConnection) = connection.contentLengthLong.takeIf { it >= 0 }
    private fun File.outputStreamFor(start: Long) = java.io.FileOutputStream(this, start > 0)
    private fun strongEtag(value: String) = value.length in 2..256 && value.startsWith('"') && value.endsWith('"')

    private data class Checkpoint(val url: String, val etag: String, val offset: Long, val total: Long)
    private data class Response(val connection: HttpsURLConnection, val start: Long, val total: Long?)

    private companion object {
        val transferGate = Mutex()
        const val MAX_FILE_BYTES = 250_000_000L
        const val PARTIAL_RETENTION = 7 * 24 * 60 * 60 * 1000L
    }
}
