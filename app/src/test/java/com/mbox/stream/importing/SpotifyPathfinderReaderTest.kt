package com.mbox.stream.importing

import com.google.gson.Gson
import com.google.gson.JsonObject
import org.junit.Assert.*
import org.junit.Test
import java.io.InputStreamReader

class SpotifyPathfinderReaderTest {

    private val gson = Gson()

    @Test
    fun testParsePathfinderPageSample() {
        val stream = javaClass.classLoader?.getResourceAsStream("pathfinder_playlist_page.json")
            ?: throw IllegalStateException("pathfinder_playlist_page.json not found in test resources")
        val jsonStr = InputStreamReader(stream).readText()
        val root = gson.fromJson(jsonStr, JsonObject::class.java)

        val result = SpotifyPathfinderReader.parsePathfinderPage(root, 0)

        assertEquals("Big Test Playlist", result.playlistName)
        assertEquals(1067, result.totalCount)
        assertEquals(1, result.items.size)

        val item1 = result.items[0]
        assertEquals("Shape of You", item1.title)
        assertEquals(listOf("Ed Sheeran"), item1.artists)
        assertEquals("÷ (Deluxe)", item1.album)
        assertEquals(233712L, item1.durationMs)
        assertEquals("https://open.spotify.com/track/7qiZ235A20Owh9eJ2264C3", item1.sourceUrl)
        assertEquals("7qiZ235A20Owh9eJ2264C3", item1.spotifyTrackId)
    }
}
