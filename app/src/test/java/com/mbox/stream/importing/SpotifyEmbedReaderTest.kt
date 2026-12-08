package com.mbox.stream.importing

import com.google.gson.Gson
import com.google.gson.JsonObject
import org.junit.Assert.*
import org.junit.Test
import java.io.InputStreamReader

class SpotifyEmbedReaderTest {

    private val gson = Gson()

    @Test
    fun testParseEmbedHtmlSample() {
        val stream = javaClass.classLoader?.getResourceAsStream("spotify_embed_sample.html")
            ?: throw IllegalStateException("spotify_embed_sample.html not found in test resources")
        val html = InputStreamReader(stream).readText()

        val result = SpotifyEmbedReader.parseEmbedHtml(html)

        assertEquals("Today's Top Hits", result.playlistName)
        assertEquals(50, result.totalCount)
        assertEquals(2, result.items.size)

        val item1 = result.items[0]
        assertEquals("Espresso", item1.title)
        assertEquals(listOf("Sabrina Carpenter"), item1.artists)
        assertEquals(175499L, item1.durationMs)
        assertEquals("https://open.spotify.com/track/242193218392183219", item1.sourceUrl)
    }

    @Test
    fun testFallbackWalkerDeepNestedJson() {
        val nestedJsonStr = """
            {
              "deep": {
                "nested": {
                  "layer": {
                    "playlistInfo": {
                      "title": "Deep Nested Playlist",
                      "total": 100,
                      "trackList": [
                        {
                          "title": "Nested Track",
                          "subtitle": "Artist One & Artist Two",
                          "duration": 210000,
                          "uri": "spotify:track:11223344"
                        }
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val root = gson.fromJson(nestedJsonStr, JsonObject::class.java)
        val result = SpotifyEmbedReader.parseEmbedJson(root)

        assertEquals("Deep Nested Playlist", result.playlistName)
        assertEquals(100, result.totalCount)
        assertEquals(1, result.items.size)

        val item = result.items[0]
        assertEquals("Nested Track", item.title)
        assertEquals(listOf("Artist One", "Artist Two"), item.artists)
        assertEquals(210000L, item.durationMs)
    }
}
