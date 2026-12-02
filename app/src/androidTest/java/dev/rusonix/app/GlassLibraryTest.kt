package dev.rusonix.app

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import dev.rusonix.library.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

class GlassLibraryTest {
    private inline fun <T> LibraryDatabase.withDatabase(block: (LibraryDatabase) -> T): T =
        try { block(this) } finally { close() }

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun likesSurviveReopenAndAreScopedAndUnique() = runBlocking {
        val name = "test-${UUID.randomUUID()}.db"
        val track = SavedTrack("https://example.org/tune", "Şəfəq", "Artist", "Album", 80000, "audio/mp4", null)
        fun open() = Room.databaseBuilder(context, LibraryDatabase::class.java, name).build()
        try {
            open().withDatabase { db ->
                val dao = db.dao()
                dao.toggleLike("Personal", track.uri, track)
                dao.saveFavorite(Favorite("Personal", track.uri))
                assertEquals(1, dao.favorites().first().size)
                assertFalse(dao.isLiked("Second", track.uri))
            }
            open().withDatabase { db ->
                val dao = db.dao()
                assertTrue(dao.isLiked("Personal", track.uri))
                assertEquals(track.title, dao.saved().first().single().title)
                dao.toggleLike("Personal", track.uri, track)
                assertTrue(dao.favorites().first().isEmpty())
            }
        } finally { context.deleteDatabase(name) }
        Unit
    }

    @Test fun fileContainsRealFrontCoverAndUtf8Tags() {
        val folder = File(context.cacheDir, "glass-qa").apply { mkdirs() }
        val tone = File(folder, "tagged.mp3")
        instrumentation.context.assets.open("tone.mp3").use { input -> tone.outputStream().use(input::copyTo) }
        val bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.rgb(94, 170, 138))
        val cover = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        bitmap.recycle()
        DownloadTags("Şəfəq", "Rusonix test", "Glass sessions", "test-cover").write(tone) { cover }
        MediaMetadataRetriever().use { reader ->
            reader.setDataSource(tone.path)
            assertArrayEquals(cover, reader.embeddedPicture)
            assertEquals("Şəfəq", reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE))
            assertEquals("Rusonix test", reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST))
            assertEquals("Glass sessions", reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM))
        }
    }

    @Test fun concurrentDownloadsTransferOnceAndRestoreADeletedFile() = runBlocking {
        val sample = InstrumentationRegistry.getArguments().getString("sampleAudioUrl")
        org.junit.Assume.assumeTrue("Supply an authorized audio sample", sample != null)
        val url = requireNotNull(sample)
        val library = LocalLibrary(context)
        val name = "test-${UUID.randomUUID()}.db"
        val tags = DownloadTags("Transfer regression", "Rusonix QA", "Test recording", null)
        val paths = mutableSetOf<File>()
        try {
            Room.databaseBuilder(context, LibraryDatabase::class.java, name).build().withDatabase { db ->
                val dao = db.dao()
                val transfer = DirectAudio(library, dao)
                val received = BooleanArray(3)
                val rows = received.indices.map { index ->
                    async { transfer.download(url, tags = tags) { bytes, _ -> if (bytes > 0) received[index] = true } }
                }.awaitAll()
                assertEquals(1, received.count { it })
                assertEquals(1, rows.distinctBy { it.uri }.size)
                val first = requireNotNull(library.managedFile(Uri.parse(rows.first().uri)))
                paths.add(first)
                assertTrue(first.delete())
                var bytesTransferred = false
                val replacement = transfer.download(url, tags = tags) { bytes, _ -> if (bytes > 0) bytesTransferred = true }
                val restored = requireNotNull(library.managedFile(Uri.parse(replacement.uri)))
                paths.add(restored)
                assertTrue(bytesTransferred && restored.isFile && replacement.durationMs > 0)
                assertEquals(replacement.uri, dao.offline(url)?.uri)
                assertEquals(1, dao.saved().first().size)
            }
        } finally { paths.forEach { it.delete() }; context.deleteDatabase(name) }
        Unit
    }

    @Test fun completedSourceSkipsNetworkAndRecognizesMissingFile() = runBlocking {
        val name = "test-${UUID.randomUUID()}.db"
        val url = "https://example.invalid/fixture.mp3"
        val library = LocalLibrary(context)
        val file = File.createTempFile("qa-", ".mp3", library.offlineFolder)
        try {
            instrumentation.context.assets.open("tone.mp3").use { input -> file.outputStream().use(input::copyTo) }
            Room.databaseBuilder(context, LibraryDatabase::class.java, name).build().withDatabase { db ->
                val dao = db.dao()
                val track = library.inspect(Uri.fromFile(file), "fixture.mp3", "audio/mpeg", file)
                dao.saveDownload(track, url)
                val transfer = DirectAudio(library, dao)
                val results = (1..4).map { async { transfer.download(url) { _, _ -> error("Redundant transfer") } } }.awaitAll()
                assertTrue(results.all { it.uri == track.uri })
                assertEquals(1, dao.sources().first().size)
                file.delete()
                assertTrue(runCatching { transfer.download(url) { _, _ -> } }.isFailure)
                assertNull(dao.offline(url))
            }
        } finally { file.delete(); context.deleteDatabase(name) }
        Unit
    }
}
