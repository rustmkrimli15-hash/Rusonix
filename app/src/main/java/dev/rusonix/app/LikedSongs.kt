package dev.rusonix.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import dev.rusonix.library.Track

@UnstableApi
@Composable
internal fun LikeButton(track: Track, model: RusonixModel) {
    val likes by model.favorites.collectAsStateWithLifecycle()
    val sources by model.offlineSources.collectAsStateWithLifecycle()
    val id = sources.firstOrNull { it.uri == track.id }?.source ?: track.id
    val liked = id in likes
    IconToggleButton(checked = liked, onCheckedChange = { model.toggleFavorite(track) }) {
        Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            if (liked) "Remove from Liked Songs" else "Add to Liked Songs")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
internal fun LikedSongs(model: RusonixModel) {
    val tracks by model.tracks.collectAsStateWithLifecycle()
    val likes by model.favorites.collectAsStateWithLifecycle()
    val sources by model.offlineSources.collectAsStateWithLifecycle()
    val saved = remember(tracks, likes, sources) {
        val byId = tracks.associateBy { it.id }
        val offline = sources.associate { it.source to it.uri }
        likes.mapNotNull { id -> offline[id]?.let(byId::get) ?: byId[id] }
    }
    var open by rememberSaveable { mutableStateOf(false) }
    Surface(onClick = { open = true }, shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(50.dp).background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.secondaryContainer)), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Favorite, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text("Liked Songs", style = MaterialTheme.typography.titleMedium)
                Text("${saved.size} songs", style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.Rounded.ChevronRight, "Open Liked Songs")
        }
    }
    if (!open) return
    var query by rememberSaveable { mutableStateOf("") }
    var order by rememberSaveable { mutableStateOf("Date added") }
    val shown = remember(saved, query, order) {
        val rows = saved.filter { it.title.contains(query, true) || it.artist.contains(query, true) }
        when (order) {
            "Title" -> rows.sortedBy { it.title.lowercase() }
            "Artist" -> rows.sortedBy { it.artist.lowercase() }
            "Duration" -> rows.sortedByDescending { it.durationMs }
            else -> rows
        }
    }
    ModalBottomSheet(onDismissRequest = { open = false }) {
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            item {
                PageTitle("Liked Songs")
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Search liked songs") })
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (choice in listOf("Date added", "Title", "Artist", "Duration"))
                        FilterChip(order == choice, { order = choice }, { Text(choice) })
                }
                if (shown.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ model.play(shown, 0) }) { Text("Play all") }
                    FilledTonalButton({ model.play(shown.shuffled(), 0) }) { Text("Shuffle") }
                } else Text(if (saved.isEmpty()) "Tap the heart on a song to save it here." else "No matching songs.")
            }
            items(shown, key = { it.id }) { track ->
                ListItem(headlineContent = { Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(track.subtitle) }, leadingContent = { Artwork(track, Modifier.size(48.dp)) },
                    trailingContent = { LikeButton(track, model) },
                    modifier = Modifier.clickable { model.play(shown, shown.indexOf(track)) })
            }
        }
    }
}

@UnstableApi
@Composable
internal fun CatalogLike(row: YouTubeResult, model: RusonixModel) {
    val likes by model.favorites.collectAsStateWithLifecycle()
    val liked = row.link.toString() in likes
    IconToggleButton(checked = liked, onCheckedChange = { model.toggleFavorite(model.youtubeTrack(row)) }) {
        Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            if (liked) "Remove from Liked Songs" else "Add to Liked Songs")
    }
}

@UnstableApi
@Composable
internal fun downloaded(row: YouTubeResult, model: RusonixModel): Boolean {
    val sources by model.offlineSources.collectAsStateWithLifecycle()
    val file = sources.firstOrNull { it.source == row.link.toString() } ?: return false
    return android.net.Uri.parse(file.uri).path?.let { java.io.File(it).isFile } == true
}

@UnstableApi
@Composable
internal fun CatalogDownload(row: YouTubeResult, model: RusonixModel, modifier: Modifier = Modifier) {
    val saved = downloaded(row, model)
    IconButton(onClick = { model.downloadYouTube(row) }, modifier = modifier) {
        Icon(if (saved) Icons.Rounded.Check else Icons.Rounded.Download,
            if (saved) "Downloaded ${row.title}" else "Download ${row.title}")
    }
}
