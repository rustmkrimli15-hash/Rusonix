package dev.rusonix.app

import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

internal fun sharedSongId(intent: android.content.Intent?): String? {
    if (intent?.action != android.content.Intent.ACTION_SEND || intent.type != "text/plain") return null
    val text = intent.getStringExtra(android.content.Intent.EXTRA_TEXT)?.take(4096) ?: return null
    return text.split(Regex("""\s+""")).firstNotNullOfOrNull(::youtubeVideoId)
}

internal fun youtubeVideoId(text: String): String? {
    val uri = Uri.parse(text.trim())
    if (uri.scheme != "https") return null
    val id = when (uri.encodedAuthority) {
        "youtu.be" -> uri.pathSegments.singleOrNull()
        "www.youtube.com", "youtube.com", "m.youtube.com", "music.youtube.com" ->
            if (uri.path == "/watch") uri.getQueryParameter("v") else null
        else -> null
    }
    return id?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
}

@Suppress("SetJavaScriptEnabled")
@Composable
internal fun YouTubePlayer(initialId: String, queue: List<YouTubeResult>, pauseAudio: () -> Unit, playlist: Boolean = false, close: () -> Unit) {
    var id by rememberSaveable(initialId) { mutableStateOf(initialId) }
    val song = queue.firstOrNull { it.id == id }
    if (!id.matches(if (playlist) Regex("[A-Za-z0-9_-]{10,100}") else Regex("[A-Za-z0-9_-]{11}"))) {
        LaunchedEffect(id) { close() }
        return
    }
    var attempt by remember(id) { mutableIntStateOf(0) }
    var failed by remember(id, attempt) { mutableStateOf(false) }
    LaunchedEffect(id) { pauseAudio() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { close() }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                TextButton(onClick = close) { Text("‹  Back") }
                key(id, attempt) {
                    if (!failed) AndroidView(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp).aspectRatio(16f / 9f),
                        factory = { context ->
                            WebView(context).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.mediaPlaybackRequiresUserGesture = false
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                        return request.isForMainFrame && request.url.scheme != "https"
                                    }
                                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                        if (request.isForMainFrame) {
                                            android.util.Log.w("RusonixVideo", "Embedded player failed: ${error.errorCode}")
                                            failed = true
                                        }
                                    }
                                }
                                val target = if (playlist) "https://www.youtube.com/embed/videoseries?list=$id&playsinline=1&autoplay=1" else "https://www.youtube.com/embed/$id?playsinline=1&autoplay=1"
                                loadUrl(target,
                                    mapOf("Referer" to "https://${context.packageName}/"))
                            }
                        },
                        onRelease = { view -> view.onPause(); view.stopLoading(); view.destroy() },
                    )
                }
                if (failed) Text("Couldn’t load the player.", Modifier.padding(horizontal = 16.dp))
                LazyColumn(Modifier.weight(1f)) {
                    item {
                        Column(Modifier.padding(16.dp)) {
                            Text(song?.title ?: if (playlist) "YouTube playlist" else "YouTube video", style = MaterialTheme.typography.headlineSmall)
                            Text(song?.channel ?: "YouTube", style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { attempt++ }) { Text("Reload player") }
                        }
                    }
                    val otherSongs = if (playlist) emptyList() else queue.filter { it.kind == DiscoveryKind.VIDEO && it.id != id }.distinctBy { it.id }
                    if (otherSongs.isNotEmpty()) item { Text("More from this list", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium) }
                    items(otherSongs, key = { it.id }) { row ->
                        Row(Modifier.fillMaxWidth().clickable { id = row.id }.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            DiscoveryArtwork(row.artwork, Modifier.size(124.dp, 72.dp))
                            Column { Text(row.title, style = MaterialTheme.typography.titleMedium); Text(row.channel, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PublisherDialog(id: String, close: () -> Unit, play: (YouTubeResult, List<YouTubeResult>) -> Unit) {
    var attempt by remember(id) { mutableIntStateOf(0) }
    var rows by remember(id) { mutableStateOf<List<YouTubeResult>?>(null) }
    var failed by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id, attempt) {
        failed = false
        try { rows = YouTubeExplore.channel(id) }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (e: Exception) { android.util.Log.w("RusonixSearch", "Channel unavailable: ${e.javaClass.simpleName}"); failed = true }
    }
    AlertDialog(onDismissRequest = close, title = { Text(rows?.firstOrNull()?.channel ?: "Channel videos") },
        text = {
            when {
                failed -> TextButton(onClick = { attempt++ }) { Text("Couldn’t load this channel. Retry") }
                rows == null -> CircularProgressIndicator()
                rows?.isEmpty() == true -> Text("No recent public uploads.")
                else -> androidx.compose.foundation.lazy.LazyColumn {
                    items(rows.orEmpty().size) { index ->
                        val row = rows.orEmpty()[index]
                        TextButton(onClick = { play(row, rows.orEmpty()) }) { Text(row.title) }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = close) { Text("Close") } })
}
