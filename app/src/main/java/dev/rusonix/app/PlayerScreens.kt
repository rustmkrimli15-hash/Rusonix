package dev.rusonix.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import dev.rusonix.library.toTrack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import dev.rusonix.library.Track
import dev.rusonix.library.TrackSource
import dev.rusonix.library.extensionFor
import dev.rusonix.library.formatTime
import dev.rusonix.playback.AudioSignal
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

@Composable
fun MiniPlayer(
    item: QueueItem, track: Track?, player: PlayerState, appearance: Appearance,
    position: StateFlow<Long>, tint: Color?, open: () -> Unit, toggle: () -> Unit, next: () -> Unit, previous: () -> Unit, artworkModifier: Modifier = Modifier,
) {
    val feedback = androidx.compose.ui.platform.LocalHapticFeedback.current
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp)
            .glassPanel(RoundedCornerShape(appearance.rounding.dp))
            .pointerInput(item.id, player.hasNext, player.hasPrevious) {
                var travel = androidx.compose.ui.geometry.Offset.Zero
                detectDragGestures(onDragStart = { travel = androidx.compose.ui.geometry.Offset.Zero },
                    onDragEnd = {
                        when {
                            travel.y < -42.dp.toPx() && -travel.y > kotlin.math.abs(travel.x) -> { feedback.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); open() }
                            travel.x < -48.dp.toPx() && player.hasNext -> next()
                            travel.x > 48.dp.toPx() && player.hasPrevious -> previous()
                        }
                    }) { change, delta -> change.consume(); travel += delta }
            },
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = if (android.os.Build.VERSION.SDK_INT >= 31) .72f else .965f),
        shadowElevation = 3.dp,
        shape = RoundedCornerShape(appearance.rounding.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        onClick = open,
    ) {
        Column(Modifier.background(Brush.horizontalGradient(listOf((tint ?: MaterialTheme.colorScheme.primary).copy(alpha = 0.29f), Color.Transparent)))) {
            Row(
                Modifier.padding(vertical = 6.dp, horizontal = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                androidx.compose.animation.Crossfade(track, modifier = artworkModifier, label = "Mini artwork") { cover ->
                    Artwork(cover, Modifier.size(48.dp), corner = 10)
                }
                Column(Modifier.weight(1f)) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, overflow = TextOverflow.Ellipsis)
                }
                if (appearance.miniPrevious) IconButton(onClick = previous, enabled = player.hasPrevious, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, "Previous track")
                }
                FilledTonalIconButton(onClick = toggle, modifier = Modifier.size(48.dp)) {
                    Icon(if (player.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (player.playing) "Pause" else "Play")
                }
                IconButton(onClick = next, enabled = player.hasNext, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.SkipNext, "Next track")
                }
            }
            if (player.duration > 0) MiniProgress(position, player.duration, appearance.motion)
        }
    }
}

@Composable
private fun MiniProgress(position: StateFlow<Long>, duration: Long, motion: Boolean) {
    val current by position.collectAsStateWithLifecycle()
    val fraction by animateFloatAsState((current.toFloat() / duration).coerceIn(0f, 1f),
        tween(if (motion) 200 else 0), label = "Playback progress")
    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(2.dp))
}

