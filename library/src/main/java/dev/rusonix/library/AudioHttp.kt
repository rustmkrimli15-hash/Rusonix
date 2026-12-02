package dev.rusonix.library

import java.io.IOException
import java.net.URI
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

/** Network boundary for direct audio. Every redirect passes the same checks as the input URL. */
object AudioHttp {
    fun canonicalSource(raw: String): String {
        val uri = android.net.Uri.parse(raw.trim())
        if (uri.scheme == "https" && uri.userInfo == null && uri.port == -1) {
            val id = when (uri.host?.lowercase(Locale.ROOT)) {
                "www.youtube.com", "music.youtube.com", "youtube.com" ->
                    if (uri.path == "/watch") uri.getQueryParameter("v") else null
                "youtu.be" -> uri.pathSegments.singleOrNull()
                else -> null
            }
            if (id?.matches(Regex("[A-Za-z0-9_-]{11}")) == true) return "https://www.youtube.com/watch?v=$id"
        }
        return url(raw).toASCIIString()
    }

    fun url(raw: String): URI {
        val target = runCatching { URI(raw.trim()) }.getOrNull()
            ?: throw IllegalArgumentException("Enter a full HTTPS audio URL.")
        val host = target.host?.lowercase(Locale.ROOT)?.trimEnd('.').orEmpty()
        require(target.scheme.equals("https", ignoreCase = true) && host.isNotEmpty() &&
            target.rawUserInfo == null && target.rawFragment == null) { "Use a direct HTTPS audio URL." }
        if (isVideo(target)) return target
        require(providerHosts.none { host == it || host.endsWith(".$it") }) {
            "Open YouTube media in the official YouTube app or website."
        }
        return target.normalize()
    }

    @Throws(IOException::class)
    fun connect(raw: String, range: String? = null, ifRange: String? = null): HttpsURLConnection {
        val source = url(raw)
        val youtube = isVideo(source)
        var target = if (youtube) YouTubeAudio.resolve(source) else source
        repeat(6) {
            val connection = target.toURL().openConnection() as HttpsURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 12_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("User-Agent", "Rusonix/0.3 (https://github.com/rustmkrimli15-hash/Rusonix)")
            connection.setRequestProperty("Accept", "audio/*,application/ogg,application/octet-stream;q=0.8")
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (range != null) connection.setRequestProperty("Range", range)
            if (ifRange != null) connection.setRequestProperty("If-Range", ifRange)
            try {
                when (val code = connection.responseCode) {
                    200, 206 -> {
                        val mime = connection.contentType.orEmpty().substringBefore(';').trim().lowercase(Locale.ROOT)
                        check(mime.startsWith("audio/") || mime in binaryTypes || (youtube && mime == "video/mp4")) {
                            "The server did not return a direct audio file."
                        }
                        return connection
                    }
                    301, 302, 303, 307, 308 -> {
                        val location = connection.getHeaderField("Location") ?: error("Missing redirect destination.")
                        val next = target.resolve(location)
                        target = if (youtube) next.also { require(it.scheme == "https" && it.host?.endsWith(".googlevideo.com") == true && it.userInfo == null) } else url(next.toString()).also { require(!isVideo(it)) }
                    }
                    408, 429, in 500..599 -> throw IOException("The audio server is temporarily unavailable.")
                    else -> error("Audio server returned HTTP $code.")
                }
            } catch (failure: Exception) {
                connection.disconnect()
                throw failure
            }
            connection.disconnect()
        }
        error("Too many redirects from the audio server.")
    }

    private fun isVideo(uri: URI) = uri.toString().matches(Regex("https://www[.]youtube[.]com/watch[?]v=[A-Za-z0-9_-]{11}"))

    private val providerHosts = listOf(
        "youtube.com", "youtu.be", "youtube-nocookie.com", "googlevideo.com", "youtube.googleapis.com",
    )
    private val binaryTypes = setOf("", "application/octet-stream", "application/ogg", "binary/octet-stream")
}
