package dev.rusonix.app
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ListItem
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.material3.DropdownMenuItem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import dev.rusonix.library.Track
import dev.rusonix.library.toTrack
import dev.rusonix.library.TrackSource
import dev.rusonix.library.formatTime
import dev.rusonix.library.matches

private enum class LibraryFilter(val label: String) { Tracks("Tracks"), Playlists("Playlists"), Offline("Offline"), Albums("Albums"), Artists("Artists"), Recent("Recently added"), Online("Online"), Favorites("Favorites") }

@UnstableApi
@Composable
fun LibraryScreen(
    tracks: List<Track>, appearance: Appearance, player: PlayerState, canScan: Boolean, scanning: Boolean,
    model: RusonixModel, scan: () -> Unit, import: () -> Unit, options: (Track) -> Unit, downloads: () -> Unit,
) {
    val playlists by model.playlists.collectAsStateWithLifecycle()
    val entries by model.entries.collectAsStateWithLifecycle()
    val favorites by model.favorites.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.Tracks) }
    var playlistId by rememberSaveable { mutableStateOf<String?>(null) }
    var addPlaylist by rememberSaveable { mutableStateOf(false) }
    var deletePlaylist by rememberSaveable { mutableStateOf(false) }
    var libraryQuery by rememberSaveable { mutableStateOf("") }
    var selecting by rememberSaveable(filter, playlistId) { mutableStateOf(false) }
    val selection = remember(filter, playlistId) { mutableStateListOf<String>() }
    var group by rememberSaveable(filter) { mutableStateOf<String?>(null) }
    val sources by model.offlineSources.collectAsStateWithLifecycle()
    val available = remember(tracks, sources) {
        val lookup = tracks.associateBy { it.id }
        lookup + sources.mapNotNull { link -> lookup[link.uri]?.let { link.source to it } }.toMap()
    }
    val selectedList = playlists.firstOrNull { it.id == playlistId }
    val local = remember(tracks) { tracks.filter { it.source != TrackSource.ONLINE } }
    val visible = remember(tracks, filter, selectedList, entries, favorites, appearance.libraryOrder, libraryQuery, group, available) {
        val filtered = when (filter) {
            LibraryFilter.Albums -> local.filter { group != null && it.album.ifBlank { "Unknown album" } == group }
            LibraryFilter.Artists -> local.filter { group != null && it.subtitle == group }
            LibraryFilter.Recent -> local.sortedByDescending { it.addedAt }
            LibraryFilter.Tracks -> local
            LibraryFilter.Favorites -> tracks.filter { it.id in favorites }
            LibraryFilter.Online -> tracks.filter { it.source == TrackSource.ONLINE && available[it.id]?.source == TrackSource.ONLINE }
            LibraryFilter.Offline -> tracks.filter { it.source == TrackSource.OFFLINE }
            LibraryFilter.Playlists -> {
                entries.filter { it.playlistId == selectedList?.id }.mapNotNull { available[it.uri] }
            }
        }
        val matching = filtered.filter { libraryQuery.isBlank() || it.matches(libraryQuery) }
        if (filter == LibraryFilter.Playlists || filter == LibraryFilter.Recent) matching else when (appearance.libraryOrder) {
            LibraryOrder.TITLE -> matching
            LibraryOrder.ARTIST -> matching.sortedBy { it.artist.lowercase(java.util.Locale.ROOT) }
            LibraryOrder.ALBUM -> matching.sortedBy { it.album.lowercase(java.util.Locale.ROOT) }
            LibraryOrder.RECENT -> matching.sortedByDescending { it.addedAt }
        }
    }
    BoxWithConstraints {
        val columns = when {
            maxWidth >= 730.dp -> 4
            maxWidth >= 520.dp -> 3
            else -> 2
        }
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 16.dp + LocalDockInset.current)) {
            item {
                PageTitle("Library")
                LikedSongs(model)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (choice in LibraryFilter.entries.filter { it != LibraryFilter.Favorites }) FilterChip(
                        selected = filter == choice, onClick = { filter = choice; playlistId = null },
                        label = { Text(choice.label) },
                    )
                }
            }
            if (filter in listOf(LibraryFilter.Albums, LibraryFilter.Artists)) {
                if (group == null) {
                    val groups = local.groupBy { if (filter == LibraryFilter.Albums) it.album.ifBlank { "Unknown album" } else it.subtitle }
                    items(groups.keys.sorted(), key = { "group:$it" }) { name ->
                        val members = groups.getValue(name)
                        ListItem(headlineContent = { Text(name) }, supportingContent = { Text("${members.size} tracks") },
                            leadingContent = { Artwork(members.first(), Modifier.size(50.dp)) }, modifier = Modifier.clickable { group = name })
                    }
                } else item { TextButton({ group = null }) { Text("‹  ${group.orEmpty()}") } }
            }
            if (filter != LibraryFilter.Playlists || selectedList != null) item {
                OutlinedTextField(libraryQuery, { libraryQuery = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Search this collection") })
                Row {
                    TextButton({ selecting = !selecting; selection.clear() }) { Text(if (selecting) "Done" else "Select songs") }
                    if (selecting && selection.isNotEmpty()) TextButton({
                        model.play(visible.filter { it.id in selection }, 0)
                        selecting = false
                        selection.clear()
                    }) { Text("Play selected (${selection.size})") }
                }
            }
            if (filter == LibraryFilter.Tracks) item {
                if (local.isEmpty()) LibraryHero(null, 0, null, appearance, import, import)
                if (!canScan) TextButton(onClick = scan, modifier = Modifier.padding(top = 3.dp)) {
                    Icon(Icons.Rounded.Search, null, Modifier.size(18.dp))
                    Text("Scan device music", Modifier.padding(start = 8.dp))
                }
                if (scanning) Text("Scanning device music…", Modifier.padding(vertical = 9.dp))
                if (local.isNotEmpty()) SectionTitle("On this device", "${local.size}")
            }
            if (filter == LibraryFilter.Offline) item {
                FilledTonalButton(onClick = downloads) { Text("Manage downloads") }
                if (visible.isEmpty()) EmptyPanel("No offline downloads", "Save a direct audio link to keep it on this device.", appearance)
            }
            if (filter == LibraryFilter.Favorites && visible.isEmpty()) item {
                EmptyPanel("No favorites yet", "Open a track menu to save it here.", appearance)
            }
            if (filter == LibraryFilter.Online && visible.isEmpty()) item {
                EmptyPanel("No saved audio links", "Use Add music → Play an audio link.", appearance)
            }
            if (filter == LibraryFilter.Playlists) {
                if (selectedList == null) {
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Playlists", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                            FilledTonalButton(onClick = { addPlaylist = true }) {
                                Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                                Text("New", Modifier.padding(start = 6.dp))
                            }
                        }
                    }
                    if (playlists.isEmpty()) item {
                        EmptyPanel("Make a playlist", "Open a track’s menu to add it to a playlist.", appearance)
                    }
                    items(playlists, key = { it.id }) { list ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { playlistId = list.id }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null, Modifier.padding(horizontal = 10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(list.name, style = MaterialTheme.typography.titleMedium)
                                Text("${entries.count { it.playlistId == list.id }} tracks", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                } else item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { playlistId = null }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to playlists") }
                        Text(selectedList.name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        TextButton(onClick = { deletePlaylist = true }) { Text("Delete") }
                    }
                    if (visible.isEmpty()) EmptyPanel("No available tracks", "Add music using a track’s menu.", appearance)
                    else FilledTonalButton(onClick = { model.play(visible, 0) }, modifier = Modifier.padding(vertical = 8.dp)) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp))
                        Text("Play playlist", Modifier.padding(start = 6.dp))
                    }
                }
            }
            if (appearance.layout == LibraryLayout.GRID) {
                items(visible.chunked(columns), key = { row -> row.first().id }) { row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        for (track in row) {
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                                .clickable { model.play(visible, visible.indexOf(track)) }) {
                                Artwork(track, Modifier.fillMaxWidth().aspectRatio(1f), round = appearance.roundArtwork)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(track.title, Modifier.weight(1f).padding(start = 2.dp),
                                        style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    IconButton(onClick = { options(track) }, modifier = Modifier.size(44.dp)) {
                                        Icon(Icons.Rounded.MoreHoriz, "Options for ${track.title}")
                                    }
                                }
                                Text(track.subtitle, Modifier.padding(start = 2.dp), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (selectedList != null) TextButton(onClick = { model.removeFromPlaylist(selectedList, track) }) {
                                    Text("Remove")
                                }
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            } else items(visible, key = { it.id }) { track ->
                if (selecting) {
                    val toggle = { if (track.id in selection) selection.remove(track.id) else selection.add(track.id); Unit }
                    ListItem(headlineContent = { Text(track.title) }, supportingContent = { Text(track.subtitle) },
                        trailingContent = { Checkbox(track.id in selection, { toggle() }) }, modifier = Modifier.clickable { toggle() })
                } else TrackRow(track, appearance.layout == LibraryLayout.COMPACT, player.current?.id == track.id,
                    { model.play(visible, visible.indexOf(track)) }, { options(track) },
                    selectedList?.let { { model.removeFromPlaylist(it, track); Unit } }, appearance.roundArtwork)
            }
        }
    }
    if (addPlaylist) NameDialog("New playlist", "Playlist name", { addPlaylist = false }) {
        model.createPlaylist(it)
        addPlaylist = false
    }
    if (deletePlaylist && selectedList != null) AlertDialog(
        onDismissRequest = { deletePlaylist = false }, title = { Text("Delete ${selectedList.name}?") },
        text = { Text("Your audio files will stay in the library.") },
        confirmButton = {
            TextButton(onClick = {
                model.deletePlaylist(selectedList.id)
                deletePlaylist = false
                playlistId = null
            }) { Text("Delete playlist") }
        },
        dismissButton = { TextButton(onClick = { deletePlaylist = false }) { Text("Cancel") } },
    )
}

