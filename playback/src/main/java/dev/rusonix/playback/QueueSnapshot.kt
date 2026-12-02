package dev.rusonix.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import dev.rusonix.library.AudioHttp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@UnstableApi
internal class QueueSnapshot(private val context: Context) {
    private val preferences = context.getSharedPreferences("playback_queue", Context.MODE_PRIVATE)
    private var entries = JSONArray()
    private var offset = 0

    fun store(player: Player, timelineChanged: Boolean = false) {
        val index = player.currentMediaItemIndex
        if (timelineChanged || index !in offset until (offset + entries.length())) {
            offset = (index - MAX_ITEMS / 2).coerceIn(0, (player.mediaItemCount - MAX_ITEMS).coerceAtLeast(0))
            entries = JSONArray()
            for (i in offset until minOf(player.mediaItemCount, offset + MAX_ITEMS)) {
                val item = player.getMediaItemAt(i)
                entries.put(JSONObject().apply {
                    put("uri", item.localConfiguration?.uri?.toString().orEmpty())
                    put("id", item.mediaId)
                    put("title", item.mediaMetadata.title?.toString().orEmpty())
                    put("artist", item.mediaMetadata.artist?.toString().orEmpty())
                    put("album", item.mediaMetadata.albumTitle?.toString().orEmpty())
                    put("art", item.mediaMetadata.artworkUri?.toString().orEmpty())
                })
            }
        }
        preferences.edit().putString("entries", entries.toString())
            .putInt("index", index - offset).putLong("position", player.currentPosition.coerceAtLeast(0))
            .putBoolean("shuffle", player.shuffleModeEnabled).putInt("repeat", player.repeatMode).apply()
    }

    fun restore(player: Player) {
        val entryList = runCatching { JSONArray(preferences.getString("entries", "[]")) }.getOrNull() ?: return
        val previousIndex = preferences.getInt("index", 0)
        val items = mutableListOf<MediaItem>()
        var selected = 0
        var position = 0L
        for (i in 0 until entryList.length()) {
            val row = entryList.optJSONObject(i) ?: continue
            val uri = Uri.parse(row.optString("uri"))
            if (!available(uri)) continue
            if (i == previousIndex) {
                selected = items.size
                position = preferences.getLong("position", 0)
            }
            items += MediaItem.Builder().setMediaId(row.optString("id")).setUri(uri).setMediaMetadata(
                MediaMetadata.Builder().setTitle(row.optString("title")).setArtist(row.optString("artist"))
                    .setAlbumTitle(row.optString("album")).setArtworkUri(
                        row.optString("art").takeIf(String::isNotBlank)?.let(Uri::parse)
                    ).build()
            ).build()
        }
        if (items.isEmpty()) return
        player.setMediaItems(items, selected, if (items[selected].localConfiguration?.uri?.scheme == "https") 0 else position)
        player.shuffleModeEnabled = preferences.getBoolean("shuffle", false)
        player.repeatMode = preferences.getInt("repeat", 0).coerceIn(0, 2)
    }

    private fun available(uri: Uri): Boolean = when (uri.scheme) {
        "https" -> runCatching { AudioHttp.url(uri.toString()) }.isSuccess
        "file" -> uri.path?.let { File(it).isFile } == true
        "content" -> uri.authority == "media" || context.contentResolver.persistedUriPermissions.any {
            it.isReadPermission && it.uri == uri
        }
        else -> false
    }

    private companion object {
        const val MAX_ITEMS = 500
    }
}
