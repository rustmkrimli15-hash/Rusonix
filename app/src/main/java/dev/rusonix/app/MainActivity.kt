package dev.rusonix.app

import androidx.compose.material.icons.rounded.Explore
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.HazeState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.draw.clip
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import dev.rusonix.library.Track
import dev.rusonix.library.extensionFor

@UnstableApi
class MainActivity : ComponentActivity() {
    private var sharedId by mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        sharedId = sharedSongId(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("sharedId", sharedId)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        sharedId = if (savedInstanceState == null) sharedSongId(intent) else savedInstanceState.getString("sharedId")
        setContent { RusonixApp(viewModel(), sharedId) { sharedId = null } }
    }
}

private enum class Tab(val label: String, val image: ImageVector) {
    HOME("Explore", Icons.Rounded.Explore),
    LIBRARY("Library", Icons.Rounded.LibraryMusic),
    SEARCH("Search", Icons.Rounded.Search),
    STUDIO("Audio Studio", Icons.Rounded.GraphicEq),
    PROFILE("Profile", Icons.Rounded.Person),
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.animation.ExperimentalSharedTransitionApi::class)
@UnstableApi
@Composable
private fun RusonixApp(model: RusonixModel, sharedId: String?, dismissShare: () -> Unit) {
    val appearance by model.appearance.collectAsStateWithLifecycle()
    val welcomeContext = LocalContext.current
    var welcomeSeen by remember {
        mutableStateOf(welcomeContext.getSharedPreferences("google_identity", 0).getBoolean("welcomeSeen", false))
    }
    if (!welcomeSeen) {
        WelcomeScreen(appearance) { welcomeSeen = true }
        return
    }
    val player by model.player.collectAsStateWithLifecycle()
    val tracks by model.tracks.collectAsStateWithLifecycle()
    val profile by model.activeProfile.collectAsStateWithLifecycle()
    val access by model.hasAccess.collectAsStateWithLifecycle()
    val scanning by model.scanning.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    var lyricsOpen by rememberSaveable { mutableStateOf(false) }
    var addOpen by rememberSaveable { mutableStateOf(false) }
    var downloadUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var directLink by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Track?>(null) }
    var editing by remember { mutableStateOf<Track?>(null) }
    var audioLab by remember { mutableStateOf<Track?>(null) }

    val allowAudio = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.refresh() }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { model.import(it) }
    val saveM4a = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/mp4")) { destination ->
        val request = model.pendingExport
        model.pendingExport = null
        if (request != null && destination != null) model.export(request, destination)
    }
    val saveOriginal = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { destination ->
        val request = model.pendingExport
        model.pendingExport = null
        if (request != null && destination != null) model.export(request, destination)
    }
    val saveMp3 = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/mpeg")) { destination ->
        val request = model.pendingExport
        model.pendingExport = null
        if (request != null && destination != null) model.export(request, destination)
    }
    val pickLyrics = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.importLyrics(uri) else model.pendingLyrics = null
    }
    val import = { pickAudio.launch(arrayOf("audio/*", "application/ogg")) }
    val export: (ExportRequest) -> Unit = { request ->
        if (!model.exporting.value) {
            model.pendingExport = request
            val title = request.track.title.replace(Regex("[/\\\\:*?\"<>|]"), "_").take(90).ifBlank { "Rusonix track" }
            when {
                request.trim != null -> saveM4a.launch("$title - Rusonix.m4a")
                request.embedMp3Tags -> saveMp3.launch("$title - tagged.mp3")
                else -> saveOriginal.launch("$title.${extensionFor(request.track.mime)}")
            }
        } else model.notify("An audio export is already running.")
    }
    val openUrl: (Uri) -> Unit = { uri ->
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
            model.notify("Install a browser or the official app to open this link.")
        }
    }
    val current = remember(tracks, player.current?.id) { tracks.firstOrNull { it.id == player.current?.id } ?: player.current?.let { item ->
        youtubeVideoId(item.id)?.let { dev.rusonix.library.Track(Uri.parse(item.id), item.title, item.artist, "", 0L, "audio/*", dev.rusonix.library.TrackSource.ONLINE) }
    } }
    val tint = albumTint(current.takeIf { appearance.albumColors })
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.refresh() }
    LaunchedEffect(model) { model.notices.collect { snackbar.showSnackbar(it, withDismissAction = true) } }
    LaunchedEffect(player.current?.id) {
        if (player.current == null) playerOpen = false
        lyricsOpen = false
    }
    BackHandler(showSettings || playerOpen || tab != Tab.HOME) {
        when {
            showSettings -> showSettings = false
            playerOpen -> playerOpen = false
            else -> tab = Tab.HOME
        }
    }

    RusonixTheme(appearance) {
        sharedId?.let { id ->
            var song by remember(id) { mutableStateOf(YouTubeResult(id, "YouTube recording", "", DiscoveryKind.VIDEO, null)) }
            LaunchedEffect(id) {
                try { YouTubeExplore.recording(id)?.let { song = it } }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: java.io.IOException) { /* The validated media link is still usable. */ }
                catch (_: org.json.JSONException) { /* Metadata is optional. */ }
            }
            androidx.compose.material3.AlertDialog(onDismissRequest = dismissShare, title = { Text(song.title) },
                text = { Text(song.channel.ifBlank { "Shared YouTube Music song" }) },
                confirmButton = { Button(enabled = player.ready, onClick = { model.playYouTube(song, listOf(song)); dismissShare() }) { Text("Play") } },
                dismissButton = { Row {
                    androidx.compose.material3.TextButton(onClick = dismissShare) { Text("Close") }
                    androidx.compose.material3.TextButton(onClick = { model.downloadYouTube(song); dismissShare() }) { Text("Download") }
                } })
        }
        val haze = remember { HazeState() }
        androidx.compose.animation.SharedTransitionLayout {
        val transitionScope = this
        Backdrop(appearance, Modifier.fillMaxSize(), tint.takeIf { playerOpen }) {
            Scaffold(
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onBackground,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbar) },
                topBar = {
                    if (!showSettings && !playerOpen) {
                        BrandBar(tab == Tab.LIBRARY || tab == Tab.HOME, { addOpen = true }, { showSettings = true }, { tab = Tab.PROFILE })
                    }
                },
                bottomBar = {
                    androidx.compose.animation.AnimatedVisibility(visible = !playerOpen && !showSettings && !keyboardVisible,
                        enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
                        val miniScope = this
                        Column(Modifier.fillMaxWidth().windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                        )) {
                            player.current?.let { item ->
                                CompositionLocalProvider(LocalGlassState provides haze) { MiniPlayer(item, current, player, appearance, model.playbackPosition, tint,
                                    { playerOpen = true }, model::togglePlayback, model::next, model::previous, with(transitionScope) {
                                        Modifier.sharedElement(rememberSharedContentState("art:${item.id}"), miniScope)
                                    }) }
                            }
                            CompositionLocalProvider(LocalGlassState provides haze) { AppNavigation(tab, { tab = it }, appearance, tint) }
                        }
                    }
                },
            ) { padding ->
                val floating = !playerOpen && !showSettings && !keyboardVisible
                val bodyPadding = if (floating) PaddingValues(top = padding.calculateTopPadding()) else padding
                CompositionLocalProvider(LocalDockInset provides if (floating) padding.calculateBottomPadding() else 0.dp) {
                AnimatedContent(
                    targetState = playerOpen && player.current != null,
                    modifier = Modifier.fillMaxSize().padding(bodyPadding).consumeWindowInsets(bodyPadding).hazeSource(haze),
                    transitionSpec = {
                        val duration = if (appearance.motion) 200 else 0
                        fadeIn(tween(duration)) togetherWith fadeOut(tween(duration))
                    },
                    label = "Player screen",
                ) { expanded ->
                    when {
                        expanded && player.current != null -> NowPlaying(
                            player, current, model, appearance, tint, { playerOpen = false }, { queueOpen = true },
                            { playerOpen = false; tab = Tab.STUDIO },
                            { current?.let { model.saveOffline(it) } },
                            { lyricsOpen = true }, with(transitionScope) {
                                Modifier.sharedElement(rememberSharedContentState("art:${player.current?.id}"), this@AnimatedContent)
                            },
                        )
                        showSettings -> AppearanceScreen(
                            appearance, model::setAppearance, { showSettings = false },
                        )
                        tab == Tab.HOME -> HomeScreen(tracks, model, { source ->
                            model.clearDiscovery(); model.sourceTab = source; tab = Tab.SEARCH
                        }, { tab = Tab.LIBRARY }, { addOpen = true })
                        tab == Tab.LIBRARY -> LibraryScreen(
                            tracks, appearance, player, access, scanning, model, { allowAudio.launch(audioPermission) },
                            import, { selected = it }, { downloadUrl = "" },
                        )
                        tab == Tab.SEARCH -> SearchScreen(tracks, appearance, model, { selected = it }, openUrl) { directLink = true }
                        tab == Tab.STUDIO -> StudioScreen(model, player, current, { audioLab = it })
                        else -> ProfileScreen(model, profile, openUrl)
                    }
                }
                }
            }
        }

        }

        if (addOpen) ModalBottomSheet(onDismissRequest = { addOpen = false }) {
            SheetChoices("Add music", listOf(
                SheetChoice("Choose audio files", Icons.Rounded.LibraryMusic) { addOpen = false; import() },
                SheetChoice("Scan device music", Icons.Rounded.Search) {
                    addOpen = false
                    if (access) model.refresh() else allowAudio.launch(audioPermission)
                },
                SheetChoice("Downloads", Icons.Rounded.Add) { addOpen = false; downloadUrl = "" },
                SheetChoice("Play an audio link", Icons.Rounded.Search) { addOpen = false; directLink = true },
            ))
        }
        downloadUrl?.let { DownloadDialog(model, it) { downloadUrl = null } }
        if (directLink) DirectLinkDialog(model) { directLink = false }
        selected?.let { track -> TrackSheet(
            track, model, { selected = null },
            { selected = null; editing = track }, { selected = null; audioLab = track },
            { request -> selected = null; export(request) },
            { selected = null; model.saveOffline(track) },
        ) }
        editing?.let { track -> DetailsDialog(track, { editing = null }) { title, artist, album ->
            model.saveTags(track, title, artist, album)
            editing = null
        } }
        audioLab?.let { track -> AudioLabDialog(track, { audioLab = null }) { request ->
            audioLab = null
            export(request)
        } }
        if (queueOpen) QueueSheet(player, model, { queueOpen = false })
        val playingItem = player.current
        if (lyricsOpen && playingItem != null) {
            val revision by model.lyricsRevision.collectAsStateWithLifecycle()
            LyricsDialog(playingItem, revision, choose = {
                model.pendingLyrics = playingItem.id
                pickLyrics.launch(arrayOf("*/*"))
            }, close = { lyricsOpen = false })
        }
    }
}