@UnstableApi
@Composable
fun NowPlaying(
    state: PlayerState, track: Track?, model: RusonixModel, appearance: Appearance, tint: Color?,
    close: () -> Unit, queue: () -> Unit, studio: () -> Unit, download: () -> Unit, lyrics: () -> Unit, artworkModifier: Modifier = Modifier,
) {
    val item = state.current ?: return
    val signal by model.signal.collectAsStateWithLifecycle()
    var scrub by remember(item.id) { mutableStateOf<Float?>(null) }
    var spectrum by rememberSaveable { mutableStateOf(false) }
    val positionMs by model.playbackPosition.collectAsStateWithLifecycle()
    val animatedPosition by animateFloatAsState(positionMs.toFloat(), tween(if (appearance.motion) 210 else 0),
        label = "Seek position")
    val current = scrub ?: animatedPosition
    val duration = state.duration.coerceAtLeast(1).toFloat()
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf((tint ?: colors.primary).copy(alpha = if (appearance.gradient && appearance.palette != Palette.AMOLED) .34f else 0f), Color.Transparent))).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = close) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Close player") }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Now playing", style = MaterialTheme.typography.titleMedium)
                Text(when (track?.source) {
                    TrackSource.ONLINE -> if (track.album == "Wikimedia Commons") "Commons" else if (youtubeVideoId(item.id) != null) "YouTube" else "Online audio"
                    TrackSource.OFFLINE -> "Offline library"
                    else -> "On this device"
                }, style = MaterialTheme.typography.labelSmall, color = colors.primary)
            }
            IconButton(onClick = queue) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, "Queue") }
        }
        Spacer(Modifier.height(10.dp))
        val artworkWidth = if (appearance.playerLayout == PlayerLayout.COMPACT) 178.dp else 340.dp
        androidx.compose.animation.Crossfade(track, modifier = artworkModifier.widthIn(max = artworkWidth)
            .fillMaxWidth().aspectRatio(1f).pointerInput(item.id, state.hasPrevious, state.hasNext) {
                var distance = Offset.Zero
                detectDragGestures(onDragStart = { distance = Offset.Zero }, onDragEnd = {
                    if (kotlin.math.abs(distance.x) > kotlin.math.abs(distance.y)) {
                        if (distance.x < -60.dp.toPx() && state.hasNext) model.next()
                        if (distance.x > 60.dp.toPx() && state.hasPrevious) model.previous()
                    } else if (distance.y > 60.dp.toPx()) close()
                }) { change, delta -> change.consume(); distance += delta }
            }, label = "Now playing artwork") { cover ->
            Artwork(cover, Modifier.fillMaxWidth().aspectRatio(1f), appearance.rounding.toInt(), appearance.roundArtwork)
        }
        Column(Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(top = 17.dp)) {
            Text(item.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(item.artist, color = colors.onSurfaceVariant, style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            track?.let { LikeButton(it, model) }
            val quality by model.quality.collectAsStateWithLifecycle()
            if (quality != null) Text(quality.orEmpty(), style = MaterialTheme.typography.labelMedium,
                color = colors.primary, modifier = Modifier.padding(top = 6.dp))
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            Slider(
                value = current.coerceIn(0f, duration),
                onValueChange = { scrub = it },
                onValueChangeFinished = { scrub?.let { model.seek(it.toLong()) }; scrub = null },
                valueRange = 0f..duration, enabled = state.duration > 0,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(current.toLong()), style = MaterialTheme.typography.labelMedium)
                Text(formatTime(state.duration), style = MaterialTheme.typography.labelMedium)
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                IconButton(onClick = model::shuffle) { Icon(Icons.Rounded.Shuffle,
                    if (state.shuffle) "Turn shuffle off" else "Turn shuffle on",
                    tint = if (state.shuffle) colors.primary else colors.onSurfaceVariant) }
                IconButton(onClick = model::previous) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(29.dp)) }
                FilledIconButton(onClick = model::togglePlayback, modifier = Modifier.size(66.dp)) {
                    Icon(if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (state.playing) "Pause" else "Play", Modifier.size(33.dp))
                }
                IconButton(onClick = model::next) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(29.dp)) }
                IconButton(onClick = model::cycleRepeat) {
                    Icon(if (state.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        when (state.repeat) {
                            Player.REPEAT_MODE_ONE -> "Repeat one"
                            Player.REPEAT_MODE_ALL -> "Repeat all"
                            else -> "Repeat off"
                        }, tint = if (state.repeat == Player.REPEAT_MODE_OFF) colors.onSurfaceVariant else colors.primary)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(!spectrum, { spectrum = false }, label = { Text("Waveform") })
                FilterChip(spectrum, { spectrum = true }, label = { Text("Spectrum") })
                Spacer(Modifier.weight(1f))
                IconButton(onClick = studio) { Icon(Icons.Rounded.GraphicEq, "Open Studio") }
            }
            SignalView(signal.takeIf { state.playing }, spectrum, Modifier.fillMaxWidth().height(73.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = lyrics) { Text("Lyrics") }
                TextButton(onClick = studio) { Text("Audio Studio") }
                if (track?.source == TrackSource.ONLINE) TextButton(onClick = download) { Text("Save offline") }
            }
            Spacer(Modifier.height(13.dp))
        }
    }
}

