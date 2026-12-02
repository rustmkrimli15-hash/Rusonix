package dev.rusonix.app

import android.net.Uri
import android.text.Html
import dev.rusonix.library.SavedTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

data class CatalogPage<T>(val entries: List<T>, val next: String?)
interface AudioCatalog {
    suspend fun search(query: String, cursor: String?): CatalogPage<LicensedSong>
}
data class LicensedSong(val track: SavedTrack, val page: Uri, val license: Uri, val licenseName: String, val artwork: Uri?) {
    val credit get() = "${track.title} — ${track.artist}\n$page\n$licenseName · $license"
}

object Commons : AudioCatalog {
    override suspend fun search(query: String, cursor: String?): CatalogPage<LicensedSong> = withContext(Dispatchers.IO) {
        require(query.isNotBlank()) { "Enter a song or artist." }
        val uri = Uri.parse("https://commons.wikimedia.org/w/api.php").buildUpon()
            .appendQueryParameter("action", "query").appendQueryParameter("format", "json")
            .appendQueryParameter("generator", "search").appendQueryParameter("gsrnamespace", "6")
            .appendQueryParameter("gsrsearch", "filetype:audio ${query.trim().take(160)}")
            .appendQueryParameter("gsrlimit", "12").appendQueryParameter("gsroffset", cursor ?: "0")
            .appendQueryParameter("prop", "imageinfo").appendQueryParameter("iiprop", "url|mime|size|extmetadata")
            .appendQueryParameter("iiurlwidth", "240")
            .appendQueryParameter("iiextmetadatafilter", "Artist|LicenseShortName|LicenseUrl|ObjectName").build()
        val http = URL(uri.toString()).openConnection() as HttpsURLConnection
        try {
            http.instanceFollowRedirects = false
            http.connectTimeout = 12000
            http.readTimeout = 18000
            http.setRequestProperty("User-Agent", "Rusonix/0.3 (https://github.com/rustmkrimli15-hash/Rusonix)")
            val status = http.responseCode
            check(status == 200) { httpFailure(status) }
            val json = http.inputStream.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = stream.read(buffer)
                    if (n < 0) break
                    check(out.size() + n <= 2_000_000) { "Search response is too large. Try a more specific song." }
                    out.write(buffer, 0, n)
                }
                out.toString("UTF-8")
            }
            parse(json)
        } finally { http.disconnect() }
    }

    internal fun httpFailure(code: Int) = when (code) {
        429 -> "Wikimedia Commons has rate-limited this device. Try again later."
        in 500..599 -> "Wikimedia Commons is temporarily unavailable. Try again later."
        else -> "Wikimedia Commons returned HTTP $code. Retry or search on your device."
    }

    internal fun parse(response: String): CatalogPage<LicensedSong> {
        val json = JSONObject(response)
        check(!json.has("error")) { "Commons could not complete the search. Try a shorter song title." }
        val rows = json.optJSONObject("query")?.optJSONObject("pages")
        val songs = rows?.keys()?.asSequence()?.map { rows.getJSONObject(it) }
            ?.sortedBy { it.optInt("index") }?.mapNotNull(::song)?.distinctBy { it.track.uri }?.toList().orEmpty()
        val next = json.optJSONObject("continue")?.optInt("gsroffset", -1)?.takeIf { it >= 0 }?.toString()
        return CatalogPage(songs, next)
    }

    private fun song(row: JSONObject): LicensedSong? {
        val info = row.optJSONArray("imageinfo")?.optJSONObject(0) ?: return null
        val url = trusted(info.optString("url"), "upload.wikimedia.org") ?: return null
        val page = trusted(info.optString("descriptionurl"), "commons.wikimedia.org") ?: return null
        val mime = info.optString("mime")
        if (!(mime.startsWith("audio/") || mime == "application/ogg")) return null
        val fields = info.optJSONObject("extmetadata") ?: return null
        fun field(key: String) = Html.fromHtml(fields.optJSONObject(key)?.optString("value").orEmpty(), Html.FROM_HTML_MODE_COMPACT)
            .toString().trim()
        val licenseName = field("LicenseShortName")
        val candidate = trusted(field("LicenseUrl").replaceFirst("http://", "https://"), "creativecommons.org")
        val license = when {
            candidate != null && (candidate.path.orEmpty().startsWith("/licenses/") ||
                candidate.path.orEmpty().startsWith("/publicdomain/")) -> candidate
            licenseName.equals("Public domain", true) -> Uri.parse("https://creativecommons.org/publicdomain/mark/1.0/")
            licenseName.equals("CC0", true) -> Uri.parse("https://creativecommons.org/publicdomain/zero/1.0/")
            else -> return null
        }
        val title = field("ObjectName").ifBlank { row.optString("title").removePrefix("File:").substringBeforeLast('.') }.take(240)
        if (title.isBlank()) return null
        val artist = field("Artist").take(300)
        val duration = (info.optDouble("duration", 0.0) * 1000).toLong().coerceAtLeast(0)
        val thumbnail = trusted(info.optString("thumburl"), "upload.wikimedia.org")?.takeIf { it.path.orEmpty().contains("/thumb/") }
        return LicensedSong(SavedTrack(url.toString(), title, artist, "Wikimedia Commons", duration, mime, null),
            page, license, licenseName.ifBlank { "Creative Commons" }, thumbnail)
    }

    private fun trusted(raw: String, host: String): Uri? = Uri.parse(raw).takeIf {
        it.scheme == "https" && it.encodedAuthority == host
    }
}