@Composable
private fun BrandBar(showAdd: Boolean, add: () -> Unit, settings: () -> Unit, profile: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(start = 20.dp, end = 14.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
            RusonixMark(Modifier.size(34.dp))
        }
        Text("Rusonix", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (showAdd) IconButton(onClick = add) { Icon(Icons.Rounded.Add, "Add music") }
        IconButton(onClick = profile) { Icon(Icons.Rounded.Person, "Profile") }
        IconButton(onClick = settings) { Icon(Icons.Rounded.Tune, "Settings") }
    }
}


@Composable
private fun AppNavigation(selection: Tab, select: (Tab) -> Unit, appearance: Appearance, album: Color?) {
    val floating = appearance.navigation == NavigationStyle.FLOATING
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(if (floating) appearance.rounding.dp else 0.dp)
    val container = if (floating) colors.surfaceContainerHigh.copy(alpha = if (android.os.Build.VERSION.SDK_INT >= 31) .72f else .965f)
        else colors.surfaceContainer
    Surface(
        modifier = Modifier.fillMaxWidth().then(
            if (floating) Modifier.padding(horizontal = 12.dp, vertical = 6.dp) else Modifier
        ).glassPanel(shape),
        shape = shape, color = container,
        border = if (floating) BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.85f)) else null,
    ) {
        NavigationBar(windowInsets = WindowInsets(0, 0, 0, 0), containerColor = Color.Transparent,
            tonalElevation = 0.dp, modifier = Modifier.height(if (LocalDensity.current.fontScale > 1.15f) 80.dp else 72.dp)) {
            for (destination in listOf(Tab.HOME, Tab.SEARCH, Tab.LIBRARY, Tab.STUDIO)) {
                NavigationBarItem(
                    selected = selection == destination, onClick = { select(destination) },
                    icon = { Icon(destination.image, if (LocalDensity.current.fontScale > 1.15f && selection != destination) destination.label else null, Modifier.size(21.dp)) },
                    label = { Text(destination.label, maxLines = 1, softWrap = false) },
                    alwaysShowLabel = LocalDensity.current.fontScale <= 1.15f,
                    colors = NavigationBarItemDefaults.colors(
                        indicatorColor = if (floating && album != null)
                            androidx.compose.ui.graphics.lerp(colors.primaryContainer, album, 0.25f) else colors.primaryContainer,
                        selectedIconColor = colors.onPrimaryContainer,
                        selectedTextColor = colors.onSurface,
                    ),
                )
            }
        }
    }
}
