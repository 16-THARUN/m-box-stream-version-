package com.mbox.source.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeMusicSourceTest {

    @Test
    fun testVideoIdFromUrl_MusicYoutubeCom() {
        val url = "https://music.youtube.com/watch?v=plqIksy6HEg"
        assertEquals("plqIksy6HEg", videoIdFromUrl(url))
    }

    @Test
    fun testVideoIdFromUrl_WwwYoutubeCom() {
        val url = "https://www.youtube.com/watch?v=plqIksy6HEg"
        assertEquals("plqIksy6HEg", videoIdFromUrl(url))
    }

    @Test
    fun testVideoIdFromUrl_YoutuBe() {
        val url = "https://youtu.be/plqIksy6HEg"
        assertEquals("plqIksy6HEg", videoIdFromUrl(url))
    }

    @Test
    fun testVideoIdFromUrl_UrlWithExtraParameters() {
        val url = "https://music.youtube.com/watch?v=plqIksy6HEg&list=RDAMVMplqIksy6HEg&index=3"
        assertEquals("plqIksy6HEg", videoIdFromUrl(url))
    }

    @Test
    fun testVideoIdFromUrl_PlainId() {
        val plainId = "plqIksy6HEg"
        assertEquals("plqIksy6HEg", videoIdFromUrl(plainId))
    }

    @Test
    fun testVideoIdFromUrl_InvalidUrl() {
        assertNull(videoIdFromUrl(""))
        assertNull(videoIdFromUrl("   "))
        assertNull(videoIdFromUrl("https://example.com/invalid"))
    }
}
