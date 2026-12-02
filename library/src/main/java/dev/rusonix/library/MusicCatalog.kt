package dev.rusonix.library

import android.net.Uri
import android.util.LruCache
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory as Filters
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.util.UUID

data class CatalogRecording(val id: String, val title: String, val artist: String, val type: String, val image: String?, val durationMs: Long)

object MusicCatalog {
    private data class Continuation(val query: String, val filter: String, val page: Page)
    private val pages = LruCache<String, Continuation>(32)

    fun suggestions(query: String): List<String> {
        YouTubeAudio.initialize()
        return ServiceList.YouTube.suggestionExtractor.suggestionList(query).distinct().take(5)
    }

    fun search(query: String, category: String, cursor: String?): Pair<List<CatalogRecording>, String?> {
        YouTubeAudio.initialize()
        val saved = cursor?.let { requireNotNull(pages.get(it)) { "Search again to refresh these results." } }
        require(saved == null || saved.query == query)
        val filter = saved?.filter ?: when (category) {
            "Albums" -> Filters.MUSIC_ALBUMS
            "Artists" -> Filters.MUSIC_ARTISTS
            "Playlists" -> Filters.MUSIC_PLAYLISTS
            "All" -> Filters.MUSIC_SONGS
            "Videos" -> Filters.VIDEOS
            else -> Filters.MUSIC_SONGS
        }
        val result = try {
            fetch(query, filter, saved?.page)
        } catch (failure: Exception) {
            if (saved != null || category != "Songs") throw failure
            return fetch(query, Filters.VIDEOS, null)
        }
        if (category == "All" && saved == null) {
            val collections = listOf(Filters.MUSIC_ALBUMS, Filters.MUSIC_ARTISTS, Filters.MUSIC_PLAYLISTS).flatMap {
                try { fetch(query, it, null).first.take(2) } catch (_: Exception) { emptyList() }
            }
            return (result.first.take(5) + collections + result.first.drop(5)).distinctBy { it.id } to result.second
        }
        return if (saved == null && category == "Songs" && result.first.isEmpty()) fetch(query, Filters.VIDEOS, null) else result
    }

    private fun fetch(query: String, filter: String, page: Page?): Pair<List<CatalogRecording>, String?> {
        val extractor = ServiceList.YouTube.getSearchExtractor(query, listOf(filter), "")
        val result = if (page == null) {
            extractor.fetchPage()
            extractor.initialPage
        } else extractor.getPage(page)
        val rows = result.items.mapNotNull { item ->
            val uri = Uri.parse(item.url)
            val (id, type) = when (item) {
                is StreamInfoItem -> uri.getQueryParameter("v") to "Song"
                is org.schabi.newpipe.extractor.playlist.PlaylistInfoItem -> uri.getQueryParameter("list") to if (filter == Filters.MUSIC_ALBUMS) "Album" else "Playlist"
                is org.schabi.newpipe.extractor.channel.ChannelInfoItem -> uri.lastPathSegment to "Artist"
                else -> return@mapNotNull null
            }
            if (id.isNullOrEmpty()) return@mapNotNull null
            CatalogRecording(id, item.name, (item as? StreamInfoItem)?.uploaderName.orEmpty(), type,
                item.thumbnails.lastOrNull()?.url, ((item as? StreamInfoItem)?.duration ?: 0L).coerceAtLeast(0) * 1000L)
        }.distinctBy { it.id }
        val next = if (result.hasNextPage()) UUID.randomUUID().toString().also {
            pages.put(it, Continuation(query, filter, requireNotNull(result.nextPage)))
        } else null
        return rows to next
    }
}
