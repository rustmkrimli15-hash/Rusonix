package dev.rusonix.app

import android.net.Uri
import android.util.Xml
import kotlinx.coroutines.*
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal object YouTubeExplore {
    private val videoId = Regex("[A-Za-z0-9_-]{11}")
    private val entityId = Regex("Q[1-9][0-9]*")

    suspend fun channel(id: String): List<YouTubeResult> = withContext(Dispatchers.IO) {
        require(id.matches(Regex("UC[A-Za-z0-9_-]{22}")))
        parseFeed(read("https://www.youtube.com/feeds/videos.xml?channel_id=$id", 512_000))
    }

    internal fun parseFeed(xml: String): List<YouTubeResult> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(xml.reader())
        var entry = false
        var id = ""
        var title = ""
        var channel = ""
        return buildList {
            while (parser.eventType != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG) {
                    when {
                        parser.name == "entry" -> { entry = true; id = ""; title = ""; channel = "" }
                        entry && parser.name == "videoId" -> id = parser.nextText()
                        entry && parser.name == "title" && parser.namespace == "http://www.w3.org/2005/Atom" -> title = parser.nextText()
                        entry && parser.name == "name" && parser.namespace == "http://www.w3.org/2005/Atom" -> channel = parser.nextText()
                    }
                } else if (parser.eventType == XmlPullParser.END_TAG && parser.name == "entry") {
                    if (id.matches(videoId) && title.isNotBlank()) add(result(id, title, channel))
                    entry = false
                }
                parser.next()
            }
        }.distinctBy { it.id }
    }

    private fun result(id: String, title: String, author: String) = YouTubeResult(id, title.trim(), author.trim(),
        DiscoveryKind.VIDEO, Uri.parse("https://i.ytimg.com/vi/$id/mqdefault.jpg"))

    private fun wiki(vararg params: Pair<String, String>): JSONObject {
        val builder = Uri.parse("https://www.wikidata.org/w/api.php").buildUpon()
            .appendQueryParameter("format", "json")
        for ((key, value) in params) builder.appendQueryParameter(key, value)
        val json = JSONObject(read(builder.build().toString(), 4_000_000))
        check(!json.has("error")) { "The music index could not complete this query. Try a shorter name." }
        return json
    }

    /** Search public structured song / performer records, then verify linked videos with YouTube oEmbed. */
    suspend fun search(text: String, artist: Boolean, cursor: String?): CatalogPage<YouTubeResult> = withContext(Dispatchers.IO) {
        val query = text.trim().take(160).replace(Regex("[^\\p{L}\\p{N} '\\-]"), " ").trim()
        if (query.isEmpty()) return@withContext CatalogPage(emptyList(), null)
        val terms = if (artist) {
            val artists = wiki("action" to "wbsearchentities", "search" to query, "language" to "en", "type" to "item",
                "limit" to "6").optJSONArray("search")
            val identifiers = (0 until (artists?.length() ?: 0)).mapNotNull {
                artists?.optJSONObject(it)?.optString("id")?.takeIf(entityId::matches)
            }
            if (identifiers.isEmpty()) return@withContext CatalogPage(emptyList(), null)
            "haswbstatement:" + identifiers.joinToString("|") { "P175=$it" } + " haswbstatement:P1651"
        } else "$query haswbstatement:P1651 haswbstatement:P175"
        val search = wiki("action" to "query", "list" to "search", "srsearch" to terms,
            "srprop" to "", "srlimit" to "6", "sroffset" to (cursor ?: "0"))
        val hits = search.optJSONObject("query")?.optJSONArray("search")
        val ids = (0 until (hits?.length() ?: 0)).mapNotNull {
            hits?.optJSONObject(it)?.optString("title")?.takeIf(entityId::matches)
        }
        val next = search.optJSONObject("continue")?.optInt("sroffset", -1)?.takeIf { it >= 0 }?.toString()
        if (ids.isEmpty()) return@withContext CatalogPage(emptyList(), next)
        val entities = wiki("action" to "wbgetentities", "ids" to ids.joinToString("|"), "props" to "claims")
            .optJSONObject("entities")
        val videos = ids.mapNotNull { item ->
            val claims = entities?.optJSONObject(item)?.optJSONObject("claims")?.optJSONArray("P1651")
            (0 until (claims?.length() ?: 0)).asSequence().mapNotNull { i -> claims?.optJSONObject(i) }
                .filter { it.optString("rank") != "deprecated" }
                .mapNotNull { it.optJSONObject("mainsnak")?.optJSONObject("datavalue")?.optString("value") }
                .firstOrNull(videoId::matches)
        }.distinct()
        val rows = videos.map { id -> async { recording(id) } }.awaitAll().filterNotNull()
        CatalogPage(rows, next)
    }

    suspend fun recording(id: String): YouTubeResult? = withContext(Dispatchers.IO) {
        require(videoId.matches(id))
        val endpoint = Uri.parse("https://www.youtube.com/oembed").buildUpon()
            .appendQueryParameter("url", "https://www.youtube.com/watch?v=$id")
            .appendQueryParameter("format", "json").build()
        try {
            val info = JSONObject(read(endpoint.toString(), 40_000))
            val title = info.optString("title")
            if (title.isBlank()) null else result(id, title, info.optString("author_name"))
        } catch (e: CatalogHttpFailure) {
            if (e.code in setOf(400, 401, 403, 404)) null else throw e
        }
    }

    private class CatalogHttpFailure(val code: Int) : IOException("Catalog HTTP $code")

    private fun read(address: String, limit: Int): String {
        val connection = URL(address).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.setRequestProperty("User-Agent", "Rusonix/0.3 (https://github.com/rustmkrimli15-hash/Rusonix)")
            val status = connection.responseCode
            if (status != 200) throw CatalogHttpFailure(status)
            return connection.inputStream.use { input ->
                val bytes = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    check(bytes.size() + n <= limit) { "Music catalog response was too large. Try a narrower search." }
                    bytes.write(buffer, 0, n)
                }
                bytes.toString("UTF-8")
            }
        } finally { connection.disconnect() }
    }
}
