package dev.rusonix.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.semantics.stateDescription
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.abs
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import dev.rusonix.audio.AudioSettings
import dev.rusonix.audio.EqFrequencies
import dev.rusonix.audio.SpatialPosition
import dev.rusonix.library.Track
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class StudioTab(val label: String) { MIX("Equalizer"), SPACE("Spatial"), LAB("Audio Lab") }

@OptIn(ExperimentalLayoutApi::class)
@UnstableApi
@Composable
fun StudioScreen(model: RusonixModel, player: PlayerState, current: Track?, openLab: (Track) -> Unit) {
    val audio by model.audio.collectAsStateWithLifecycle()
    val signal by model.signal.collectAsStateWithLifecycle()
    val presets by model.presets.collectAsStateWithLifecycle()
    val appearance by model.appearance.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(StudioTab.MIX) }
    var selectedBand by rememberSaveable { mutableStateOf(2) }
    var showSave by rememberSaveable { mutableStateOf(false) }
    var showPresets by rememberSaveable { mutableStateOf(false) }
    var bypassed by remember { mutableStateOf<AudioSettings?>(null) }
    LazyColumn(contentPadding = dockPadding(20.dp)) {
        item {
            PageTitle("Studio")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)) {
                for (choice in StudioTab.entries) FilterChip(tab == choice, { tab = choice }, label = { Text(choice.label) })
            }
        }
        when (tab) {
            StudioTab.MIX -> {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!appearance.expertStudio, { model.setAppearance(appearance.copy(expertStudio = false)) },
                            label = { Text("Simple") })
                        FilterChip(appearance.expertStudio, { model.setAppearance(appearance.copy(expertStudio = true)) },
                            label = { Text("Expert") })
                    }
                    Surface(shape = RoundedCornerShape(18.dp), color = panelColor(appearance)) {
                        Column(Modifier.padding(14.dp)) {
                            Text(
                                player.current?.title ?: "Play a track to hear your changes",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            SignalView(signal.takeIf { player.playing }, false, Modifier.fillMaxWidth().height(55.dp))
                            val peak = signal?.peak
                            if (peak != null && player.playing) {
                                val db = 20 * log10(peak.coerceAtLeast(0.00001f))
                                val note = if (db > 0 && audio.protect) " · Limiting" else if (db > 0) " · Clipping" else ""
                                Text("Peak ${fixed(db, " dBFS")}$note",
                                    color = if (db > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.padding(top = 8.dp)) {
                        FilledTonalButton(onClick = { showPresets = true }) { Text("Presets") }
                        FilledTonalButton(onClick = { showSave = true }) { Text("Save preset") }
                        TextButton(onClick = {
                            val restore = bypassed
                            if (restore != null) {
                                model.setAudio(restore)
                                bypassed = null
                            } else {
                                bypassed = audio
                                model.setAudio(AudioSettings())
                            }
                        }) { Text(if (bypassed == null) "Bypass" else "Restore") }
                    }
                    SectionTitle("Playback")
                    ControlSlider("Speed", audio.speed, 0.5f..2f, fixed(audio.speed, "×")) {
                        model.setAudio(audio.copy(speed = it))
                    }
                    ControlSlider("Pitch", audio.pitch, -12f..12f, "${audio.pitch.roundToInt()} semitones", 23) {
                        model.setAudio(audio.copy(pitch = it.roundToInt().toFloat()))
                    }
                    ControlSlider("Preamp", audio.gain, -12f..6f, fixed(audio.gain, " dB")) {
                        model.setAudio(audio.copy(gain = it))
                    }
                    ControlSlider("Bass boost", audio.bass, 0f..12f, fixed(audio.bass, " dB")) {
                        model.setAudio(audio.copy(bass = it))
                    }
                    SectionTitle("Equalizer")
                    FrequencyGraph(audio, signal?.sampleRate ?: 48000, selectedBand, { selectedBand = it }, appearance)
                    if (!appearance.expertStudio) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(onClick = { selectedBand = (selectedBand + 4) % 5 }) { Text("Previous band") }
                            TextButton(onClick = { selectedBand = (selectedBand + 1) % 5 }) { Text("Next band") }
                        }
                        BandSlider(audio, selectedBand, model::setAudio)
                    }
                }
                if (appearance.expertStudio) {
                    items(EqFrequencies.size) { band -> BandSlider(audio, band, model::setAudio) }
                    item {
                        SectionTitle("Room and output")
                        ControlSlider("Reverb mix", audio.room, 0f..0.65f, "${(audio.room * 100).roundToInt()}%") {
                            model.setAudio(audio.copy(room = it))
                        }
                        SettingToggle("Adaptive level (RMS)", audio.level) { model.setAudio(audio.copy(level = it)) }
                        SettingToggle("Clipping protection", audio.protect) { model.setAudio(audio.copy(protect = it)) }
                    }
                }
                item {
                    TextButton(onClick = { bypassed = null; model.setAudio(AudioSettings()) }) { Text("Reset audio settings") }
                }
            }
            StudioTab.SPACE -> item {
                val spatial = audio.spatial
                val update: (SpatialPosition) -> Unit = { model.setAudio(model.audio.value.copy(spatial = it)) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Headphones, null, tint = MaterialTheme.colorScheme.primary)
                    Text("Binaural spatial audio", Modifier.weight(1f).padding(horizontal = 9.dp),
                        style = MaterialTheme.typography.titleMedium)
                    Switch(spatial.enabled, { update(spatial.copy(enabled = it)) },
                        modifier = Modifier.semantics { contentDescription = "Binaural spatial audio" })
                }
                Text(
                    if (signal != null && (signal?.channels ?: 0) > 2 && player.playing)
                        "Binaural processing works with mono and stereo tracks."
                    else "Use headphones. Drag the source around the listener to position the stereo mix.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                var rotateView by rememberSaveable { mutableStateOf(false) }
                var viewAngle by rememberSaveable { mutableStateOf(0f) }
                SpatialGlobe(spatial, viewAngle, appearance, rotateView, update) { viewAngle = it }
                FilterChip(rotateView, { rotateView = !rotateView }, label = { Text("Rotate view") },
                    modifier = Modifier.padding(top = 6.dp))
                ControlSlider("Azimuth", spatial.azimuth, -180f..180f, "${spatial.azimuth.roundToInt()}°") {
                    update(spatial.copy(azimuth = it))
                }
                ControlSlider("Elevation", spatial.elevation, -40f..90f, "${spatial.elevation.roundToInt()}°") {
                    update(spatial.copy(elevation = it))
                }
                ControlSlider("Distance", spatial.distance, 0.65f..3f, fixed(spatial.distance, "×")) {
                    update(spatial.copy(distance = it))
                }
                TextButton(onClick = { viewAngle = 0f; update(SpatialPosition(enabled = spatial.enabled)) }) {
                    Text("Center source")
                }
                Text("MIT KEMAR · Bill Gardner and Keith Martin", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StudioTab.LAB -> item {
                EmptyPanel(
                    current?.title ?: "Choose an audio file in Library",
                    if (current == null) "Open a track’s menu to edit details or trim its audio."
                    else "Set a start and end time and save an M4A copy. You can include your current EQ and spatial settings.",
                    appearance,
                )
                if (current != null && current.source != dev.rusonix.library.TrackSource.ONLINE && current.durationMs > 0) FilledTonalButton(
                    onClick = { openLab(current) }, modifier = Modifier.padding(top = 10.dp),
                ) {
                    Icon(Icons.Rounded.GraphicEq, null, Modifier.size(18.dp))
                    Text("Trim current track", Modifier.padding(start = 8.dp))
                }
            }
        }
    }
    if (showSave) NameDialog("Save sound preset", "Preset name", { showSave = false }) {
        model.savePreset(it)
        showSave = false
    }
    if (showPresets) AlertDialog(
        onDismissRequest = { showPresets = false }, title = { Text("Sound presets") },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                val builtIn = listOf(
                    "Flat" to AudioSettings(), "Low end" to AudioSettings(bass = 5f, gain = -4f),
                    "Vocal focus" to AudioSettings(bands = listOf(-3f, -1f, 2f, 2.5f, 0f), gain = -3f),
                )
                for ((name, settings) in builtIn) TextButton(onClick = {
                    bypassed = null; model.setAudio(settings); showPresets = false
                }) { Text(name) }
                for (preset in presets) Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        bypassed = null; model.setAudio(decodeAudio(preset.settings)); showPresets = false
                    }, modifier = Modifier.weight(1f)) { Text(preset.name) }
                    TextButton(onClick = { model.deletePreset(preset.name) }) { Text("Delete") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { showPresets = false }) { Text("Close") } },
    )
}

