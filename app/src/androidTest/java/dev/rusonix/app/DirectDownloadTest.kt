package dev.rusonix.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.rusonix.library.DirectAudio
import dev.rusonix.library.AudioHttp
import dev.rusonix.library.LibraryDatabase
import dev.rusonix.library.LocalLibrary
import dev.rusonix.library.toTrack
import kotlinx.coroutines.runBlocking
import android.net.Uri
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import java.io.File
import java.security.MessageDigest
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject

@RunWith(AndroidJUnit4::class)
class DirectDownloadTest {
    @Test fun downloadsAuthorizedAudio() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val local = LocalLibrary(context)
        val dao = LibraryDatabase.dao(context)
        val url = InstrumentationRegistry.getArguments().getString("sampleAudioUrl")
        assumeTrue("Supply an authorized sample URL to exercise the HTTPS download", !url.isNullOrBlank())
        val exported = File.createTempFile("rusonix-original-", ".audio", context.cacheDir)
        try {
            val track = DirectAudio(local, dao).download(requireNotNull(url)) { _, _ -> }
            try {
                val uri = track.toTrack().uri
                val cached = requireNotNull(local.managedFile(uri))
                assertTrue(track.durationMs > 0)
                assertTrue(cached.length() > 0)
                local.copy(uri, Uri.fromFile(exported))
                assertArrayEquals(checksum(cached), checksum(exported))
            } finally {
                dao.forget(track.uri)
                local.managedFile(track.toTrack().uri)?.delete()
            }
        } finally {
            exported.delete()
        }
    }

    @Test fun reusesAValidatedPartialAndDeduplicatesTheCompletedFile() = runBlocking {
        val url = InstrumentationRegistry.getArguments().getString("sampleAudioUrl")
        assumeTrue("Supply an authorized sample URL", !url.isNullOrBlank())
        val address = requireNotNull(url)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val local = LocalLibrary(context)
        val dao = LibraryDatabase.dao(context)
        val transfer = DirectAudio(local, dao)
        val key = java.util.UUID.randomUUID().toString().replace("-", "").repeat(2)
        val pending = File(local.offlineFolder, ".resume-$key.partial")
        val metadata = File(local.offlineFolder, ".resume-$key.json")
        var track: dev.rusonix.library.Track? = null
        try {
            val source = AudioHttp.connect(address)
            val etag = source.getHeaderField("ETag").orEmpty()
            val total = source.contentLengthLong
            val resolved = source.url.toString()
            val limit = 4096
            try {
                assumeTrue("Sample must provide a strong ETag and length", etag.startsWith('"') && total > limit)
                val prefix = ByteArray(limit)
                source.inputStream.use { java.io.DataInputStream(it).readFully(prefix) }
                pending.writeBytes(prefix)
                metadata.writeText(JSONObject().put("etag", etag).put("url", resolved).put("total", total).toString())
            } finally {
                source.disconnect()
            }
            val resumed = AudioHttp.connect(address, "bytes=$limit-", etag)
            try {
                assumeTrue("Sample must support verified ranges",
                    resumed.responseCode == 206 && resumed.url.toString() == resolved &&
                        resumed.getHeaderField("Content-Range") == "bytes $limit-${total - 1}/$total")
            } finally {
                resumed.disconnect()
            }
            var firstReported: Long? = null
            val completed = transfer.download(address, key) { received, _ ->
                if (firstReported == null) firstReported = received
            }.toTrack()
            track = completed
            assertEquals(limit.toLong(), firstReported)
            assertEquals(total, requireNotNull(local.managedFile(completed.uri)).length())
            val repeated = transfer.download(address) { _, _ -> }.toTrack()
            assertEquals(completed.id, repeated.id)
            assertTrue(!pending.exists() && !metadata.exists())
        } finally {
            track?.let { transfer.forget(it) }
            transfer.discard(key)
        }
    }

    private fun checksum(file: File): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { stream ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest()
    }
}
