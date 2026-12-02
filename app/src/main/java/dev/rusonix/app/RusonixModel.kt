package dev.rusonix.app
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import dev.rusonix.audio.AudioSettings
import dev.rusonix.library.AudioHttp
import dev.rusonix.library.SavedTrack
import dev.rusonix.library.DspPreset
import dev.rusonix.library.LibraryDatabase
import dev.rusonix.library.ListenerProfile
import dev.rusonix.library.LocalLibrary
import dev.rusonix.library.Mp3Export
import dev.rusonix.library.Playlist
import dev.rusonix.library.PlaylistEntry
import dev.rusonix.library.Track
import dev.rusonix.library.TrackSource
import dev.rusonix.library.TrackTags
import dev.rusonix.library.toTrack
import dev.rusonix.playback.AudioExport
import dev.rusonix.playback.PlaybackDsp
import dev.rusonix.playback.PlaybackService
import dev.rusonix.playback.mediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.max

val audioPermission: String get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
else Manifest.permission.READ_EXTERNAL_STORAGE

data class QueueItem(val id: String, val title: String, val artist: String)

data class PlayerState(
    val ready: Boolean = false,
    val items: List<QueueItem> = emptyList(),
    val index: Int = -1,
    val playing: Boolean = false,
    val loading: Boolean = false,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val duration: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
) {
    val current: QueueItem? get() = items.getOrNull(index)
}


data class ExportRequest(
    val track: Track, val trim: LongRange? = null, val applyEffects: Boolean = false, val embedMp3Tags: Boolean = false,
)