@Composable
fun SignalView(signal: AudioSignal?, spectrum: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val amplitudes = remember(signal, spectrum) {
        if (signal != null && spectrum) bandLevels(signal.waveform) else null
    }
    Surface(modifier, shape = RoundedCornerShape(15.dp), color = colors.surfaceContainer) {
        Canvas(Modifier.padding(horizontal = 11.dp, vertical = 8.dp)) {
            val middle = size.height / 2f
            if (amplitudes == null) {
                drawLine(colors.outlineVariant, Offset(0f, middle), Offset(size.width, middle), 1.dp.toPx())
                val samples = signal?.waveform ?: return@Canvas
                val wave = Path()
                for ((index, sample) in samples.withIndex()) {
                    val x = index * size.width / (samples.size - 1)
                    val y = middle * (1f - sample)
                    if (index == 0) wave.moveTo(x, y) else wave.lineTo(x, y)
                }
                drawPath(wave, colors.primary, style = Stroke(1.4.dp.toPx()))
            } else {
                val gap = size.width / amplitudes.size
                for ((index, amplitude) in amplitudes.withIndex()) {
                    val x = (index + 0.5f) * gap
                    drawLine(colors.primary, Offset(x, size.height),
                        Offset(x, size.height * (1f - amplitude)), gap * 0.58f, cap = StrokeCap.Round)
                }
            }
        }
    }
}

private fun bandLevels(samples: FloatArray): FloatArray {
    val count = samples.size
    val windowed = DoubleArray(count) { index -> samples[index] * (0.5 - 0.5 * cos(2 * PI * index / (count - 1))) }
    val bins = DoubleArray(count / 2 - 1) { index ->
        val step = 2 * PI * (index + 1) / count
        val stepReal = cos(step)
        val stepImaginary = sin(step)
        var phaseReal = 1.0
        var phaseImaginary = 0.0
        var real = 0.0
        var imaginary = 0.0
        for (sample in windowed) {
            real += sample * phaseReal
            imaginary += sample * phaseImaginary
            val nextReal = phaseReal * stepReal - phaseImaginary * stepImaginary
            phaseImaginary = phaseReal * stepImaginary + phaseImaginary * stepReal
            phaseReal = nextReal
        }
        sqrt(real * real + imaginary * imaginary) / count
    }
    return FloatArray(24) { band ->
        val first = band * bins.size / 24
        val last = (band + 1) * bins.size / 24
        val peak = (first until last).maxOf { bins[it] }
        (ln(1 + peak * 180) / ln(30.0)).toFloat().coerceIn(0f, 1f)
    }
}

data class SheetChoice(val title: String, val icon: ImageVector, val run: () -> Unit)

