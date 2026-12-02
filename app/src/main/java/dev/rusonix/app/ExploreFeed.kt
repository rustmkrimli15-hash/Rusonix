package dev.rusonix.app

import android.net.Uri
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

internal data class ExploreMood(val title: String, val browseId: String, val params: String) {
    val key get() = "$browseId/$params"
}
internal data class ExplorePage(val shelves: Map<String, List<YouTubeResult>>, val moods: List<ExploreMood>, val next: String? = null)

private fun JSONObject.path(vararg keys: String): JSONObject? =
    keys.fold(this as JSONObject?) { node, key -> node?.optJSONObject(key) }

private fun JSONArray?.objects() = (0 until (this?.length() ?: 0)).mapNotNull { this?.optJSONObject(it) }
private fun JSONObject?.words() = this?.optJSONArray("runs").objects().joinToString("") { it.optString("text") }

internal object ExploreFeed {
    suspend fun load(mood: ExploreMood? = null, cursor: String? = null): ExplorePage = withContext(Dispatchers.IO) {
        if (cursor != null) return@withContext parse(request("browse", JSONObject().put("continuation", cursor), null))
        val page = parse(browse(mood?.browseId ?: "FEmusic_explore", mood?.params))
        if (mood != null || page.shelves.values.flatten().any { it.kind == DiscoveryKind.VIDEO }) return@withContext page
        val albums = page.shelves.values.flatten().filter { it.browseId?.startsWith("MPRE") == true }.take(4)
        val picks = albums.map { album -> async {
            try { tracks(album).take(3) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { emptyList() }
        } }.awaitAll().flatten().distinctBy { it.id }
        if (picks.isEmpty()) page else page.copy(shelves = mapOf("From new releases" to picks) + page.shelves)
    }

    suspend fun tracks(collection: YouTubeResult, token: String? = null): List<YouTubeResult> = withContext(Dispatchers.IO) {
        if (collection.id.startsWith("RD") && (collection.browseId.isNullOrEmpty() || token != null)) {
            val root = request("next", JSONObject().put("playlistId", collection.id), token)
            return@withContext mixTracks(root)
        }
        val root = browse(collection.browseId ?: "VL${collection.id}", token = token)
        val contents = root.optJSONObject("contents")
        val secondary = contents?.path("twoColumnBrowseResultsRenderer", "secondaryContents", "sectionListRenderer")
        val single = contents?.optJSONObject("singleColumnBrowseResultsRenderer")?.optJSONArray("tabs").objects()
            .firstOrNull()?.path("tabRenderer", "content", "sectionListRenderer")
        (secondary ?: single)?.optJSONArray("contents").objects().flatMap { section ->
            (section.optJSONObject("musicShelfRenderer") ?: section.optJSONObject("musicPlaylistShelfRenderer"))
                ?.optJSONArray("contents").objects().mapNotNull { item ->
                    val row = item.optJSONObject("musicResponsiveListItemRenderer") ?: return@mapNotNull null
                    if (excludesSong(row.path("overlay","musicItemThumbnailOverlayRenderer","content","musicPlayButtonRenderer","playNavigationEndpoint","watchEndpoint"))) return@mapNotNull null
                    val id = row.optJSONObject("playlistItemData")?.optString("videoId")
                        ?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) } ?: return@mapNotNull null
                    val columns = row.optJSONArray("flexColumns").objects()
                        .map { it.path("musicResponsiveListItemFlexColumnRenderer", "text").words() }
                    val title = columns.firstOrNull()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    YouTubeResult(id, title, columns.getOrNull(1).orEmpty().ifBlank { collection.channel.substringAfterLast(" • ") },
                        DiscoveryKind.VIDEO, collection.artwork, album = if (collection.browseId?.startsWith("MPRE") == true) collection.title else "")
                }
        }.distinctBy { it.id }
    }

    suspend fun personalHome(token: String, cursor: String? = null): ExplorePage = withContext(Dispatchers.IO) {
        val root = if (cursor == null) browse("FEmusic_home", token = token)
            else request("browse", JSONObject().put("continuation", cursor), token)
        parse(root)
    }

    internal fun authenticated(root: JSONObject): Boolean {
        val response = root.optJSONObject("responseContext") ?: return false
        val web = response.optJSONObject("mainAppWebResponseContext")
        val signedOut = web?.opt("loggedOut") as? Boolean
        val flags = response.optJSONArray("serviceTrackingParams").objects()
            .flatMap { it.optJSONArray("params").objects() }
            .filter { it.optString("key") in setOf("logged_in", "yt_li") }
        return signedOut != true && (flags.isNotEmpty() || signedOut == false) && flags.all { it.optString("value") == "1" }
    }

    internal fun mixTracks(root: JSONObject): List<YouTubeResult> {
        val tabs = root.path("contents", "singleColumnMusicWatchNextResultsRenderer", "tabbedRenderer",
            "watchNextTabbedResultsRenderer")?.optJSONArray("tabs").objects()
        return tabs.flatMap { tab ->
            tab.path("tabRenderer", "content", "musicQueueRenderer", "content", "playlistPanelRenderer")
                ?.optJSONArray("contents").objects().mapNotNull { item ->
                    val row = item.optJSONObject("playlistPanelVideoRenderer")
                        ?: item.path("playlistPanelVideoWrapperRenderer", "primaryRenderer", "playlistPanelVideoRenderer")
                        ?: return@mapNotNull null
                    if (excludesSong(row.path("navigationEndpoint", "watchEndpoint"))) return@mapNotNull null
                    val id = row.optString("videoId").takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) } ?: return@mapNotNull null
                    YouTubeResult(id, row.optJSONObject("title").words(), row.optJSONObject("shortBylineText").words(),
                        DiscoveryKind.VIDEO, Uri.parse("https://i.ytimg.com/vi/$id/mqdefault.jpg"))
                }
        }.distinctBy { it.id }
    }

    private fun browse(id: String, params: String? = null, token: String? = null): JSONObject =
        request("browse", JSONObject().put("browseId", id).apply {
            if (params != null) put("params", params)
        }, token)

    private fun request(endpoint: String, body: JSONObject, token: String?): JSONObject {
        val locale = Locale.getDefault()
        val client = JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", "1.20260531.05.00")
            .put("hl", locale.language.ifBlank { "en" }).put("gl", locale.country.ifBlank { "US" })
        body.put("context", JSONObject().put("client", client))
        val http = URL("https://music.youtube.com/youtubei/v1/$endpoint").openConnection() as HttpsURLConnection
        try {
            http.connectTimeout = 12000
            http.readTimeout = 15000
            http.instanceFollowRedirects = false
            http.requestMethod = "POST"
            http.doOutput = true
            http.setRequestProperty("Content-Type", "application/json")
            if (token != null) {
                require(token.isNotBlank())
                http.setRequestProperty("Authorization", "Bearer $token")
                http.setRequestProperty("X-Origin", "https://music.youtube.com")
                http.setRequestProperty("X-Goog-Request-Time", (System.currentTimeMillis() / 1000).toString())
            }
            http.outputStream.use { it.write(body.toString().toByteArray()) }
            if (http.responseCode == 401) throw android.accounts.AuthenticatorException("Authorization expired")
            check(http.responseCode == 200)
            val root = JSONObject(http.inputStream.bufferedReader().use { it.readText() })
            if (token != null) check(authenticated(root)) { "YouTube Music did not confirm the account session." }
            return root
        } finally { http.disconnect() }
    }

    internal fun parse(root: JSONObject): ExplorePage {
        val tabs = root.path("contents", "singleColumnBrowseResultsRenderer")?.optJSONArray("tabs").objects()
        val sectionList = tabs.firstNotNullOfOrNull { it.path("tabRenderer", "content", "sectionListRenderer") }
            ?: root.path("continuationContents", "sectionListContinuation")
        val appended = root.optJSONArray("onResponseReceivedActions").objects().firstNotNullOfOrNull {
            it.path("appendContinuationItemsAction")?.optJSONArray("continuationItems")
        }
        val sections = (appended ?: sectionList?.optJSONArray("contents")).objects()
        val next = sectionList?.optJSONArray("continuations").objects().firstOrNull()?.optJSONObject("nextContinuationData")?.optString("continuation")
            ?: sections.lastOrNull()?.path("continuationItemRenderer", "continuationEndpoint", "continuationCommand")?.optString("token")
        val shelves = linkedMapOf<String, List<YouTubeResult>>()
        val moods = mutableListOf<ExploreMood>()
        for (section in sections) {
            val shelf = section.optJSONObject("musicCarouselShelfRenderer") ?: section.optJSONObject("gridRenderer") ?: continue
            val title = (shelf.path("header", "musicCarouselShelfBasicHeaderRenderer", "title")
                ?: shelf.path("header", "gridHeaderRenderer", "title")).words().ifBlank { "Collections" }
            val destination = shelf.path("header", "musicCarouselShelfBasicHeaderRenderer", "title")
                ?.optJSONArray("runs").objects().firstOrNull()?.path("navigationEndpoint", "browseEndpoint")?.optString("browseId").orEmpty()
            if (destination.contains("videos", true) || title.contains("video", true) || title.contains("shorts", true)) continue
            val items = (shelf.optJSONArray("contents") ?: shelf.optJSONArray("items")).objects()
            for (item in items) {
                val button = item.optJSONObject("musicNavigationButtonRenderer") ?: continue
                val browse = button.path("clickCommand", "browseEndpoint") ?: continue
                val label = button.optJSONObject("buttonText").words()
                val id = browse.optString("browseId")
                // The root already exposes individual mood filters alongside the other destinations.
                if (label.isNotBlank() && id.isNotBlank() && id != "FEmusic_moods_and_genres") {
                    moods += ExploreMood(label, id, browse.optString("params"))
                }
            }
            val rows = items.mapNotNull {
                it.optJSONObject("musicTwoRowItemRenderer")?.let(::row)
                    ?: it.optJSONObject("musicResponsiveListItemRenderer")?.let(::songRow)
            }
            if (rows.isNotEmpty()) shelves[title] = (shelves[title].orEmpty() + rows).distinctBy { it.id }
        }
        return ExplorePage(shelves, moods.distinctBy { it.browseId to it.params }, next?.takeIf { it.isNotBlank() })
    }

    private fun watchType(watch: JSONObject?) = watch?.path("watchEndpointMusicSupportedConfigs",
        "watchEndpointMusicConfig")?.optString("musicVideoType").orEmpty()

    private fun excludesSong(watch: JSONObject?) = watchType(watch).let { it.isNotBlank() && it != "MUSIC_VIDEO_TYPE_ATV" }

    private fun songRow(node: JSONObject): YouTubeResult? {
        val columns = node.optJSONArray("flexColumns").objects().map { it.path("musicResponsiveListItemFlexColumnRenderer", "text") }
        val watch = columns.firstOrNull()?.optJSONArray("runs").objects().firstOrNull()?.path("navigationEndpoint", "watchEndpoint")
            ?: node.path("overlay", "musicItemThumbnailOverlayRenderer", "content", "musicPlayButtonRenderer", "playNavigationEndpoint", "watchEndpoint")
        if (excludesSong(watch)) return null
        val id = (node.optJSONObject("playlistItemData")?.optString("videoId") ?: watch?.optString("videoId"))
            ?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) } ?: return null
        val title = columns.firstOrNull().words().takeIf { it.isNotBlank() } ?: return null
        return YouTubeResult(id, title, columns.getOrNull(1).words(), DiscoveryKind.VIDEO,
            Uri.parse("https://i.ytimg.com/vi/$id/mqdefault.jpg"))
    }

    private fun row(node: JSONObject): YouTubeResult? {
        val play = node.path("thumbnailOverlay", "musicItemThumbnailOverlayRenderer", "content", "musicPlayButtonRenderer", "playNavigationEndpoint")
        val end = node.optJSONObject("navigationEndpoint")
        val watch = end?.optJSONObject("watchEndpoint") ?: play?.optJSONObject("watchEndpoint")
        val video = watch?.optString("videoId")
        val list = (play?.optJSONObject("watchPlaylistEndpoint") ?: end?.optJSONObject("watchPlaylistEndpoint"))?.optString("playlistId")
            ?: watch?.optString("playlistId")?.takeIf { it.isNotBlank() }
            ?: end?.optJSONObject("browseEndpoint")?.optString("browseId")?.takeIf { it.startsWith("VL") }?.drop(2)
        val mix = list?.startsWith("RD") == true && (video.isNullOrBlank() || end?.has("browseEndpoint") == true
            || end?.has("watchPlaylistEndpoint") == true || watch?.has("watchEndpointMusicSupportedConfigs") != true)
        val id = video?.takeUnless { mix }?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
            ?: list?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{4,150}")) } ?: return null
        if (id == video && watchType(watch) != "MUSIC_VIDEO_TYPE_ATV") return null
        val title = node.optJSONObject("title").words().takeIf { it.isNotBlank() } ?: return null
        val image = node.path("thumbnailRenderer", "musicThumbnailRenderer", "thumbnail")?.optJSONArray("thumbnails").objects()
            .lastOrNull()?.optString("url")?.let(Uri::parse)?.takeIf { it.scheme == "https" }
        val subtitle = node.optJSONObject("subtitle")
        val artist = subtitle?.optJSONArray("runs").objects().filter { it.has("navigationEndpoint") }
            .joinToString(", ") { it.optString("text") }.ifBlank { subtitle.words() }
        return YouTubeResult(id, title, artist,
            if (id == video) DiscoveryKind.VIDEO else DiscoveryKind.PLAYLIST, image, end?.optJSONObject("browseEndpoint")?.optString("browseId"))
    }
}
