package dev.rusonix.app

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PersonalExploreTest {
    @Test fun personalShelvesRequireExplicitPositiveSignInSignals() {
        fun response(first: Int, second: Int) = JSONObject("""{"responseContext":{"serviceTrackingParams":[
            {"params":[{"key":"logged_in","value":"$first"},{"key":"yt_li","value":"$second"}]}]}}""")
        assertTrue(ExploreFeed.authenticated(response(1, 1)))
        assertFalse(ExploreFeed.authenticated(response(0, 0)))
        assertFalse(ExploreFeed.authenticated(response(1, 0)))
        assertFalse(ExploreFeed.authenticated(JSONObject()))
        val web = JSONObject("""{"responseContext":{"mainAppWebResponseContext":{"loggedOut":false}}}""")
        assertTrue(ExploreFeed.authenticated(web))
        web.getJSONObject("responseContext").getJSONObject("mainAppWebResponseContext").put("loggedOut", true)
        assertFalse(ExploreFeed.authenticated(web))
    }

    private val song = """{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"AbCdEf_G123"},
        "flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Night drive"}]}}},
        {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Artist"}]}}}]}}"""

    @Test fun homeKeepsProviderMixesAndSongShelves() {
        val mix = """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"My mix"}]},
            "navigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"RDmix123"}}}}"""
        val shelf = """{"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{
            "title":{"runs":[{"text":"Picked for you"}]}}},"contents":[$song,$mix]}}"""
        val page = JSONObject("""{"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{
            "content":{"sectionListRenderer":{"contents":[$shelf]}}}}]}}}""")
        val rows = ExploreFeed.parse(page).shelves.getValue("Picked for you")
        assertEquals(listOf(DiscoveryKind.VIDEO, DiscoveryKind.PLAYLIST), rows.map { it.kind })
        assertEquals("AbCdEf_G123", rows.first().id)
        assertEquals("RDmix123", rows.last().id)
    }

    @Test fun additionalHomePagesExposeProviderContinuationAndSongs() {
        val root = JSONObject("""{"continuationContents":{"sectionListContinuation":{"continuations":[
            {"nextContinuationData":{"continuation":"page3"}}],"contents":[{"musicCarouselShelfRenderer":{
            "header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"Listen again"}]}}},
            "contents":[$song]}}]}}}""")
        val page = ExploreFeed.parse(root)
        assertEquals("page3", page.next)
        assertEquals("Night drive", page.shelves.getValue("Listen again").single().title)
    }

    @Test fun videoShelfIsExcludedEvenWhenItContainsAlbumTrackRows() {
        val root = JSONObject("""{"continuationContents":{"sectionListContinuation":{"contents":[{"musicCarouselShelfRenderer":{
            "header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"New music videos"}]}}},
            "contents":[$song]}}]}}}""")
        assertTrue(ExploreFeed.parse(root).shelves.isEmpty())
    }

    @Test fun mixQueueUsesPlayableVideoIdsInProviderOrder() {
        fun track(id: String) = """{"playlistPanelVideoRenderer":{"videoId":"$id","title":{"runs":[{"text":"Title"}]}}}"""
        val items = listOf("AbCdEf_G123", "bad", "12345678901").joinToString(",") { track(it) }
        val tab = """{"tabRenderer":{"content":{"musicQueueRenderer":{"content":{"playlistPanelRenderer":{"contents":[$items]}}}}}}"""
        val next = JSONObject("""{"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{
            "watchNextTabbedResultsRenderer":{"tabs":[$tab]}}}}}""")
        assertEquals(listOf("AbCdEf_G123", "12345678901"), ExploreFeed.mixTracks(next).map { it.id })
    }

    @Test fun sharingAcceptsSongLinksFromYouTubeMusic() {
        fun share(text: String) = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        assertEquals("AbCdEf_G123", sharedSongId(share("Song\nhttps://music.youtube.com/watch?v=AbCdEf_G123&list=LM")))
        assertNull(sharedSongId(share("https://example.com/watch?v=AbCdEf_G123")))
        assertNull(sharedSongId(share("https://music.youtube.com/playlist?list=LM")))
    }
}