@Composable
fun SheetChoices(title: String, choices: List<SheetChoice>) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 19.dp, end = 19.dp, bottom = 19.dp)) {
        Text(title, Modifier.padding(start = 12.dp, bottom = 9.dp), style = MaterialTheme.typography.titleLarge,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        for (choice in choices) Row(
            Modifier.fillMaxWidth().clickable(onClick = choice.run).padding(horizontal = 12.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(15.dp),
        ) {
            Icon(choice.icon, null, tint = MaterialTheme.colorScheme.primary)
            Text(choice.title, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
fun QueueSheet(player: PlayerState, model: RusonixModel, close: () -> Unit) {
    ModalBottomSheet(onDismissRequest = close) {
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 22.dp),
            modifier = Modifier.heightIn(max = 530.dp)) {
            item { Text("Playback queue", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 12.dp)) }
            itemsIndexed(player.items) { index, item ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { model.choose(index) }.padding(vertical = 9.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleSmall,
                            color = if (index == player.index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        Text(item.artist, style = MaterialTheme.typography.bodySmall)
                    }
                    val track = model.tracks.collectAsStateWithLifecycle().value.firstOrNull { it.id == item.id }
                        ?: dev.rusonix.library.SavedTrack(item.id, item.title, item.artist, "", 0, "audio/*", null).toTrack()
                    LikeButton(track, model)
                    IconButton(onClick = { model.removeFromQueue(index) }) {
                        Icon(Icons.Rounded.DeleteOutline, "Remove ${item.title} from queue")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
fun TrackSheet(
    track: Track, model: RusonixModel, dismiss: () -> Unit, edit: () -> Unit, lab: () -> Unit, export: (ExportRequest) -> Unit, download: () -> Unit,
) {
    val playlists by model.playlists.collectAsStateWithLifecycle()
    val favorites by model.favorites.collectAsStateWithLifecycle()
    val credit = remember(track.id) { model.credit(track.id) }
    var showCredit by remember { mutableStateOf(false) }
    var playlistOption by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    if (!playlistOption && !remove && !showCredit) ModalBottomSheet(onDismissRequest = dismiss) {
        SheetChoices(track.title, buildList {
            if (credit != null) add(SheetChoice("Source and license", Icons.Rounded.AudioFile) { showCredit = true })
            add(SheetChoice("Add to queue", Icons.AutoMirrored.Rounded.QueueMusic) { model.enqueue(track); dismiss() })
            add(SheetChoice("Add to playlist", Icons.AutoMirrored.Rounded.PlaylistAdd) { playlistOption = true })
            val favorite = model.likeId(track) in favorites
            add(SheetChoice(if (favorite) "Remove from Liked Songs" else "Add to Liked Songs",
                if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder) {
                model.toggleFavorite(track)
                dismiss()
            })
            add(SheetChoice("Edit library metadata", Icons.Rounded.EditNote, edit))
            if (track.source == TrackSource.ONLINE) {
                add(SheetChoice("Save offline", Icons.Rounded.Download, download))
            } else {
                if (track.durationMs > 0) add(SheetChoice("Trim and export", Icons.Rounded.GraphicEq, lab))
                add(SheetChoice("Export original audio", Icons.Rounded.AudioFile) { export(ExportRequest(track)) })
                if (extensionFor(track.mime) == "mp3") {
                    add(SheetChoice("Export MP3 with edited tags", Icons.Rounded.AudioFile) {
                        export(ExportRequest(track, embedMp3Tags = true))
                    })
                }
                if (track.source == TrackSource.OFFLINE && android.os.Build.VERSION.SDK_INT >= 29) {
                    add(SheetChoice("Copy to Music folder", Icons.Rounded.AudioFile) {
                        model.publishToMusic(track)
                        dismiss()
                    })
                }
            }
            if (track.source != TrackSource.DEVICE) {
                add(SheetChoice(if (track.source == TrackSource.OFFLINE) "Delete offline copy" else "Remove from library",
                    Icons.Rounded.DeleteOutline) { remove = true })
            }
        })
    }
    if (showCredit && credit != null) AlertDialog(onDismissRequest = dismiss, title = { Text("Source and license") },
        text = { androidx.compose.foundation.text.selection.SelectionContainer { Text(credit) } },
        confirmButton = { TextButton(onClick = dismiss) { Text("Close") } })
    if (playlistOption) AlertDialog(
        onDismissRequest = dismiss, title = { Text("Add to playlist") },
        text = {
            if (playlists.isEmpty()) Text("Create a playlist in Library first.")
            else Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                for (playlist in playlists) TextButton(
                    onClick = { model.addToPlaylist(playlist, track); dismiss() },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(playlist.name) }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text("Close") } },
    )
    if (remove) AlertDialog(
        onDismissRequest = dismiss, title = {
            Text(if (track.source == TrackSource.OFFLINE) "Delete offline audio?" else "Remove this import?")
        },
        text = {
            Text(if (track.source == TrackSource.OFFLINE) track.title else "The audio file stays in its original location.")
        },
        confirmButton = { TextButton(onClick = { model.forget(track); dismiss() }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}

@Composable
fun DetailsDialog(track: Track, dismiss: () -> Unit, save: (String, String, String) -> Unit) {
    var title by rememberSaveable { mutableStateOf(track.title) }
    var artist by rememberSaveable { mutableStateOf(track.artist) }
    var album by rememberSaveable { mutableStateOf(track.album) }
    AlertDialog(
        onDismissRequest = dismiss, title = { Text("Track details") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("Changes appear in Rusonix’s library and playback controls.")
                OutlinedTextField(title, { title = it.take(200) }, label = { Text("Title") }, singleLine = true)
                OutlinedTextField(artist, { artist = it.take(200) }, label = { Text("Artist") }, singleLine = true)
                OutlinedTextField(album, { album = it.take(200) }, label = { Text("Album") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(enabled = title.isNotBlank(), onClick = { save(title, artist, album) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioLabDialog(track: Track, dismiss: () -> Unit, export: (ExportRequest) -> Unit) {
    val duration = track.durationMs
    var start by rememberSaveable { mutableStateOf(0f) }
    var end by rememberSaveable { mutableStateOf(duration.toFloat()) }
    var effects by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = dismiss, title = { Text("Trim and export") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(track.title, fontWeight = FontWeight.SemiBold)
                Text("AAC audio · M4A file", style = MaterialTheme.typography.bodySmall)
                RangeSlider(value = start..end, onValueChange = { start = it.start; end = it.endInclusive },
                    valueRange = 0f..duration.coerceAtLeast(1).toFloat())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatTime(start.toLong()))
                    Text(formatTime(end.toLong()))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Apply current Studio effects", Modifier.weight(1f))
                    Switch(checked = effects, onCheckedChange = { effects = it })
                }
            }
        },
        confirmButton = {
            TextButton(enabled = (end - start) >= minOf(250L, duration),
                onClick = { export(ExportRequest(track, start.toLong()..end.toLong(), effects)) }) { Text("Save M4A") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}
