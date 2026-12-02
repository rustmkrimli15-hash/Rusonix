package dev.rusonix.app

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

enum class DiscoveryKind(val apiType: String, val label: String, val idKey: String) {
    VIDEO("video", "Music videos", "videoId"),
    CHANNEL("channel", "Artist channels", "channelId"),
    PLAYLIST("playlist", "Playlists", "playlistId"),
}

data class YouTubeResult(
    val id: String, val title: String, val channel: String, val kind: DiscoveryKind, val artwork: Uri?,
    val browseId: String? = null, val durationMs: Long = 0, val album: String = "",
) {
    val link: Uri get() = when (kind) {
        DiscoveryKind.VIDEO -> Uri.parse("https://www.youtube.com/watch?v=$id")
        DiscoveryKind.CHANNEL -> Uri.parse("https://www.youtube.com/channel/$id")
        DiscoveryKind.PLAYLIST -> Uri.parse("https://www.youtube.com/playlist?list=$id")
    }
}

class YouTube(private val context: Context) {
    suspend fun search(query: String, apiKey: String, kind: DiscoveryKind, cursor: String? = null): CatalogPage<YouTubeResult> =
        withContext(Dispatchers.IO) {
        require(query.isNotBlank()) { "Enter an artist, track, or album." }
        require(apiKey.matches(Regex("[a-zA-Z0-9_-]{20,100}"))) { "Enter a YouTube Data API key first." }
        val endpoint = Uri.parse("https://www.googleapis.com/youtube/v3/search").buildUpon()
            .appendQueryParameter("part", "snippet")
            .appendQueryParameter("maxResults", "25")
            .appendQueryParameter("type", kind.apiType)
            .appendQueryParameter("fields", "nextPageToken,items(id,snippet(title,channelTitle,thumbnails/medium/url))")
            .appendQueryParameter("q", query.trim().take(160))
            .apply {
                cursor?.let { appendQueryParameter("pageToken", it) }
                if (kind == DiscoveryKind.VIDEO) appendQueryParameter("videoCategoryId", "10")
            }.build()
        val connection = java.net.URI(endpoint.toString()).toURL().openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("X-Goog-Api-Key", apiKey)
            connection.setRequestProperty("X-Android-Package", context.packageName)
            signingFingerprint()?.let { connection.setRequestProperty("X-Android-Cert", it) }
            when (connection.responseCode) {
                200 -> Unit
                400, 401 -> error("The YouTube request or API key was invalid.")
                403 -> error("YouTube rejected the request. Check that the Data API is enabled and that your key and quota allow search.")
                429 -> error("YouTube rate-limited this request. Try again later.")
                else -> error("YouTube search is temporarily unavailable.")
            }
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            CatalogPage(parseSearch(response, kind), JSONObject(response).optString("nextPageToken").takeIf { it.isNotBlank() })
        } finally {
            connection.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private fun signingFingerprint(): String? {
        val manager = context.packageManager
        val name = context.packageName
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            manager.getPackageInfo(name, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
        } else manager.getPackageInfo(name, PackageManager.GET_SIGNATURES).signatures
        val cert = signatures?.firstOrNull() ?: return null
        return MessageDigest.getInstance("SHA-1").digest(cert.toByteArray())
            .joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
    }

    companion object {
        internal fun parseSearch(response: String, kind: DiscoveryKind): List<YouTubeResult> {
            val results = JSONObject(response).optJSONArray("items")
            return buildList {
                for (index in 0 until (results?.length() ?: 0)) {
                    val item = results?.optJSONObject(index) ?: continue
                    val id = item.optJSONObject("id")?.optString(kind.idKey) ?: continue
                    if (!id.matches(Regex("[A-Za-z0-9_-]{1,100}"))) continue
                    val info = item.optJSONObject("snippet") ?: continue
                    val thumbnail = info.optJSONObject("thumbnails")?.optJSONObject("medium")?.optString("url")
                        ?.let(Uri::parse)?.takeIf { it.scheme == "https" && it.host in setOf("i.ytimg.com", "yt3.ggpht.com", "yt3.googleusercontent.com") }
                    val title = html(info.optString("title"))
                    if (title.isNotBlank()) add(YouTubeResult(id, title, html(info.optString("channelTitle")), kind, thumbnail))
                }
            }.distinctBy { it.id }
        }

        private fun html(value: String) = android.text.Html.fromHtml(value, android.text.Html.FROM_HTML_MODE_LEGACY)
            .toString().trim()


    }
}

internal suspend fun catalogMusicSearch(query: String, category: String, cursor: String?): CatalogPage<YouTubeResult> =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val (rows, next) = dev.rusonix.library.MusicCatalog.search(query, category, cursor)
        CatalogPage(rows.map { row ->
            val kind = when (row.type) {
                "Song" -> DiscoveryKind.VIDEO
                "Artist" -> DiscoveryKind.CHANNEL
                else -> DiscoveryKind.PLAYLIST
            }
            YouTubeResult(row.id, row.title, row.artist.ifBlank { row.type }, kind, row.image?.let(Uri::parse), durationMs = row.durationMs)
        }, next)
    }
