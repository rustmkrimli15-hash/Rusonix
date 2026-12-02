package dev.rusonix.playback

import android.app.PendingIntent
import android.content.Context
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dev.rusonix.audio.HrirGrid
import dev.rusonix.library.LibraryDatabase
import dev.rusonix.library.Track
import dev.rusonix.library.TrackListening
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@UnstableApi
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val statisticsJob = SupervisorJob()
    private val statisticsScope = CoroutineScope(statisticsJob + Dispatchers.Main.immediate)
    private var playing: MediaItem? = null
    private var checkpoint = 0L
    private var listeningProfile = "Personal"
    private var countedUri: String? = null
    private val snapshot by lazy { QueueSnapshot(this) }
    private val dao by lazy { LibraryDatabase.dao(this) }

    override fun onCreate() {
        super.onCreate()
        val processor = PcmProcessor(loadHrir(this), { PlaybackDsp.settings.value }, PlaybackDsp::publish)
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setAudioProcessors(arrayOf(processor))
                .setEnableFloatOutput(false)
                .setEnableAudioTrackPlaybackParams(false)
                .build()
        }
        val player = ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setSpatializationBehavior(C.SPATIALIZATION_BEHAVIOR_NEVER).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this) { DirectStream() }))
            .build()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
        snapshot.restore(player)
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                flushListening()
                playing = null
                countedUri = null
                syncListening(player)
            }

            override fun onEvents(player: Player, events: Player.Events) {
                val timelineChanged = events.contains(Player.EVENT_TIMELINE_CHANGED)
                if (timelineChanged || events.containsAny(
                        Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_PLAY_WHEN_READY_CHANGED,
                        Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_REPEAT_MODE_CHANGED,
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    )) snapshot.store(player, timelineChanged)
            }

            override fun onTracksChanged(tracks: Tracks) {
                PlaybackDsp.quality.value = tracks.groups.firstNotNullOfOrNull { group ->
                    if (group.type != C.TRACK_TYPE_AUDIO) return@firstNotNullOfOrNull null
                    (0 until group.length).firstOrNull(group::isTrackSelected)?.let(group::getTrackFormat)
                }?.let { audio ->
                    listOfNotNull(
                        audio.sampleMimeType?.substringAfter('/')?.uppercase(java.util.Locale.ROOT),
                        audio.sampleRate.takeIf { it > 0 }?.let { "$it Hz" },
                        audio.bitrate.takeIf { it > 0 }?.let { "${it / 1000} kbps" },
                    ).joinToString(" · ").takeIf(String::isNotBlank)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                syncListening(player)
                if (!isPlaying) PlaybackDsp.publish(null)
            }
        })
        val builder = MediaSession.Builder(this, player).setCallback(SessionAccess(packageName, applicationInfo.uid))
        packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
            builder.setSessionActivity(PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE))
        }
        session = builder.build()

        scope.launch {
            PlaybackDsp.settings.collect { settings ->
                val next = PlaybackParameters(settings.speed, settings.pitchRatio)
                if (player.playbackParameters != next) player.playbackParameters = next
            }
        }
        scope.launch {
            PlaybackDsp.profile.collect { profile ->
                if (profile != listeningProfile) {
                    flushListening()
                    listeningProfile = profile
                    countedUri = null
                    syncListening(player)
                }
            }
        }
        scope.launch {
            while (true) {
                delay(5_000L)
                flushListening()
                if (player.isPlaying) snapshot.store(player)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        flushListening()
        scope.cancel()
        statisticsJob.complete()
        session?.let {
            snapshot.store(it.player)
            it.player.release()
            it.release()
            session = null
        }
        PlaybackDsp.publish(null)
        PlaybackDsp.quality.value = null
        super.onDestroy()
    }

    private fun syncListening(player: Player) {
        val next = player.currentMediaItem.takeIf { player.isPlaying }
        if (next?.mediaId == playing?.mediaId) return
        flushListening()
        playing = next
        checkpoint = SystemClock.elapsedRealtime()
    }

    private fun flushListening() {
        val track = playing ?: return
        val now = SystemClock.elapsedRealtime()
        val duration = (now - checkpoint).coerceAtLeast(0L)
        if (duration == 0L) return
        checkpoint = now
        val profile = listeningProfile
        val starts = if (countedUri == track.mediaId) 0L else 1L
        countedUri = track.mediaId
        statisticsScope.launch {
            try {
                dao.record(
                    TrackListening(
                        profile, track.mediaId, starts, duration, System.currentTimeMillis(),
                        track.mediaMetadata.title?.toString().orEmpty(),
                        track.mediaMetadata.artist?.toString().orEmpty(),
                    )
                )
            } catch (exception: android.database.sqlite.SQLiteException) {
                android.util.Log.w("Rusonix", "Could not save listening statistics.", exception)
            }
        }
    }

    private class SessionAccess(private val ownPackage: String, private val ownUid: Int) : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession, controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            if (controller.packageName == ownPackage && controller.uid == ownUid) {
                return super.onConnect(session, controller)
            }
            if (!controller.isTrusted && !session.isMediaNotificationController(controller)) {
                return MediaSession.ConnectionResult.reject()
            }
            val transport = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                .remove(Player.COMMAND_SET_MEDIA_ITEM).remove(Player.COMMAND_CHANGE_MEDIA_ITEMS)
                .remove(Player.COMMAND_SET_SPEED_AND_PITCH).build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailablePlayerCommands(transport).build()
        }
    }
}

internal fun loadHrir(context: Context): HrirGrid =
    context.assets.open("kemar.rhri").use(HrirGrid::read)

fun Track.mediaItem(): MediaItem =
    MediaItem.Builder().setMediaId(id).setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setArtist(subtitle)
                .setAlbumTitle(album.takeIf(String::isNotBlank))
                // Share only MediaStore artwork URIs with external media controls.
                .setArtworkUri(artwork?.takeIf { it.authority == "media" })
                .build()
        ).build()
