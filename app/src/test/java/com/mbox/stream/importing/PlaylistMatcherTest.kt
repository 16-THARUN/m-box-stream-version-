package com.mbox.stream.importing

import org.junit.Assert.*
import org.junit.Test

class PlaylistMatcherTest {

    @Test
    fun testBlindingLightsScore() {
        val score = PlaylistMatcher.calculateScore(
            trackTitle = "Blinding Lights",
            trackArtist = "The Weeknd",
            trackDurationMs = 200040L,
            trackVersionTag = "",
            candidateTitle = "Blinding Lights",
            candidateArtist = "The Weeknd",
            candidateDurationMs = 200000L,
            candidateVersionTag = "",
            isOfficial = true
        )
        assertTrue("Expected score >= 0.80, got $score", score >= 0.80f)
    }

    @Test
    fun testKesariyaScore() {
        val score = PlaylistMatcher.calculateScore(
            trackTitle = "Kesariya (From \"Brahmastra\")",
            trackArtist = "Pritam, Arijit Singh, Amitabh Bhattacharya",
            trackDurationMs = 268000L,
            trackVersionTag = "",
            candidateTitle = "Kesariya",
            candidateArtist = "Pritam & Arijit Singh",
            candidateDurationMs = 268000L,
            candidateVersionTag = "",
            isOfficial = true
        )
        assertTrue("Expected score >= 0.80, got $score", score >= 0.80f)
    }

    @Test
    fun testOrdinaryPersonScore() {
        val score = PlaylistMatcher.calculateScore(
            trackTitle = "Ordinary Person (From \"Leo\")",
            trackArtist = "Anirudh Ravichander, Nikhita Gandhi",
            trackDurationMs = 180000L,
            trackVersionTag = "",
            candidateTitle = "Ordinary Person (From \"Leo\")",
            candidateArtist = "Anirudh Ravichander",
            candidateDurationMs = 180000L,
            candidateVersionTag = "",
            isOfficial = true
        )
        assertTrue("Expected score >= 0.80, got $score", score >= 0.80f)
    }

    @Test
    fun testBlindingLightsRemixPenalized() {
        val score = PlaylistMatcher.calculateScore(
            trackTitle = "Blinding Lights",
            trackArtist = "The Weeknd",
            trackDurationMs = 200040L,
            trackVersionTag = "",
            candidateTitle = "Blinding Lights (Remix)",
            candidateArtist = "The Weeknd",
            candidateDurationMs = 200000L,
            candidateVersionTag = "remix",
            isOfficial = true
        )
        assertTrue("Expected score < 0.80 for remix, got $score", score < 0.80f)
    }

    @Test
    fun testBuildQueryThemeMusicNotArtistOnly() {
        val q = PlaylistMatcher.buildQuery("Theme Music", "Yuvan Shankar Raja", "Mankatha")
        assertFalse("Query should not equal artist name alone", q.lowercase() == "yuvan shankar raja")
        assertTrue("Query should contain title", q.lowercase().contains("theme music"))
    }

    @Test
    fun testBuildQueryBgmWithAlbumAndArtist() {
        val q = PlaylistMatcher.buildQuery("BGM", "Sean Roldan", "X")
        assertEquals("BGM X Sean Roldan", q)
    }
}
