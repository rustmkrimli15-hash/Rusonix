package dev.rusonix.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import dev.rusonix.library.AudioHttp
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import javax.net.ssl.HttpsURLConnection

/** Media3 progressive audio source using the same HTTPS policy as offline transfers. */
@UnstableApi
internal class DirectStream : BaseDataSource(true) {
    private var connection: HttpsURLConnection? = null
    private var input: InputStream? = null
    private var opened = false
    private var remaining = C.LENGTH_UNSET.toLong()

    override fun open(spec: DataSpec): Long {
        transferInitializing(spec)
        val range = when {
            spec.length != C.LENGTH_UNSET.toLong() -> "bytes=${spec.position}-${spec.position + spec.length - 1}"
            spec.position > 0 -> "bytes=${spec.position}-"
            else -> null
        }
        try {
            val response = AudioHttp.connect(spec.uri.toString(), range)
            connection = response
            if (response.responseCode == 206) {
                val actual = response.getHeaderField("Content-Range").orEmpty()
                    .removePrefix("bytes ").substringBefore('-').toLongOrNull()
                if (actual != spec.position) throw IOException("The audio host returned an invalid byte range.")
            } else if (spec.position > 0) {
                throw IOException("This audio host does not support seeking.")
            }
            input = response.inputStream
            remaining = if (spec.length != C.LENGTH_UNSET.toLong()) spec.length else response.contentLengthLong
            opened = true
            transferStarted(spec)
            return remaining
        } catch (failure: Exception) {
            close()
            throw if (failure is IOException) failure else IOException("The direct audio source could not be opened.", failure)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val requested = if (remaining < 0) length else minOf(length.toLong(), remaining).toInt()
        val read = checkNotNull(input).read(buffer, offset, requested)
        if (read < 0) {
            if (remaining > 0) throw EOFException("The audio stream ended early.")
            return C.RESULT_END_OF_INPUT
        }
        if (remaining > 0) remaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = connection?.url?.toString()?.let(Uri::parse)

    override fun close() {
        try {
            input?.close()
        } finally {
            input = null
            connection?.disconnect()
            connection = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }
}