@UnstableApi
class RusonixModel(application: Application) : AndroidViewModel(application) {
    private val context: Application get() = getApplication<Application>()
    private val dao = LibraryDatabase.dao(context)
    private val library = LocalLibrary(context)
    private val preferences = SettingsStore(context)
    private val downloads = DownloadQueue(context)
    private val youtube = YouTube(context)
    private val mediaStore = MutableStateFlow(emptyList<Track>())
    private var scan: Job? = null
    private var pendingScan: Job? = null
    private val mediaChanges = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            pendingScan?.cancel()
            pendingScan = viewModelScope.launch {
                delay(300)
                refresh()
            }
        }
    }
    private var searchJob: Job? = null
    private var searchGeneration = 0
    private var audioSaveJob: Job? = null
    private var appearanceSaveJob: Job? = null
    private var controller: MediaController? = null
    private val connection = MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java)))
        .buildAsync()

    val hasAccess = MutableStateFlow(context.checkSelfPermission(audioPermission) == PackageManager.PERMISSION_GRANTED)
    val scanning = MutableStateFlow(false)
    val player = MutableStateFlow(PlayerState())
    val playbackPosition = MutableStateFlow(0L)
    val appearance = MutableStateFlow(Appearance())
    val activeProfile = MutableStateFlow("Personal")
    val audio = PlaybackDsp.settings
    val signal = PlaybackDsp.signal
    val quality = PlaybackDsp.quality
    val lyricsRevision = MutableStateFlow(0)
    var pendingLyrics: String? = null
    val notices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val transfers = downloads.transfers.stateIn(viewModelScope, SharingStarted.WhileSubscribed(3000), emptyList())
    val exporting = MutableStateFlow(false)
    var pendingExport: ExportRequest? = null
    var searchText by androidx.compose.runtime.mutableStateOf("")
    var discoveryKind by androidx.compose.runtime.mutableStateOf(DiscoveryKind.VIDEO)
    private val catalogPrefs = context.getSharedPreferences("catalog", 0)
    var recentQueries by androidx.compose.runtime.mutableStateOf(
        runCatching {
            val rows = org.json.JSONArray(catalogPrefs.getString("recent", "[]"))
            List(rows.length()) { rows.getString(it) }
        }.getOrDefault(emptyList<String>())
    )
        private set

    fun clearRecentQueries() {
        recentQueries = emptyList()
        catalogPrefs.edit().remove("recent").apply()
    }

    fun credit(id: String): String? = catalogPrefs.getString("credit:$id", null)

    private fun rememberRecording(song: LicensedSong) {
        val uri = song.track.uri
        val metadata = catalogPrefs.edit().putString("credit:$uri", song.credit)
            .putString("title:$uri", song.track.title).putString("artist:$uri", song.track.artist)
        song.artwork?.let { metadata.putString("cover:$uri", it.toString()) }
        metadata.apply()
    }

    fun downloadSong(song: LicensedSong) {
        rememberRecording(song)
        notify(startDownload(song.track.uri) ?: "Saving to Library · Offline")
    }

    var sourceTab by androidx.compose.runtime.mutableStateOf("YouTube")
    var musicCategory by androidx.compose.runtime.mutableStateOf("All")
    val featuredVideos = MutableStateFlow<Map<String, List<YouTubeResult>>>(emptyMap())
    internal val exploreMoods = MutableStateFlow(emptyList<ExploreMood>())
    val nextExplorePage = MutableStateFlow<String?>(null)
    val loadingVideos = MutableStateFlow(false)
    val unavailableFeeds = MutableStateFlow(emptyList<String>())
    private var lastFeedAttempt: Long? = null

    fun loadVideoFeeds(retry: Boolean = false, more: Boolean = false) {
        val now = android.os.SystemClock.elapsedRealtime()
        val cursor = if (more) nextExplorePage.value ?: return else null
        if (loadingVideos.value || !more && !retry && lastFeedAttempt?.let { now - it < 30 * 60_000 } == true) return
        lastFeedAttempt = now
        loadingVideos.value = true
        viewModelScope.launch {
            try {
                val page = ExploreFeed.load(cursor = cursor)
                if (!more) check(page.shelves.isNotEmpty())
                val merged = if (more) featuredVideos.value.toMutableMap() else linkedMapOf()
                page.shelves.forEach { (name, rows) -> merged[name] = (merged[name].orEmpty() + rows).distinctBy { it.id } }
                featuredVideos.value = merged
                exploreMoods.value = ((if (more) exploreMoods.value else emptyList()) + page.moods).distinctBy { it.key }
                nextExplorePage.value = page.next?.takeUnless { it == cursor }
                unavailableFeeds.value = emptyList()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                unavailableFeeds.value = listOf("Explore")
                lastFeedAttempt = null
            } finally { loadingVideos.value = false }
        }
    }
    val commonsResults = MutableStateFlow<List<LicensedSong>?>(null)
    val nextPage = MutableStateFlow<String?>(null)
    val youtubeResults = MutableStateFlow<List<YouTubeResult>?>(null)
    val searchingYouTube = MutableStateFlow(false)
    val youtubeError = MutableStateFlow<String?>(null)
    val tracks = combine(mediaStore, dao.saved(), dao.tags()) { local, saved, tags ->
        val overrides = tags.associateBy { it.uri }
        (local + saved.map { it.toTrack() }).distinctBy { it.id }.map { track ->
            val fields = overrides[track.id]
            if (fields == null) track else track.copy(title = fields.title, artist = fields.artist, album = fields.album)
        }.sortedBy { it.title.lowercase(java.util.Locale.ROOT) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val profiles = dao.profiles().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val playlists = combine(dao.playlists(), activeProfile) { lists, profile ->
        lists.filter { it.profile == profile }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val offlineSources = dao.sources().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    fun likeId(track: Track): String = offlineSources.value.firstOrNull { it.uri == track.id }?.source ?: track.id

    val favorites = combine(dao.favorites(), activeProfile) { rows, profile ->
        rows.filter { it.profile == profile }.map { it.uri }.toSet()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    fun toggleFavorite(track: Track) {
        val profile = activeProfile.value
        viewModelScope.launch {
            perform("Could not update favorites.") {
                val id = likeId(track)
                val online = if (id.startsWith("https://")) SavedTrack(id, track.title, track.artist, track.album,
                    track.durationMs, track.mime, null) else null
                dao.toggleLike(profile, id, online)
            }
        }
    }

    val entries = dao.playlistEntries().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val listening = combine(dao.listening(), activeProfile) { rows, profile ->
        rows.filter { it.profile == profile }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val presets = combine(dao.presets(), activeProfile) { presets, profile ->
        presets.filter { it.profile == profile }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        context.contentResolver.registerContentObserver(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, mediaChanges,
        )
        connection.addListener({
            try {
                val connected = connection.get()
                controller = connected
                connected.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) { updatePlayer(connected) }

                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        android.util.Log.w("RusonixPlayback", "Playback failed (code ${error.errorCode}).")
                        notify("Could not play this audio. Check that the file or connection is still available, then tap Play to retry.")
                    }
                })
                updatePlayer(connected)
            } catch (exception: Exception) {
                if (!connection.isCancelled) notify("The playback session could not connect.")
            }
        }, ContextCompat.getMainExecutor(context))
        viewModelScope.launch {
            while (true) {
                delay(250)
                controller?.let { if (it.isPlaying) playbackPosition.value = max(0, it.currentPosition) }
            }
        }
        viewModelScope.launch {
            perform("Could not read local settings.") {
                dao.saveProfile(ListenerProfile("Personal"))
                val saved = preferences.settings.first()
                appearance.value = Appearance(
                    palette = if (saved.appearance.palette == Palette.LIGHT) Palette.LIGHT else Palette.GLASS,
                    libraryOrder = saved.appearance.libraryOrder, expertStudio = saved.appearance.expertStudio)
                activate(saved.profile, saved.audio)
            }
        }
        refresh()
    }

    fun refresh() {
        hasAccess.value = context.checkSelfPermission(audioPermission) == PackageManager.PERMISSION_GRANTED
        scan?.cancel()
        if (!hasAccess.value) {
            mediaStore.value = emptyList()
            scanning.value = false
            return
        }
        scan = viewModelScope.launch {
            scanning.value = true
            try {
                perform("Could not scan device audio.") { mediaStore.value = library.deviceTracks() }
            } finally {
                scanning.value = false
            }
        }
    }

    fun import(uris: List<Uri>) = viewModelScope.launch {
        var imported = 0
        for (uri in uris.distinct()) {
            try {
                dao.save(library.import(uri))
                imported++
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A cloud document can fail independently of the other selected files.
            }
        }
        val count = uris.distinct().size
        if (count > 0) {
            notify(if (imported == count) "Imported $imported audio file(s)." else "Imported $imported of $count audio files.")
        }
    }

    fun startDownload(url: String): String? = try {
        val source = dev.rusonix.library.AudioHttp.canonicalSource(url)
        require(source.length <= 3000) { "The audio link is too long." }
        viewModelScope.launch {
            perform("Could not start download.") {
                val saved = dao.offline(source)
                if (saved != null && withContext(Dispatchers.IO) {
                        library.managedFile(Uri.parse(saved.uri))?.let { it.isFile && it.length() > 0 } == true
                    }) notify("Already downloaded")
                else { downloads.enqueue(source); notify("Saving to Library · Offline") }
            }
        }
        null
    } catch (failure: IllegalArgumentException) {
        failure.message ?: "Enter a direct HTTPS audio URL."
    }

    fun pauseDownload(key: String) = downloads.pause(key)
    fun cancelDownload(key: String) = viewModelScope.launch {
        perform("Could not cancel this transfer.") { downloads.cancel(key) }
    }
    fun retryDownload(key: String) = downloads.retry(key)

    fun addDirectTrack(url: String, name: String, playNow: Boolean): String? {
        val validated = try {
            AudioHttp.url(url).toASCIIString().also {
                require(it.length <= 3000) { "The audio link is too long." }
            }
        } catch (failure: IllegalArgumentException) {
            return failure.message ?: "Enter a direct HTTPS audio URL."
        }
        val uri = Uri.parse(validated)
        val title = name.trim().ifBlank { uri.lastPathSegment.orEmpty().take(100).ifBlank { "Online audio" } }
        val saved = SavedTrack(validated, title, "", "", 0, "audio/*", null)
        viewModelScope.launch {
            perform("Could not add this audio link.") {
                dao.save(saved)
                if (playNow) play(listOf(saved.toTrack()), 0) else enqueue(saved.toTrack())
            }
        }
        return null
    }

    fun publishToMusic(track: Track) = viewModelScope.launch {
        perform("Could not save this copy to Music.") {
            library.publishToMusic(track)
            refresh()
            notify("Saved a copy to Music/Rusonix.")
        }
    }

    fun forget(track: Track) = viewModelScope.launch {
        if (track.source == TrackSource.DEVICE) return@launch
        perform("Could not remove the source from Rusonix.") {
            controller?.let { connected ->
                val indices = (0 until connected.mediaItemCount).filter { connected.getMediaItemAt(it).mediaId == track.id }
                for (item in indices.reversed()) connected.removeMediaItem(item)
            }
            if (track.source == TrackSource.OFFLINE) dev.rusonix.library.DirectAudio(library, dao).forget(track)
            else dao.forget(track.id)
            withContext(Dispatchers.IO) {
                if (track.source == TrackSource.PICKED) runCatching {
                    context.contentResolver.releasePersistableUriPermission(track.uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            notify("Removed from Rusonix.")
        }
    }

    fun saveTags(track: Track, title: String, artist: String, album: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            perform("Could not save track details.") {
                val edited = track.copy(title = title.trim(), artist = artist.trim(), album = album.trim())
                dao.saveTags(TrackTags(track.id, edited.title, edited.artist, edited.album))
                controller?.let { connected ->
                    for (index in 0 until connected.mediaItemCount) {
                        if (connected.getMediaItemAt(index).mediaId == track.id) {
                            connected.replaceMediaItem(index, edited.mediaItem())
                        }
                    }
                }
                notify("Saved library metadata.")
            }
        }
    }

    fun export(request: ExportRequest, target: Uri) {
        if (exporting.value) return
        viewModelScope.launch {
            exporting.value = true
            try {
                perform("Could not export audio.") {
                    val trim = request.trim
                    when {
                        trim != null -> AudioExport(context).render(
                            request.track.uri, target, trim.first, trim.last, audio.value.takeIf { request.applyEffects },
                        )
                        request.embedMp3Tags -> Mp3Export(context).write(request.track, target)
                        else -> library.copy(request.track.uri, target)
                    }
                    notify("Audio file exported.")
                }
            } finally {
                exporting.value = false
            }
        }
    }

    fun clearDiscovery() {
        searchGeneration++
        searchJob?.cancel()
        commonsResults.value = null
        nextPage.value = null
        youtubeResults.value = null
        youtubeError.value = null
        searchingYouTube.value = false
    }

    fun searchCatalog(query: String, key: String = "", kind: DiscoveryKind = DiscoveryKind.VIDEO, more: Boolean = false) {
        val cursor = if (more) nextPage.value ?: return else null
        if (more && searchingYouTube.value) return
        if (!more) {
            clearDiscovery()
            if (query.isNotBlank()) {
                recentQueries = (listOf(query.trim().take(160)) + recentQueries).distinct().take(6)
                catalogPrefs.edit().putString("recent", org.json.JSONArray(recentQueries).toString()).apply()
            }
        }
        val generation = searchGeneration
        val commons = sourceTab == "Commons"
        searchJob = viewModelScope.launch {
            searchingYouTube.value = true
            youtubeError.value = null
            try {
                if (commons) {
                    val page = Commons.search(query, cursor)
                    if (generation != searchGeneration) return@launch
                    commonsResults.value = (commonsResults.value.orEmpty() + page.entries).distinctBy { it.page }
                    nextPage.value = page.next
                } else {
                    val page = if (key.isBlank()) if (musicCategory == "All" && cursor == null) kotlinx.coroutines.coroutineScope {
                            val songs = async {
                                try { catalogMusicSearch(query, "Songs", null) }
                                catch (e: Exception) { if (e is CancellationException) throw e; null }
                            }
                            val all = try { catalogMusicSearch(query, "All", null) }
                                catch (e: Exception) {
                                    if (e is CancellationException) throw e
                                    songs.await() ?: throw e
                                }
                            CatalogPage((songs.await()?.entries.orEmpty().take(1) + all.entries).distinctBy { it.link }, all.next)
                        } else catalogMusicSearch(query, musicCategory, cursor)
                        else youtube.search(query, key, kind, cursor)
                    if (generation != searchGeneration) return@launch
                    youtubeResults.value = (youtubeResults.value.orEmpty() + page.entries).distinctBy { it.link }
                    nextPage.value = page.next
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (generation == searchGeneration) {
                    android.util.Log.w("RusonixSearch", "Search failed: ${failure.javaClass.simpleName}")
                    youtubeError.value = safeError(failure, "Search could not connect. Check your network and retry.")
                }
            } finally {
                if (searchGeneration == generation) searchingYouTube.value = false
            }
        }
    }

    fun youtubeTrack(row: YouTubeResult): Track {
        val uri = row.link.toString()
        catalogPrefs.edit().putString("title:$uri", row.title).putString("artist:$uri", row.channel)
            .putString("album:$uri", row.album).putString("cover:$uri", row.artwork?.toString() ?: "https://i.ytimg.com/vi/${row.id}/hqdefault.jpg").putString("credit:$uri", row.channel + " · YouTube").apply()
        return SavedTrack(uri, row.title, row.channel, row.album, row.durationMs, "audio/*", null).toTrack()
    }

    fun playYouTube(row: YouTubeResult, rows: List<YouTubeResult>) {
        val videos = rows.filter { it.kind == DiscoveryKind.VIDEO }.distinctBy { it.id }
        val index = videos.indexOfFirst { it.id == row.id }
        if (index < 0) play(listOf(youtubeTrack(row)), 0)
        else play(videos.map(::youtubeTrack), index)
    }

    fun saveOffline(track: Track) {
        startDownload(track.uri.toString())?.let(::notify)
    }

    fun downloadYouTube(row: YouTubeResult) {
        val track = youtubeTrack(row)
        startDownload(track.uri.toString())?.let(::notify)
    }

    fun playSong(song: LicensedSong, queue: Boolean = false) = viewModelScope.launch {
        perform("Could not add this Commons recording.") {
            rememberRecording(song)
            dao.save(song.track)
            if (queue) enqueue(song.track.toTrack()) else play(listOf(song.track.toTrack()), 0)
        }
    }

    fun createPlaylist(name: String) = viewModelScope.launch {
        if (name.isBlank()) return@launch
        perform("A playlist with that name already exists.") {
            dao.createPlaylist(Playlist(UUID.randomUUID().toString(), activeProfile.value, name.trim()))
        }
    }

    fun deletePlaylist(id: String) = viewModelScope.launch {
        perform("Could not delete the playlist.") { dao.deletePlaylist(id) }
    }

    fun addToPlaylist(playlist: Playlist, track: Track) = viewModelScope.launch {
        perform("Could not add the track.") {
            dao.add(PlaylistEntry(playlist.id, track.id, System.currentTimeMillis()))
            notify("Saved to ${playlist.name}.")
        }
    }

    fun removeFromPlaylist(playlist: Playlist, track: Track) = viewModelScope.launch {
        perform("Could not remove the track.") { dao.remove(playlist.id, track.id) }
    }

    fun switchProfile(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            perform("Could not switch profiles.") {
                audioSaveJob?.join()
                val profile = name.trim()
                dao.saveProfile(ListenerProfile(profile))
                preferences.profile(profile)
                activate(profile, preferences.settings.first().audio)
            }
        }
    }

    private fun activate(profile: String, settings: AudioSettings) {
        activeProfile.value = profile
        PlaybackDsp.profile.value = profile
        audio.value = settings
    }

    fun setAudio(settings: AudioSettings) {
        val profile = activeProfile.value
        audio.value = settings
        audioSaveJob?.cancel()
        audioSaveJob = viewModelScope.launch {
            perform("Could not save audio settings.") { preferences.audio(profile, settings) }
        }
    }

    fun savePreset(name: String) = viewModelScope.launch {
        if (name.isBlank()) return@launch
        perform("Could not save the preset.") {
            dao.savePreset(DspPreset(name.trim(), activeProfile.value, encodeAudio(audio.value)))
            notify("Preset saved.")
        }
    }

    fun deletePreset(name: String) = viewModelScope.launch {
        perform("Could not delete the preset.") { dao.deletePreset(activeProfile.value, name) }
    }

    fun setAppearance(settings: Appearance) {
        appearance.value = settings
        appearanceSaveJob?.cancel()
        appearanceSaveJob = viewModelScope.launch {
            perform("Could not save appearance.") { preferences.appearance(settings) }
        }
    }

    fun importLyrics(uri: Uri) {
        val id = pendingLyrics
        pendingLyrics = null
        if (id != null) viewModelScope.launch {
            perform("Could not import this UTF-8 lyrics file.") {
                LocalLyrics(context).import(id, uri)
                lyricsRevision.value++
            }
        }
    }

    private fun javaFileExists(path: String) = java.io.File(path).isFile

    fun play(list: List<Track>, index: Int) {
        if (index !in list.indices) return
        control { connected ->
            val localIds = offlineSources.value.associate { it.source to it.uri }
            val known = tracks.value.associateBy { it.id }
            val queue = list.map { track ->
                localIds[track.id]?.let(known::get)?.takeIf { it.uri.path?.let(::javaFileExists) == true } ?: track
            }
            connected.setMediaItems(queue.map(Track::mediaItem), index, 0)
            connected.prepare()
            connected.play()
        }
    }

    fun enqueue(track: Track) = control { connected ->
        val empty = connected.mediaItemCount == 0
        connected.addMediaItem(track.mediaItem())
        if (empty) connected.prepare()
        notify("Added to queue.")
    }

    fun togglePlayback() = control {
        when {
            it.playbackState == Player.STATE_ENDED -> {
                it.seekToDefaultPosition()
                it.play()
            }
            it.playbackState == Player.STATE_IDLE -> {
                it.prepare()
                it.play()
            }
            it.playWhenReady -> it.pause()
            else -> it.play()
        }
    }
    fun previous() = control { it.seekToPrevious() }
    fun next() = control { it.seekToNext() }
    fun seek(position: Long) = control { it.seekTo(position) }
    fun choose(index: Int) = control {
        if (index in 0 until it.mediaItemCount) {
            it.seekToDefaultPosition(index)
            if (it.playbackState == Player.STATE_IDLE) it.prepare()
            it.play()
        }
    }
    fun removeFromQueue(index: Int) = control {
        if (index in 0 until it.mediaItemCount) it.removeMediaItem(index)
    }
    fun shuffle() = control { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    fun cycleRepeat() = control {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    private fun control(action: (MediaController) -> Unit) {
        val connected = controller
        if (connected == null) notify("Playback is still connecting.") else action(connected)
    }

    private fun updatePlayer(connected: MediaController) {
        playbackPosition.value = max(0, connected.currentPosition)
        player.value = PlayerState(
            ready = true,
            items = List(connected.mediaItemCount) { index -> connected.getMediaItemAt(index).toQueueItem() },
            index = connected.currentMediaItemIndex,
            playing = connected.playWhenReady && connected.playbackState != Player.STATE_ENDED,
            loading = connected.playbackState == Player.STATE_BUFFERING,
            hasNext = connected.hasNextMediaItem(),
            hasPrevious = connected.hasPreviousMediaItem(),
            duration = max(0, connected.duration),
            shuffle = connected.shuffleModeEnabled,
            repeat = connected.repeatMode,
        )
    }

    private fun MediaItem.toQueueItem() = QueueItem(
        mediaId, mediaMetadata.title?.toString() ?: "Unknown track", mediaMetadata.artist?.toString().orEmpty(),
    )

    private suspend fun perform(fallback: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            notify(safeError(failure, fallback))
        }
    }

    private fun safeError(failure: Exception, fallback: String): String =
        when (failure) {
            is IllegalArgumentException, is IllegalStateException -> failure.message?.takeIf {
                it.length <= 180 && !it.contains("://") && !it.contains("Exception")
            } ?: fallback
            else -> fallback
        }

    fun notify(message: String) { notices.tryEmit(message) }

    override fun onCleared() {
        context.contentResolver.unregisterContentObserver(mediaChanges)
        MediaController.releaseFuture(connection)
        super.onCleared()
    }
}