@Composable
private fun SpatialGlobe(
    position: SpatialPosition, viewAngle: Float, appearance: Appearance, rotate: Boolean,
    update: (SpatialPosition) -> Unit, rotateTo: (Float) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val state by rememberUpdatedState(position)
    val angle by rememberUpdatedState(viewAngle)
    val change by rememberUpdatedState(update)
    val rotateView by rememberUpdatedState(rotateTo)
    Surface(
        shape = RoundedCornerShape(26.dp), color = panelColor(appearance),
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Canvas(
            Modifier.fillMaxWidth().height(233.dp).semantics { contentDescription = "Spatial audio source and listener" }
                .pointerInput(rotate) {
                    var activeAzimuth = 0f
                    var activeElevation = 0f
                    var activeCamera = 0f
                    detectDragGestures(onDragStart = {
                        activeAzimuth = state.azimuth
                        activeElevation = state.elevation
                        activeCamera = angle
                    }) { pointer, delta ->
                        pointer.consume()
                        if (rotate) {
                            activeCamera = wrapAngle(activeCamera + delta.x * 0.65f)
                            rotateView(activeCamera)
                        } else {
                            activeAzimuth = wrapAngle(activeAzimuth + delta.x * 0.75f)
                            activeElevation = (activeElevation - delta.y * 0.55f).coerceIn(-40f, 90f)
                            change(state.copy(azimuth = activeAzimuth, elevation = activeElevation))
                        }
                    }
                },
        ) {
            val center = Offset(size.width * 0.5f, size.height * 0.5f)
            val radius = size.minDimension * 0.40f
            val pitch = 0.30f
            fun project(azimuth: Float, elevation: Float, distance: Float = 1f): Offset {
                val az = (azimuth - viewAngle) * PI / 180
                val el = elevation * PI / 180
                val x = cos(el) * sin(az)
                val y = sin(el)
                val z = cos(el) * cos(az)
                val vertical = y * cos(pitch) - z * sin(pitch)
                val depth = y * sin(pitch) + z * cos(pitch)
                val scale = radius * distance * (1 + 0.13 * depth)
                return Offset(center.x + (x * scale).toFloat(), center.y - (vertical * scale).toFloat())
            }
            for (el in listOf(-60f, -30f, 0f, 30f, 60f)) {
                val path = Path()
                for (az in 0..360 step 5) {
                    val point = project(az.toFloat(), el)
                    if (az == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                }
                drawPath(path, colors.outlineVariant, style = Stroke(1.dp.toPx()))
            }
            for (az in 0 until 360 step 45) {
                val path = Path()
                for (el in -90..90 step 5) {
                    val point = project(az.toFloat(), el.toFloat())
                    if (el == -90) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                }
                drawPath(path, colors.outlineVariant, style = Stroke(1.dp.toPx()))
            }
            val source = project(position.azimuth, position.elevation, 0.47f + position.distance * 0.17f)
            val tint = if (position.enabled) colors.primary else colors.outline
            drawLine(tint.copy(alpha = 0.75f), center, source, 1.5.dp.toPx())
            drawCircle(colors.tertiary, 5.dp.toPx(), center)
            drawCircle(tint.copy(alpha = 0.19f), 16.dp.toPx(), source)
            drawCircle(tint, 7.dp.toPx(), source)
        }
    }
}

private fun wrapAngle(angle: Float) = ((angle + 180) % 360 + 360) % 360 - 180

@Composable
fun ControlSlider(
    name: String, value: Float, range: ClosedFloatingPointRange<Float>, valueLabel: String,
    steps: Int = 0, change: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(valueLabel, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        }
        Slider(
            value, change, valueRange = range, steps = steps,
            modifier = Modifier.semantics { contentDescription = name },
        )
    }
}

