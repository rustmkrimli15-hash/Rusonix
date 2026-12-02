package dev.rusonix.library

import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal object YouTubeAudio {
    private val initialized by lazy { NewPipe.init(object : Downloader() {
        override fun execute(request: Request): Response {
            val conn = URL(request.url()).openConnection() as HttpsURLConnection
            try {
                conn.connectTimeout = 12000
                conn.readTimeout = 18000
                conn.requestMethod = request.httpMethod()
                request.headers().forEach { (key, values) -> values.forEach { conn.addRequestProperty(key, it) } }
                request.dataToSend()?.let { bytes ->
                    conn.doOutput = true
                    conn.outputStream.use { it.write(bytes) }
                }
                val code = conn.responseCode
                val body = if (code < 400) conn.inputStream else conn.errorStream
                return Response(code, conn.responseMessage.orEmpty(), conn.headerFields.filterKeys { it != null },
                    body?.bufferedReader()?.use { it.readText() }.orEmpty(), conn.url.toString())
            } finally { conn.disconnect() }
        }
    }) }

    fun initialize() { initialized }

    fun resolve(page: URI): URI {
        initialized
        val info = StreamInfo.getInfo(ServiceList.YouTube, page.toString())
        val direct = info.audioStreams.filter { it.isUrl && it.deliveryMethod.name == "PROGRESSIVE_HTTP" }
            .maxByOrNull { it.averageBitrate } ?: info.videoStreams.firstOrNull { it.isUrl && it.deliveryMethod.name == "PROGRESSIVE_HTTP" && it.format?.mimeType == "video/mp4" }
            ?: error("No playable public audio stream was returned for this recording.")
        return URI(direct.content).also { require(it.scheme == "https" && it.host?.endsWith(".googlevideo.com") == true) }
    }
}
