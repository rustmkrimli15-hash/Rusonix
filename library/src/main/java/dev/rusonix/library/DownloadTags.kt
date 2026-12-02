package dev.rusonix.library

import android.graphics.BitmapFactory
import android.os.ParcelFileDescriptor
import com.kyant.taglib.Picture
import com.kyant.taglib.TagLib
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import javax.net.ssl.HttpsURLConnection

data class DownloadTags(val title: String, val artist: String?, val album: String?, val cover: String?) {
    fun write(file: File, loadCover: (String) -> ByteArray? = ::fetchCover) {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE).use { handle ->
            fun fd() = handle.dup().detachFd()
            val metadata = TagLib.getMetadata(fd(), true) ?: error("This container does not support download tags.")
            val fields = metadata.propertyMap
            for ((key, value) in mapOf("TITLE" to title, "ARTIST" to artist, "ALBUM" to album))
                if (!value.isNullOrBlank()) fields[key] = arrayOf(value)
            check(TagLib.savePropertyMap(fd(), fields)) { "Could not save audio metadata." }
            if (metadata.pictures.isEmpty() && cover != null) {
                val address = requireNotNull(cover)
                val bytes = runCatching { loadCover(address) }.getOrNull()
                    ?: runCatching { loadCover(address) }.getOrNull() ?: return
                val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, info)
                if (info.outWidth <= 0 || info.outHeight <= 0 || info.outWidth.toLong() * info.outHeight > 16_000_000) return
                val picture = if (info.outMimeType in listOf("image/jpeg", "image/png"))
                    Picture(bytes, "", "Front Cover", info.outMimeType)
                else {
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
                    val png = ByteArrayOutputStream()
                    try { if (!bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, png)) return }
                    finally { bitmap.recycle() }
                    Picture(png.toByteArray(), "", "Front Cover", "image/png")
                }
                check(TagLib.savePictures(fd(), arrayOf(picture))) { "Could not embed album artwork." }
            }
        }
    }

    private fun fetchCover(address: String): ByteArray? {
        val uri = URI(address)
        if (uri.scheme != "https" || uri.userInfo != null || uri.host == null) return null
        val http = uri.toURL().openConnection() as HttpsURLConnection
        try {
            http.instanceFollowRedirects = false
            http.connectTimeout = 7000
            http.readTimeout = 9000
            if (http.responseCode != 200 || http.contentLengthLong > 5_000_000) return null
            return http.inputStream.use { stream ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(16_384)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > 5_000_000) return null
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
        } finally { http.disconnect() }
    }
}