private fun fixed(value: Float, suffix: String) = String.format(Locale.getDefault(), "%.1f%s", value, suffix)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppearanceScreen(appearance: Appearance, change: (Appearance) -> Unit, close: () -> Unit) {
    Column(Modifier.padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = close) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            PageTitle("Settings")
        }
        SectionTitle("Rusonix Glass")
        SettingToggle("Light appearance", appearance.palette == Palette.LIGHT) {
            change(appearance.copy(palette = if (it) Palette.LIGHT else Palette.GLASS))
        }
        SectionTitle("Library order")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LibraryOrder.entries.forEach { order ->
                FilterChip(appearance.libraryOrder == order, { change(appearance.copy(libraryOrder = order)) }, { Text(order.label) })
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
fun ProfileScreen(model: RusonixModel, active: String, openLink: (android.net.Uri) -> Unit) {
    val profiles by model.profiles.collectAsStateWithLifecycle()
    val listening by model.listening.collectAsStateWithLifecycle()
    val tracks by model.tracks.collectAsStateWithLifecycle()
    val appearance by model.appearance.collectAsStateWithLifecycle()
    val presets by model.presets.collectAsStateWithLifecycle()
    val playlists by model.playlists.collectAsStateWithLifecycle()
    val titleByTrack = remember(tracks) { tracks.associateBy { it.id } }
    var newProfile by rememberSaveable { mutableStateOf(false) }
    var privacy by rememberSaveable { mutableStateOf(false) }
    LazyColumn(contentPadding = dockPadding(20.dp)) {
        item {
            PageTitle("Profile")
            Surface(Modifier.fillMaxWidth().padding(top = 10.dp), shape = RoundedCornerShape(appearance.rounding.dp),
                color = panelColor(appearance)) {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Artwork(null, Modifier.size(48.dp), round = true)
                    Column(Modifier.weight(1f)) {
                        Text(active, style = MaterialTheme.typography.titleLarge)
                        Text("Local listener profile", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("Tracks", tracks.size.toString(), appearance, Modifier.weight(1f))
                StatTile("Playlists", playlists.size.toString(), appearance, Modifier.weight(1f))
                StatTile("Presets", presets.size.toString(), appearance, Modifier.weight(1f))
            }
            AccountPanel()
            SectionTitle("Listeners")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                for (profile in profiles) FilterChip(
                    active == profile.name, { model.switchProfile(profile.name) }, label = { Text(profile.name) },
                )
                TextButton(onClick = { newProfile = true }) { Text("Add profile") }
            }
            SectionTitle("Listening activity")
            if (listening.isEmpty()) EmptyPanel("No listening history yet",
                "Play a track to start building this profile’s stats.", appearance)
            else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile("Listened", listenTime(listening.sumOf { it.listeningMs }), appearance, Modifier.weight(1f))
                StatTile("Play starts", "${listening.sumOf { it.playStarts }}", appearance, Modifier.weight(1f))
            }
            if (listening.isNotEmpty()) SectionTitle("Most listened")
        }
        items(minOf(10, listening.size)) { index ->
            val entry = listening[index]
            val title = titleByTrack[entry.uri]?.title ?: entry.title.ifBlank { "Unknown track" }
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(listenTime(entry.listeningMs), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            TextButton(onClick = { privacy = true }, modifier = Modifier.padding(top = 12.dp)) { Text("Privacy and services") }
        }
    }
    if (newProfile) NameDialog("New local profile", "Profile name", { newProfile = false }) {
        model.switchProfile(it)
        newProfile = false
    }
    if (privacy) AlertDialog(
        onDismissRequest = { privacy = false }, title = { Text("Privacy and services") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Rusonix stores settings, playlists, downloads, and listening activity on this device. It has no account service or analytics.")
                Text("Search contacts the selected catalog. Commons and direct links use the native player. Embedded videos contact YouTube. Optional Google sign-in stores a verified display name and expiry on this device.")
                TextButton(onClick = { openLink(android.net.Uri.parse("https://policies.google.com/privacy")) }) {
                    Text("Google Privacy Policy")
                }
                TextButton(onClick = { openLink(android.net.Uri.parse("https://www.youtube.com/t/terms")) }) {
                    Text("YouTube Terms of Service")
                }
            }
        },
        confirmButton = { TextButton(onClick = { privacy = false }) { Text("Close") } },
    )
}

@Composable
private fun StatTile(label: String, value: String, appearance: Appearance, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(18.dp), color = panelColor(appearance)) {
        Column(Modifier.padding(15.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun listenTime(milliseconds: Long): String {
    val minutes = milliseconds / 60_000
    return when {
        minutes == 0L -> "${milliseconds / 1_000}s"
        minutes < 60 -> "${minutes}m"
        else -> "${minutes / 60}h ${minutes % 60}m"
    }
}


@Composable
private fun SettingToggle(label: String, selected: Boolean, update: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(selected, update, modifier = Modifier.semantics { contentDescription = label })
    }
}

@Composable
private fun BandSlider(settings: AudioSettings, band: Int, update: (AudioSettings) -> Unit) {
    val hz = EqFrequencies[band]
    val label = if (hz >= 1000) "${hz / 1000f} kHz" else "$hz Hz"
    ControlSlider(label, settings.bands[band], -12f..12f, fixed(settings.bands[band], " dB")) { gain ->
        val bands = settings.bands.toMutableList()
        bands[band] = gain
        update(settings.copy(bands = bands))
    }
}

@Composable
private fun FrequencyGraph(settings: AudioSettings, rate: Int, selected: Int, select: (Int) -> Unit, appearance: Appearance) {
    val colors = MaterialTheme.colorScheme
    val points = remember(settings.bands, settings.bass, settings.gain, rate) {
        dev.rusonix.audio.equalizerResponse(settings, rate)
    }
    val upper = points.last().first
    val range = log10(upper / 20)
    val onBand by rememberUpdatedState(select)
    Surface(shape = RoundedCornerShape(appearance.rounding.dp), color = panelColor(appearance)) {
        Column(Modifier.padding(12.dp)) {
            Canvas(Modifier.fillMaxWidth().height(126.dp)
                .semantics {
                    contentDescription = "Equalizer response"
                    stateDescription = "${EqFrequencies[selected]} Hz band"
                }
                .pointerInput(range) {
                    detectTapGestures { point ->
                        val ratio = (point.x / size.width).coerceIn(0f, 1f)
                        val frequency = 20 * 10.0.pow(range * ratio)
                        onBand(EqFrequencies.indices.minBy { abs(log10(EqFrequencies[it] / frequency)) })
                    }
                }) {
                val mid = size.height / 2f
                for (line in 1..3) {
                    val y = line * size.height / 4f
                    drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                }
                val marker = (log10(EqFrequencies[selected] / 20.0) / range).toFloat().coerceIn(0f, 1f) * size.width
                drawLine(colors.secondary.copy(alpha = 0.58f), Offset(marker, 0f), Offset(marker, size.height), 1.dp.toPx())
                val line = Path()
                for ((index, point) in points.withIndex()) {
                    val x = index.toFloat() * size.width / (points.size - 1)
                    val y = mid - (point.second / 18.0).coerceIn(-1.0, 1.0).toFloat() * mid
                    if (index == 0) line.moveTo(x, y) else line.lineTo(x, y)
                }
                drawPath(line, colors.primary, style = Stroke(2.4.dp.toPx()))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("20 Hz", style = MaterialTheme.typography.labelSmall)
                Text("±18 dB", style = MaterialTheme.typography.labelSmall)
                Text("${(upper / 1000).toInt()} kHz", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
