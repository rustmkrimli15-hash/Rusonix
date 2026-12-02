package dev.rusonix.app

import android.content.ComponentName
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import dev.rusonix.library.AudioHttp
import dev.rusonix.library.LibraryDatabase
import dev.rusonix.library.LocalLibrary
import dev.rusonix.library.toTrack
import dev.rusonix.playback.PlaybackService
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class HybridPlaybackTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun discoveryMapsOfficialResultsAndRejectsUnexpectedThumbnailHosts() {
        val json = """
            {"items":[
              {"id":{"playlistId":"PL123_X"},"snippet":{"title":"Rock &amp; Roll","channelTitle":"Artist",
                "thumbnails":{"medium":{"url":"https://i.ytimg.com/vi/id/mqdefault.jpg"}}}},
              {"id":{"playlistId":"bad/path"},"snippet":{"title":"Discard this"}},
              {"id":{"playlistId":"PL456_X"},"snippet":{"title":"Collection",
                "thumbnails":{"medium":{"url":"https://example.org/image.png"}}}}
            ]}
        """.trimIndent()
        val results = YouTube.parseSearch(json, DiscoveryKind.PLAYLIST)
        assertEquals(2, results.size)
        assertEquals("Rock & Roll", results.first().title)
        assertEquals("https://www.youtube.com/playlist?list=PL123_X", results.first().link.toString())
        assertEquals("i.ytimg.com", results.first().artwork?.host)
        assertEquals(null, results[1].artwork)
        assertFalse(runCatching { AudioHttp.url("https://music.youtube.com/watch?v=example") }.isSuccess)
        assertFalse(runCatching { AudioHttp.url("https://cdn.googlevideo.com/test") }.isSuccess)
    }

    @Test fun accountSelectionRequiresSuccessfulGooglePickerResult() {
        val result = android.content.Intent().putExtra(android.accounts.AccountManager.KEY_ACCOUNT_TYPE, "com.google")
            .putExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME, "tester@example.invalid")
        assertEquals("tester@example.invalid", selectedGoogleAccount(android.app.Activity.RESULT_OK, result))
        assertEquals(null, selectedGoogleAccount(android.app.Activity.RESULT_CANCELED, result))
        result.putExtra(android.accounts.AccountManager.KEY_ACCOUNT_TYPE, "other.provider")
        assertEquals(null, selectedGoogleAccount(android.app.Activity.RESULT_OK, result))
        assertEquals(null, selectedGoogleAccount(android.app.Activity.RESULT_OK, null))
    }

    @Test fun publisherFeedUsesVideoIdsAndPublisherCredits() {
        val xml = """<feed xmlns="http://www.w3.org/2005/Atom" xmlns:yt="http://www.youtube.com/xml/schemas/2015">
            <entry><yt:videoId>AbCdEf_G123</yt:videoId><title>Live &amp; acoustic</title><author><name>Musician</name></author></entry>
            <entry><yt:videoId>bad/id</yt:videoId><title>Invalid</title></entry></feed>"""
        val row = YouTubeExplore.parseFeed(xml).single()
        assertEquals("Live & acoustic", row.title)
        assertEquals("Musician", row.channel)
        assertEquals("i.ytimg.com", row.artwork?.host)
    }

    @Test fun liveYouTubeHomeAndKeylessSongAndArtistSearch() = runBlocking {
        assumeTrue("Opt in to live publisher and index tests",
            InstrumentationRegistry.getArguments().getString("youtubeExplore") == "true")
        val explore = ExploreFeed.load()
        assertTrue(explore.shelves.values.flatten().any { it.kind == DiscoveryKind.VIDEO })
        val album = explore.shelves.values.flatten().first { it.kind == DiscoveryKind.PLAYLIST }
        assertTrue(ExploreFeed.tracks(album).isNotEmpty())
        val mood = explore.moods.first { it.browseId == "FEmusic_moods_and_genres_category" }
        assertTrue(ExploreFeed.load(mood).shelves.isNotEmpty())
        assertEquals(explore.moods.size, explore.moods.distinctBy { it.key }.size)
        val titles = catalogMusicSearch("entity.096", "Songs", null)
        assertTrue(titles.entries.any { it.title.contains("ENTITY.096", ignoreCase = true) })
        val more = catalogMusicSearch("entity.096", "Songs", requireNotNull(titles.next))
        assertTrue(more.entries.any { candidate -> titles.entries.none { it.id == candidate.id } })
        for ((category, kind) in listOf("Albums" to DiscoveryKind.PLAYLIST, "Artists" to DiscoveryKind.CHANNEL, "Playlists" to DiscoveryKind.PLAYLIST)) {
            val rows = catalogMusicSearch("Queen", category, null).entries
            assertTrue(category, rows.isNotEmpty() && rows.all { it.kind == kind })
        }
        assertTrue(dev.rusonix.library.MusicCatalog.suggestions("bohemian rhap").isNotEmpty())
        val artist = catalogMusicSearch("Queen", "Videos", null)
        assertTrue(artist.entries.any { it.channel.contains("Queen", ignoreCase = true) })
        assertTrue(artist.next != null)
    }

    @Test fun unicodePlaylistKeepsItsEntriesAfterReopeningDatabase() = runBlocking {
        val name = "qa-" + java.util.UUID.randomUUID().toString() + ".db"
        fun open() = androidx.room.Room.databaseBuilder(context, LibraryDatabase::class.java, name).build()
        try {
            val first = open()
            try {
                val dao = first.dao()
                dao.createPlaylist(dev.rusonix.library.Playlist("set", "Personal", "Gecə · 夜"))
                val entry = dev.rusonix.library.PlaylistEntry("set", "content://media/external/audio/media/42", 10L)
                dao.add(entry)
                dao.add(entry)
            } finally { first.close() }
            val again = open()
            try {
                assertEquals("Gecə · 夜", again.dao().playlists().first().single().name)
                assertEquals(1, again.dao().playlistEntries().first().size)
            } finally { again.close() }
        } finally { context.deleteDatabase(name) }
        Unit
    }

    @Test fun parsesLicensedAudioAndHandlesUnusableRowsAndPagination() {
        val valid = """{"continue":{"gsroffset":24},"query":{"pages":{"1":{"title":"File:Nótt.ogg","index":1,
            "imageinfo":[{"url":"https://upload.wikimedia.org/test/n.ogg","descriptionurl":"https://commons.wikimedia.org/wiki/File:N.ogg",
            "mime":"application/ogg","duration":185,"extmetadata":{"Artist":{"value":"Әли"},"LicenseShortName":{"value":"CC BY 4.0"},
            "LicenseUrl":{"value":"http://creativecommons.org/licenses/by/4.0/"}}}]}}}}"""
        val page = Commons.parse(valid)
        assertEquals("24", page.next)
        assertEquals("Әли", page.entries.single().track.artist)
        assertEquals(185000L, page.entries.single().track.durationMs)
        assertEquals("https", page.entries.single().license.scheme)
        assertTrue(Commons.parse("{}").entries.isEmpty())
        assertTrue(Commons.parse(valid.replace("upload.wikimedia.org","example.invalid")).entries.isEmpty())
        assertTrue(Commons.httpFailure(429).contains("later"))
        assertTrue(Commons.httpFailure(503).contains("unavailable"))
        assertEquals(null, youtubeVideoId("https://www.youtube.com.evil.invalid/watch?v=jNQXAC9IVRw"))
        assertEquals("jNQXAC9IVRw", youtubeVideoId("https://youtu.be/jNQXAC9IVRw"))
        assertFalse(validClientId("example"))
        assertTrue(identityMessage("cancelled").contains("cancelled"))
        assertTrue(identityMessage("offline").contains("internet"))
    }

    @Test fun playsResultFromLiveCommonsSearchAndSeeks() {
        val query = InstrumentationRegistry.getArguments().getString("catalogQuery")
        assumeTrue("Live catalog test requires catalogQuery", !query.isNullOrBlank())
        val page = runBlocking { Commons.search(requireNotNull(query), null) }
        val next = requireNotNull(page.next)
        val second = runBlocking { Commons.search(requireNotNull(query), next) }
        assertTrue(second.entries.any { item -> page.entries.none { it.page == item.page } })
        val song = page.entries.first()
        val screen = ActivityScenario.launch(MainActivity::class.java)
        val connection = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
        try {
            val controller = connection.get(30, TimeUnit.SECONDS)
            instrumentation.runOnMainSync {
                controller.setMediaItem(MediaItem.Builder().setMediaId(song.track.uri).setUri(song.track.uri).build())
                controller.prepare()
                controller.play()
            }
            awaitPlayback(controller, song.track.uri)
            instrumentation.runOnMainSync {
                assertTrue(controller.isCurrentMediaItemSeekable)
                controller.seekTo(5000)
            }
            val deadline = SystemClock.elapsedRealtime() + 15000
            var advanced = false
            while (!advanced && SystemClock.elapsedRealtime() < deadline) {
                instrumentation.runOnMainSync { advanced = controller.isPlaying && controller.currentPosition > 5200 }
                SystemClock.sleep(100)
            }
            assertTrue("Stream failed to advance after seek", advanced)
            android.util.Log.i("RusonixQA", "Commons live search, playback and seek verified: ${song.track.title} by ${song.track.artist}")
            instrumentation.runOnMainSync { controller.pause(); controller.clearMediaItems() }
        } finally {
            instrumentation.runOnMainSync { MediaController.releaseFuture(connection) }
            screen.close()
        }
    }

    @Test fun persistsNewAppearanceAndReadsOldThemeFiles() = runBlocking {
        val old = decodeAppearance("""{"version":1,"palette":"GLASS","serif":true}""", strict = true)
        assertEquals(Palette.GLASS, old.palette)
        assertTrue(old.serif)
        val model = SettingsStore(context)
        val original = model.settings.first().appearance
        val appearance = original.copy(navigation = NavigationStyle.FLOATING, blur = 22f,
            playerLayout = PlayerLayout.COMPACT, rounding = 18f, roundArtwork = true, motion = false)
        try {
            model.appearance(appearance)
            assertEquals(appearance, SettingsStore(context).settings.first().appearance)
            assertEquals(appearance, decodeAppearance(encodeAppearance(appearance), strict = true))
        } finally {
            model.appearance(original)
        }
    }

    @Test fun streamsDirectAudioInTheSameQueueAsLocalMedia() {
        val url = sampleUrl()
        val local = File.createTempFile("mixed-queue-", ".mp3", context.cacheDir)
        val screen = ActivityScenario.launch(MainActivity::class.java)
        val connection = MediaController.Builder(context,
            SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
        try {
            instrumentation.context.assets.open("tone.mp3").use { input ->
                local.outputStream().use(input::copyTo)
            }
            val controller = connection.get(30, TimeUnit.SECONDS)
            instrumentation.runOnMainSync {
                controller.setMediaItems(listOf(
                    MediaItem.Builder().setMediaId("verified-online").setUri(url).build(),
                    MediaItem.Builder().setMediaId("verified-local").setUri(Uri.fromFile(local)).build(),
                ))
                controller.prepare()
                controller.play()
            }
            awaitPlayback(controller, "verified-online")
            instrumentation.runOnMainSync {
                assertEquals(2, controller.mediaItemCount)
                controller.seekToNextMediaItem()
            }
            awaitPlayback(controller, "verified-local")
            instrumentation.runOnMainSync {
                controller.pause()
                controller.clearMediaItems()
            }
        } finally {
            instrumentation.runOnMainSync { MediaController.releaseFuture(connection) }
            screen.close()
            local.delete()
        }
    }

    @Test fun queuedWorkKeepsAuthorizedFileAndPublishesAMediaStoreCopy() = runBlocking {
        val url = sampleUrl()
        val screen = ActivityScenario.launch(MainActivity::class.java)
        val manager = DownloadQueue(context)
        val library = LocalLibrary(context)
        val dao = LibraryDatabase.dao(context)
        var cached: dev.rusonix.library.Track? = null
        var publicCopy: Uri? = null
        try {
            manager.enqueue(url)
            val expected = Uri.parse(url).lastPathSegment
            val done = withTimeout(45_000) {
                manager.transfers.first { tasks ->
                    tasks.any { it.title == expected && it.state.isFinished }
                }.first { it.title == expected }
            }
            assertEquals(done.error, WorkInfo.State.SUCCEEDED, done.state)
            cached = dao.saved().first().map { it.toTrack() }
                .first { it.source == dev.rusonix.library.TrackSource.OFFLINE && it.addedAt > 0 &&
                    it.title == expected?.substringBeforeLast('.') }
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                publicCopy = library.publishToMusic(cached)
                assertTrue(context.contentResolver.openInputStream(publicCopy)?.use { it.read() } ?.let { it >= 0 } == true)
            }
        } finally {
            publicCopy?.let { context.contentResolver.delete(it, null, null) }
            cached?.let { dev.rusonix.library.DirectAudio(library, dao).forget(it) }
            screen.close()
        }
    }

    private fun sampleUrl(): String {
        val url = InstrumentationRegistry.getArguments().getString("sampleAudioUrl")
        assumeTrue("Supply an authorized direct audio URL", !url.isNullOrBlank())
        return requireNotNull(url)
    }

    private fun awaitPlayback(player: MediaController, id: String) {
        val deadline = SystemClock.elapsedRealtime() + 25_000
        var success = false
        while (!success && SystemClock.elapsedRealtime() < deadline) {
            instrumentation.runOnMainSync {
                success = player.currentMediaItem?.mediaId == id && player.isPlaying && player.currentPosition > 120
                assertEquals(null, player.playerError)
            }
            if (!success) SystemClock.sleep(120)
        }
        assertTrue("Playback did not advance for $id", success)
    }
}