@Composable
private fun LibraryHero(
    featured: Track?, total: Int, current: String?, appearance: Appearance, import: () -> Unit, play: () -> Unit,
) {
    val theme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(26.dp)
    Surface(shape = shape, color = panelColor(appearance), border = BorderStroke(1.dp, theme.outlineVariant)) {
        Row(
            Modifier.fillMaxWidth().background(
                Brush.linearGradient(listOf(theme.primaryContainer.copy(alpha = 0.65f), Color.Transparent)),
            ).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(15.dp),
        ) {
            Artwork(featured, Modifier.size(91.dp), corner = 20)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    if (featured == null) "Music on your device" else featured.title,
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(if (featured == null) "Add files to listen offline." else "$total tracks on this device",
                    style = MaterialTheme.typography.bodySmall, color = theme.onSurfaceVariant)
                Button(onClick = if (featured == null) import else play) {
                    Icon(if (featured == null) Icons.Rounded.FolderOpen else Icons.Rounded.PlayArrow, null,
                        Modifier.size(17.dp))
                    Text(if (featured == null) "Choose files" else if (featured.id == current) "Play / pause" else "Play",
                        Modifier.padding(start = 5.dp), maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun TrackRow(
    track: Track, compact: Boolean, active: Boolean, play: () -> Unit, options: () -> Unit,
    remove: (() -> Unit)? = null, roundArtwork: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp))
            .background(if (active) colors.primaryContainer.copy(alpha = 0.45f) else Color.Transparent)
            .clickable(onClick = play).padding(start = 5.dp, end = 2.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Artwork(track, Modifier.size(if (compact) 38.dp else 49.dp), corner = 10, round = roundArtwork)
        Column(Modifier.weight(1f)) {
            Text(track.title, style = MaterialTheme.typography.titleSmall,
                color = if (active) colors.primary else colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(track.subtitle, track.album).filter(String::isNotBlank).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (track.source == TrackSource.OFFLINE) Icon(Icons.Rounded.Download, "Available offline",
            Modifier.size(17.dp), tint = colors.tertiary)
        if (track.durationMs > 0 && remove == null) Text(formatTime(track.durationMs), style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant)
        if (remove != null) TextButton(onClick = remove) { Text("Remove") }
        IconButton(onClick = options, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.MoreHoriz, "Options for ${track.title}")
        }
    }
}

@UnstableApi
@Composable
fun SearchScreen(
    tracks: List<Track>, appearance: Appearance, model: RusonixModel, options: (Track) -> Unit,
    openLink: (android.net.Uri) -> Unit, directLink: () -> Unit,
) {
    val query = model.searchText
    val source = model.sourceTab
    val commons by model.commonsResults.collectAsStateWithLifecycle()
    val nextPage by model.nextPage.collectAsStateWithLifecycle()
    var details by remember { mutableStateOf<LicensedSong?>(null) }
    var video by rememberSaveable { mutableStateOf<String?>(null) }
    var playlist by rememberSaveable { mutableStateOf<String?>(null) }
    var channel by rememberSaveable { mutableStateOf<String?>(null) }
    val featured by model.featuredVideos.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(source) { if (source == "YouTube") model.loadVideoFeeds() }
    var key by remember { mutableStateOf("") }
    var showKey by rememberSaveable { mutableStateOf(false) }
    val kind = model.discoveryKind
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val error by model.youtubeError.collectAsStateWithLifecycle()
    val results by model.youtubeResults.collectAsStateWithLifecycle()
    val loading by model.searchingYouTube.collectAsStateWithLifecycle()
    var typing by remember { mutableStateOf(false) }
    var completions by remember { mutableStateOf(emptyList<String>()) }
    androidx.compose.runtime.LaunchedEffect(query, typing, source) {
        completions = emptyList()
        if (typing && source == "YouTube" && query.isNotBlank()) {
            kotlinx.coroutines.delay(300)
            completions = try { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                dev.rusonix.library.MusicCatalog.suggestions(query.trim())
            } } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                model.recentQueries.filter { it.contains(query, true) }.take(5)
            }
        }
    }
    fun submit(term: String) {
        typing = false
        keyboard?.hide()
        model.searchText = term
        model.searchCatalog(term, key, kind)
    }
    androidx.compose.runtime.LaunchedEffect(query, source, typing, model.musicCategory) {
        if (typing && query.isNotBlank() && source == "YouTube") {
            kotlinx.coroutines.delay(480)
            model.searchCatalog(query, key, kind)
        }
    }
    val visible = remember(tracks, query) { tracks.filter { it.source != TrackSource.ONLINE && it.matches(query) } }
    LazyColumn(contentPadding = dockPadding(20.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Search", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                if (source == "YouTube") IconButton(onClick = { showKey = !showKey }) {
                    Icon(Icons.Rounded.Tune, "YouTube Data API settings")
                }
            }
            OutlinedTextField(query, { typing = true; model.searchText = it.take(160); model.clearDiscovery() }, Modifier.fillMaxWidth().padding(top = 8.dp),
                label = { Text("Tracks, artists, albums") }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                singleLine = true, shape = RoundedCornerShape(28.dp),
                trailingIcon = { if (query.isNotBlank()) IconButton({ model.searchText = ""; model.clearDiscovery() }) {
                    Icon(androidx.compose.material.icons.Icons.Rounded.Close, "Clear search")
                } },
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = panelColor(appearance), unfocusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = .28f)),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = {
                    keyboard?.hide()
                    if (query.isNotBlank() && (source == "Commons" || source == "YouTube")) submit(query)
                }))
            if (typing && source == "YouTube") completions.forEach { term ->
                Row(Modifier.fillMaxWidth().clickable { submit(term) }.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.Search, null, Modifier.size(18.dp)); Text(term)
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (tab in listOf("YouTube", "Commons", "On device")) FilterChip(source == tab, {
                    if (source != tab) { model.clearDiscovery(); model.sourceTab = tab }
                }, shape = RoundedCornerShape(50), label = { Text(tab) })
            }
        }
        if (query.isBlank() && model.recentQueries.isNotEmpty()) item {
            SectionTitle("Recent searches")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (term in model.recentQueries) FilterChip(false, { model.searchText = term; model.clearDiscovery() }, label = { Text(term) })
                TextButton(onClick = model::clearRecentQueries) { Text("Clear") }
            }
        }
        if (source == "Commons") {
            item {
                Text("Open music archive", style = MaterialTheme.typography.titleLarge)
                Text("Play or save openly licensed recordings from Wikimedia Commons.", style = MaterialTheme.typography.bodyMedium)
                FilledTonalButton(enabled = query.isNotBlank() && !loading, onClick = { model.searchCatalog(query) }) { Text("Search Commons") }
                TextButton(onClick = directLink) { Text("Play a direct audio link") }
                if (loading) CircularProgressIndicator(Modifier.size(24.dp))
            }
            error?.let { item { EmptyPanel("Search unavailable", it, appearance) } }
            if (commons?.isEmpty() == true) item { Text("No playable tracks on this page. Try another song or artist.") }
            items(commons.orEmpty(), key = { it.page.toString() }) { song ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { model.playSong(song) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (song.artwork != null) DiscoveryArtwork(song.artwork, Modifier.size(48.dp))
                    else Artwork(song.track.toTrack(), Modifier.size(48.dp), corner = 10)
                    Column(Modifier.weight(1f)) {
                        Text(song.track.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(song.track.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (song.track.durationMs > 0) Text(formatTime(song.track.durationMs), style = MaterialTheme.typography.labelSmall)
                    IconButton(onClick = { details = song }) { Icon(Icons.Rounded.MoreHoriz, "Credits and options for ${song.track.title}") }
                }
            }
            if (nextPage != null) item { TextButton(enabled = !loading, onClick = { model.searchCatalog(query, more = true) }) { Text("More tracks") } }
        } else if (source == "On device") {
            if (visible.isEmpty()) item {
                EmptyPanel(if (tracks.isEmpty()) "Your library is empty" else "No matching tracks",
                    if (tracks.isEmpty()) "Add audio from the Library tab." else "Try another artist, album, or track title.", appearance)
            }
            items(visible, key = { it.id }) { track ->
                TrackRow(track, appearance.layout == LibraryLayout.COMPACT, false,
                    { model.play(visible, visible.indexOf(track)) }, { options(track) }, roundArtwork = appearance.roundArtwork)
            }
        } else {
            item {
                youtubeVideoId(query)?.let { id -> Button(onClick = { model.playYouTube(YouTubeResult(id, "YouTube recording", "", DiscoveryKind.VIDEO, null), emptyList()) }) { Text("Play in Rusonix") } }
                if (key.isBlank()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (label in listOf("All", "Songs", "Albums", "Artists", "Playlists")) {
                            FilterChip(model.musicCategory == label, {
                                model.musicCategory = label
                                if (query.isNotBlank()) submit(query)
                            }, label = { Text(label) })
                        }
                    }
                } else Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (category in DiscoveryKind.entries) FilterChip(kind == category, {
                        model.discoveryKind = category; model.clearDiscovery()
                    }, label = { Text(category.label) })
                }
                if (results == null) FilledTonalButton(enabled = query.isNotBlank() && !loading,
                    onClick = { submit(query) }) {
                    if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text("Search music")
                }
                if (showKey) OutlinedTextField(
                    key, { key = it.take(100); model.clearDiscovery() }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Optional YouTube Data API key") }, visualTransformation = PasswordVisualTransformation(),
                    supportingText = { Text("Enable full public YouTube metadata search for this session.") },
                )
            }
            error?.let { message -> item { EmptyPanel("Search unavailable", message, appearance) } }
            if (results?.isEmpty() == true) item { Text("No results in this category.") }
            val suggestions = if (query.isBlank()) featured.values.flatten().filter { it.kind == DiscoveryKind.VIDEO }.take(12) else emptyList()
            if (suggestions.isNotEmpty()) item { SectionTitle("From YouTube Music Explore") }
            val top = results?.firstOrNull()?.takeIf { model.musicCategory == "All" && key.isBlank() && it.kind == DiscoveryKind.VIDEO }
            if (top != null) item {
                Surface(shape = RoundedCornerShape(22.dp), color = panelColor(appearance)) {
                    Column(Modifier.fillMaxWidth().clickable { model.playYouTube(top, results.orEmpty()) }.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Top result", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            DiscoveryArtwork(top.artwork, Modifier.size(76.dp))
                            Column { Text(top.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text(top.channel, style = MaterialTheme.typography.bodyMedium) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Button({ model.playYouTube(top, results.orEmpty()) }, Modifier.weight(1f)) { Icon(Icons.Rounded.PlayArrow, null); Text("Play") }
                            CatalogLike(top, model)
                            CatalogDownload(top, model)
                            var more by remember { mutableStateOf(false) }
                            Box {
                                IconButton({ more = true }) { Icon(Icons.Rounded.MoreHoriz, "Options for ${top.title}") }
                                DropdownMenu(more, { more = false }) {
                                    DropdownMenuItem({ Text("Add to queue") }, { more = false; model.enqueue(model.youtubeTrack(top)) })
                                    DropdownMenuItem({ Text("Watch video") }, { more = false; video = top.id })
                                }
                            }
                        }
                    }
                }
            }
            if (top != null && results.orEmpty().size > 1) item { SectionTitle("More from YouTube") }
            items((results ?: suggestions).distinctBy { it.link }.filter { it.link != top?.link }, key = { it.link.toString() }) { result ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { when (result.kind) {
                        DiscoveryKind.VIDEO -> model.playYouTube(result, results ?: suggestions)
                        DiscoveryKind.CHANNEL -> channel = result.id
                        DiscoveryKind.PLAYLIST -> playlist = result.id
                    } }
                        .padding(vertical = 9.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DiscoveryArtwork(result.artwork, Modifier.size(66.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(result.title, style = MaterialTheme.typography.titleSmall, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        Text(listOf(result.channel, if (result.durationMs > 0) dev.rusonix.library.formatTime(result.durationMs) else "").filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (result.kind == DiscoveryKind.VIDEO) {
                        CatalogLike(result, model)
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreHoriz, "Options for ${result.title}") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text("Add to queue") }, { menu = false; model.enqueue(model.youtubeTrack(result)) })
                                DropdownMenuItem({ Text(if (downloaded(result, model)) "Downloaded" else "Download") }, { menu = false; model.downloadYouTube(result) })
                                DropdownMenuItem({ Text("Watch video") }, { menu = false; video = result.id })
                            }
                        }
                    } else Icon(Icons.Rounded.PlayArrow, "Open in Rusonix", Modifier.size(20.dp))
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
            if (nextPage != null) item {
                TextButton(enabled = !loading, onClick = { model.searchCatalog(query, key, kind, more = true) }) { Text("More results") }
            }
        }
    }
    video?.let { id -> YouTubePlayer(id, results ?: featured.values.flatten().filter { it.kind == DiscoveryKind.VIDEO }.take(12), { if (model.player.value.playing) model.togglePlayback() }) { video = null } }
    playlist?.let { id -> results.orEmpty().firstOrNull { it.id == id }?.let { collection ->
        ExploreCollection(collection, model) { playlist = null }
    } }
    channel?.let { id -> PublisherDialog(id, { channel = null }, { row, rows -> model.playYouTube(row, rows); channel = null }) }
    details?.let { song ->
        AlertDialog(onDismissRequest = { details = null }, title = { Text(song.track.title) },
            text = { Column {
                Text(song.track.artist)
                TextButton(onClick = { openLink(song.page) }) { Text("Recording credits") }
                TextButton(onClick = { openLink(song.license) }) { Text(song.licenseName) }
                TextButton(onClick = { model.playSong(song, queue = true); details = null }) { Text("Add to queue") }
                TextButton(onClick = {
                    model.downloadSong(song)
                    details = null
                }) { Text("Save offline") }
            } }, confirmButton = { TextButton(onClick = { details = null }) { Text("Close") } })
    }
}

@Composable
fun PageTitle(title: String) = Text(
    title, style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onBackground,
    fontWeight = FontWeight.Bold,
)

@Composable
fun SectionTitle(title: String, detail: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 15.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        if (detail != null) Text(detail, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun EmptyPanel(title: String, text: String, appearance: Appearance) {
    Surface(Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(21.dp), color = panelColor(appearance)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun NameDialog(title: String, label: String, dismiss: () -> Unit, confirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = dismiss, title = { Text(title) },
        text = { OutlinedTextField(name, { name = it.take(50) }, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { confirm(name.trim()) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}
