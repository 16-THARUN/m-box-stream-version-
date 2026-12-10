package com.mbox.stream.importing

import org.junit.Assert.*
import org.junit.Test
import java.io.InputStreamReader

class SongLinkFetcherTest {

    @Test
    fun testExtractVideoIdFromSavedHtmlPage() {
        val stream = javaClass.classLoader?.getResourceAsStream("songlink_page.html")
            ?: throw IllegalStateException("songlink_page.html not found in test resources")
        val html = InputStreamReader(stream).readText()

        val vid = SongLinkFetcher.extractVideoId(html)
        assertNotNull("Expected video ID extracted from songlink_page.html", vid)
        assertTrue("Expected 11-char video ID, got: $vid", vid!!.length == 11)
    }

    @Test
    fun testExtractVideoIdFromNextDataJson() {
        val jsonStr = """
            {
              "props": {
                "pageProps": {
                  "pageData": {
                    "linksByPlatform": {
                      "youtubeMusic": {
                        "url": "https://music.youtube.com/watch?v=dQw4w9WgXcQ"
                      },
                      "youtube": {
                        "url": "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
                      }
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val vid = SongLinkFetcher.extractVideoId(jsonStr)
        assertEquals("dQw4w9WgXcQ", vid)
    }

    @Test
    fun testExtractVideoIdFromEntitiesByUniqueId() {
        val jsonStr = """
            {
              "entitiesByUniqueId": {
                "YOUTUBE_VIDEO::L_jWHffIx5E": {
                  "id": "L_jWHffIx5E",
                  "type": "song"
                }
              }
            }
        """.trimIndent()

        val vid = SongLinkFetcher.extractVideoId(jsonStr)
        assertEquals("L_jWHffIx5E", vid)
    }

    @Test
    fun testExtractVideoIdFromRegexFallback() {
        val html = """
            <html>
            <body>
            <script>
            var link = "https:\/\/music.youtube.com\/watch?v=kffacxfA7G4";
            </script>
            </body>
            </html>
        """.trimIndent()

        val vid = SongLinkFetcher.extractVideoId(html)
        assertEquals("kffacxfA7G4", vid)
    }
}
