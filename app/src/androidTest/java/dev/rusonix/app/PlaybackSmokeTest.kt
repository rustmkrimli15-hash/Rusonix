package dev.rusonix.app

import android.content.ComponentName
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.rusonix.audio.AudioSettings
import dev.rusonix.audio.SpatialPosition
import dev.rusonix.library.LibraryDatabase
import dev.rusonix.library.LocalLibrary
import dev.rusonix.library.Mp3Export
import dev.rusonix.library.Track
import dev.rusonix.library.TrackSource
import dev.rusonix.library.matches
import dev.rusonix.playback.AudioExport
import dev.rusonix.playback.PlaybackDsp
import dev.rusonix.playback.PlaybackService
import dev.rusonix.playback.mediaItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.sin

@UnstableApi
@RunWith(AndroidJUnit4::class)
class PlaybackSmokeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun sessionPlaysStereoAudioAndRecordsListening() = runBlocking {
        val source = makeTone(seconds = 20)
        val uri = Uri.fromFile(source)
        val previous = PlaybackDsp.settings.value
        val profile = PlaybackDsp.profile.value
        val testProfile = "Playback smoke test"
        val activity = ActivityScenario.launch(MainActivity::class.java)
        val controller = MediaController.Builder(
            context, SessionToken(context, ComponentName(context, PlaybackService::class.java)),
        ).buildAsync()
        try {
            val player = controller.get(40, TimeUnit.SECONDS)
            lateinit var model: RusonixModel
            activity.onActivity { model = ViewModelProvider(it)[RusonixModel::class.java] }
            withTimeout(40_000) {
                model.profiles.first { profiles -> profiles.any { it.name == "Personal" } }
            }
            val file = LocalLibrary(context).inspect(uri, "Test Wave.wav", "audio/wav", source)
            val track = Track(uri, file.title, file.artist, file.album, file.durationMs, file.mime, TrackSource.OFFLINE)
            assertTrue(track.matches("wave TEST"))
            PlaybackDsp.profile.value = testProfile
            PlaybackDsp.settings.value = AudioSettings(
                speed = 1.15f, pitch = 3f, spatial = SpatialPosition(enabled = true, azimuth = 90f),
            )
            instrumentation.runOnMainSync {
                player.setMediaItem(track.mediaItem())
                player.prepare()
                player.play()
            }
            val signal = withTimeout(40_000) { PlaybackDsp.signal.first { (it?.peak ?: 0f) > 0.0001f } }
            assertEquals(2, signal?.channels)
            activity.moveToState(Lifecycle.State.CREATED)
            val deadline = SystemClock.elapsedRealtime() + 20_000
            var playing = false
            while (!playing && SystemClock.elapsedRealtime() < deadline) {
                instrumentation.runOnMainSync {
                    playing = player.isPlaying && player.currentPosition > 200
                }
                if (!playing) SystemClock.sleep(120)
            }
            assertTrue("The background service should advance through the track", playing)
            instrumentation.runOnMainSync {
                assertEquals(1.15f, player.playbackParameters.speed, 0.001f)
                player.pause()
            }
            val listened = withTimeout(20_000) {
                LibraryDatabase.dao(context).listening().first { rows ->
                    rows.any { it.uri == track.id && it.profile == testProfile && it.listeningMs > 0 }
                }
            }
            assertEquals(1L, listened.single { it.uri == track.id && it.profile == testProfile }.playStarts)
        } finally {
            instrumentation.runOnMainSync { MediaController.releaseFuture(controller) }
            activity.close()
            PlaybackDsp.settings.value = previous
            PlaybackDsp.profile.value = profile
            source.delete()
        }
    }

    @Test fun trimRendersAacWithRealDuration() = runBlocking {
        val source = makeTone(seconds = 4)
        val target = File.createTempFile("rusonix-trim-test-", ".m4a", context.cacheDir)
        try {
            withTimeout(50_000) {
                AudioExport(context).render(Uri.fromFile(source), Uri.fromFile(target), 1000, 2350,
                    AudioSettings(gain = -3f, spatial = SpatialPosition(enabled = true, azimuth = 45f)))
            }
            val rendered = LocalLibrary(context).inspect(Uri.fromFile(target), "trim.m4a", "audio/mp4", target)
            assertTrue("Expected about 1350 ms but got ${rendered.durationMs}", rendered.durationMs in 1250L..1550L)
            assertTrue(target.length() > 1024)
        } finally {
            source.delete()
            target.delete()
        }
    }

    @Test fun mp3ExportEmbedsEditedTagsIntoACopy() = runBlocking {
        val source = File.createTempFile("rusonix-tags-test-", ".mp3", context.cacheDir)
        val target = File.createTempFile("rusonix-tagged-test-", ".mp3", context.cacheDir)
        try {
            instrumentation.context.assets.open("tone.mp3").use { input ->
                source.outputStream().use(input::copyTo)
            }
            val track = Track(Uri.fromFile(source), "Edited title", "Test artist", "Test album",
                1000L, "audio/mpeg", TrackSource.PICKED)
            Mp3Export(context).write(track, Uri.fromFile(target))
            val copied = LocalLibrary(context).inspect(Uri.fromFile(target), "tagged.mp3", "audio/mpeg", target)
            assertEquals(track.title, copied.title)
            assertEquals(track.artist, copied.artist)
            assertEquals(track.album, copied.album)
            val original = LocalLibrary(context).inspect(Uri.fromFile(source), "tone.mp3", "audio/mpeg", source)
            assertNotEquals(track.title, original.title)
        } finally {
            source.delete()
            target.delete()
        }
    }

    private fun makeTone(seconds: Int): File {
        val rate = 44100
        val data = rate * seconds * 4
        val output = ByteBuffer.allocate(data + 44).order(ByteOrder.LITTLE_ENDIAN)
        output.put("RIFF".toByteArray()).putInt(data + 36).put("WAVEfmt ".toByteArray()).putInt(16)
        output.putShort(1).putShort(2).putInt(rate).putInt(rate * 4).putShort(4).putShort(16)
        output.put("data".toByteArray()).putInt(data)
        repeat(rate * seconds) { frame ->
            val sample = (3600 * sin(2 * PI * 440 * frame / rate)).toInt().toShort()
            output.putShort(sample).putShort(sample)
        }
        return File.createTempFile("rusonix-tone-", ".wav", context.cacheDir).also { it.writeBytes(output.array()) }
    }
}
