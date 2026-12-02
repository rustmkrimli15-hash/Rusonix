package dev.rusonix.app

import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.rounded.Download
import kotlinx.coroutines.CancellationException
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import dev.rusonix.library.Track
import dev.rusonix.library.TrackSource

@UnstableApi
@Composable
internal fun HomeScreen(tracks: List<Track>, model: RusonixModel, search: (String) -> Unit, library: () -> Unit, add: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var personal by rememberSaveable { mutableStateOf(context.getSharedPreferences("google_identity", 0).contains("musicAccount")) }
    if (personal) {
        PersonalExplore(model) { personal = false }
        return
    }
    val featured by model.featuredVideos.collectAsStateWithLifecycle()
    val nextPage by model.nextExplorePage.collectAsStateWithLifecycle()
    val loading by model.loadingVideos.collectAsStateWithLifecycle()
    val missing by model.unavailableFeeds.collectAsStateWithLifecycle()
    val moods by model.exploreMoods.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val mood = moods.firstOrNull { it.key == selected }
    var moodShelves by remember(mood) { mutableStateOf<Map<String, List<YouTubeResult>>?>(null) }
    var moodError by remember(mood) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var collection by remember { mutableStateOf<YouTubeResult?>(null) }
    LaunchedEffect(mood, retry) {
        mood ?: return@LaunchedEffect
        moodError = false
        try { moodShelves = ExploreFeed.load(mood).shelves }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { moodError = true }
    }
    val shelves = if (mood == null) featured else moodShelves.orEmpty()
    LaunchedEffect(model) { model.loadVideoFeeds() }
    val activity by model.listening.collectAsStateWithLifecycle()
    val lists by model.playlists.collectAsStateWithLifecycle()
    val entries by model.entries.collectAsStateWithLifecycle()
    val lookup = remember(tracks) { tracks.associateBy { it.id } }
    val recent = remember(activity, lookup) { activity.sortedByDescending { it.lastPlayed }.mapNotNull { lookup[it.uri] }.take(10) }
    val added = remember(tracks) { tracks.filter { it.source != TrackSource.ONLINE }.sortedByDescending { it.addedAt }.take(10) }
    val colors = MaterialTheme.colorScheme
    LazyColumn(contentPadding = dockPadding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { PageTitle("Explore") }
                TextButton(onClick = { if (mood == null) model.loadVideoFeeds(true) else retry++ }) { Text("Refresh") }
            }
            Surface(onClick = { search("YouTube") }, shape = MaterialTheme.shapes.large, color = colors.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.Search, null); Text("Find a song or artist")
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(mood == null, { selected = null }, { Text("Discover") }, shape = RoundedCornerShape(50)) }
                item { FilterChip(false, { personal = true }, { Text("For you") }, shape = RoundedCornerShape(50)) }
                items(moods) { choice -> FilterChip(choice == mood, { selected = choice.key }, { Text(choice.title) }, shape = RoundedCornerShape(50)) }
            }
            if (loading || mood != null && moodShelves == null && !moodError) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
            if (moodError || missing.isNotEmpty()) {
                Text("Couldn’t refresh YouTube Music.", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { if (moodError) retry++ else model.loadVideoFeeds(true) }) { Text("Retry") }
            }
            if (mood != null && moodShelves?.isEmpty() == true) Text("No playable collections in this mood.")
        }
        item { LikedSongs(model) }
        val ordered = shelves.entries.sortedByDescending { entry -> entry.value.any { it.kind == DiscoveryKind.VIDEO } }
        for (shelf in ordered) {
            val (name, rows) = shelf
            item(key = "discover:$name") {
                SectionTitle(name)
                ExploreCards(rows, model) { collection = it }
            }

        }
        if (nextPage != null && mood == null) item {
            TextButton(onClick = { model.loadVideoFeeds(more = true) }, enabled = !loading) { Text("More music") }
        }
        if (recent.isNotEmpty()) item { HomeShelf("Recently played", recent, model) }
        if (added.isNotEmpty()) item { HomeShelf("Recently added", added, model) }
        if (added.isEmpty() && recent.isEmpty()) item {
            Surface(onClick = add, shape = MaterialTheme.shapes.large, color = colors.primaryContainer) {
                Column(Modifier.fillMaxWidth().padding(20.dp)) {
                    Text("Add your first track", style = MaterialTheme.typography.titleLarge)
                    Text("Choose music from this device.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (lists.isNotEmpty()) item { SectionTitle("Your playlists") }
        items(lists.take(6), key = { it.id }) { list ->
            val songs = entries.filter { it.playlistId == list.id }.mapNotNull { lookup[it.uri] }
            Surface(onClick = { if (songs.isEmpty()) library() else model.play(songs, 0) }, shape = MaterialTheme.shapes.medium,
                color = colors.surfaceContainer) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(songs.firstOrNull(), Modifier.size(48.dp), corner = 8)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(list.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${songs.size} tracks", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
    collection?.let { ExploreCollection(it, model) { collection = null } }
}

@UnstableApi
@Composable
private fun HomeShelf(label: String, songs: List<Track>, model: RusonixModel) {
    SectionTitle(label)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(songs, key = { it.id }) { track ->
            Column(Modifier.width(136.dp).clip(RoundedCornerShape(12.dp)).clickable { model.play(songs, songs.indexOf(track)) }) {
                Artwork(track, Modifier.fillMaxWidth().aspectRatio(1f), corner = 12)
                Text(track.title, Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(track.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@UnstableApi
@Composable
internal fun ExploreCards(rows: List<YouTubeResult>, model: RusonixModel, collection: (YouTubeResult) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(rows, key = { it.id }) { row ->
            val video = row.kind == DiscoveryKind.VIDEO
            Column(Modifier.width(if (video) 164.dp else 150.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(1f)
                    .clip(RoundedCornerShape(16.dp)).clickable(
                        onClickLabel = if (video) "Play ${row.title}" else "Open ${row.title}",
                    ) { if (video) model.playYouTube(row, rows) else collection(row) }) {
                    DiscoveryArtwork(row.artwork, Modifier.fillMaxSize())
                    if (video) {
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .75f)))))
                        Icon(Icons.Rounded.PlayArrow, "Play ${row.title}", Modifier.align(Alignment.BottomStart).padding(10.dp).size(32.dp), Color.White)
                        Box(Modifier.align(Alignment.TopEnd)) { CatalogLike(row, model) }
                        CatalogDownload(row, model, Modifier.align(Alignment.BottomEnd))

                    }
                }
                Column(Modifier.fillMaxWidth().clickable {
                    if (video) model.playYouTube(row, rows) else collection(row)
                }.padding(top = 6.dp, bottom = 6.dp)) {
                    Text(row.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(row.channel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
internal fun ExploreCollection(collection: YouTubeResult, model: RusonixModel, token: String? = null, close: () -> Unit) {
    var rows by remember(collection.id) { mutableStateOf<List<YouTubeResult>?>(null) }
    var failed by remember(collection.id) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(collection.id, retry) {
        failed = false
        try {
            rows = ExploreFeed.tracks(collection, token)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
    }
    ModalBottomSheet(onDismissRequest = close) {
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            item {
                PageTitle(collection.title)
                if (failed) TextButton(onClick = { retry++ }) { Text("Couldn’t load tracks · Retry") }
                else if (rows == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (rows?.isEmpty() == true) Text("No tracks available.")
            }
            items(rows.orEmpty(), key = { it.id }) { track ->
                ListItem(headlineContent = { Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(track.channel) },
                    trailingContent = { IconButton(onClick = { model.downloadYouTube(track) }) {
                        Icon(Icons.Rounded.Download, "Download ${track.title}")
                    } }, modifier = Modifier.clickable { model.playYouTube(track, rows.orEmpty()); close() })
            }
        }
    }
}
