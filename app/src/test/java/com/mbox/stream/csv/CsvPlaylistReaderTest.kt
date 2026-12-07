package com.mbox.stream.csv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

class CsvPlaylistReaderTest {

    @Test
    fun testExportifyStyleHeader() {
        val csv = """
            Track URI,Track Name,Artist Name(s),Album Name,Duration (ms),ISRC
            spotify:track:4cOdK2wGLETKBW3PvgPWqT,Never Gonna Give You Up,Rick Astley,Whenever,213573,gbarl9300135
            spotify:track:0VjIjW4GlUZAMYd2vXMi3b,Blinding Lights,The Weeknd,After Hours,200040,USUG11904206
        """.trimIndent()

        val rows = CsvPlaylistReader.read(ByteArrayInputStream(csv.toByteArray(StandardCharsets.UTF_8)))
        assertEquals(2, rows.size)
        assertEquals("Never Gonna Give You Up", rows[0].title)
        assertEquals(listOf("Rick Astley"), rows[0].artists)
        assertEquals(213573L, rows[0].durationMs)
        assertEquals("GBARL9300135", rows[0].isrc)
        assertEquals("", rows[0].videoId)
    }

    @Test
    fun testTakeoutWithInfoLines() {
        val csv = """
            Playlist Id,PLabc
            Title,My list
            
            Video Id,Playlist Video Creation Timestamp
            dQw4w9WgXcQ,2024-01-01T00:00:00+00:00
            9bZkp7q19f0,2024-01-02T00:00:00+00:00
        """.trimIndent()

        val rows = CsvPlaylistReader.read(ByteArrayInputStream(csv.toByteArray(StandardCharsets.UTF_8)))
        assertEquals(2, rows.size)
        assertEquals("dQw4w9WgXcQ", rows[0].videoId)
        assertEquals("9bZkp7q19f0", rows[1].videoId)
        assertEquals("source", rows[0].matchStatus)
    }

    @Test
    fun testSemicolonCsvWithMmSsAndYoutuBeLinks() {
        val csv = "Song;Artist;Length;Link\nKesariya;Arijit Singh;4:28;https://youtu.be/BddP6PYo2gs"

        val rows = CsvPlaylistReader.read(ByteArrayInputStream(csv.toByteArray(StandardCharsets.UTF_8)))
        assertEquals(1, rows.size)
        assertEquals("Kesariya", rows[0].title)
        assertEquals(268000L, rows[0].durationMs)
        assertEquals("BddP6PYo2gs", rows[0].videoId)
    }

    @Test
    fun testQuotedCommaInTitle() {
        val csv = """
            position,title,artists,album,durationMs,videoId
            1,"Love, Peace and Harmony",Artist One,Album One,180000,dQw4w9WgXcQ
        """.trimIndent()

        val rows = CsvPlaylistReader.read(ByteArrayInputStream(csv.toByteArray(StandardCharsets.UTF_8)))
        assertEquals(1, rows.size)
        assertEquals("Love, Peace and Harmony", rows[0].title)
        assertEquals("dQw4w9WgXcQ", rows[0].videoId)
    }

    @Test
    fun testHindiTitleUtf8AndBom() {
        val bomCsv = "\uFEFFposition,title,artists,album,durationMs,videoId\n1,तेरे बिना,A. R. Rahman,Guru,320000,L_LUpnjgPso"

        val rows = CsvPlaylistReader.read(ByteArrayInputStream(bomCsv.toByteArray(StandardCharsets.UTF_8)))
        assertEquals(1, rows.size)
        assertEquals("तेरे बिना", rows[0].title)
        assertEquals("L_LUpnjgPso", rows[0].videoId)
    }

    @Test
    fun testMboxCsvWithKeepNo() {
        val csv = """
            position,title,artists,album,durationMs,isrc,sourceUrl,sourceId,videoId,matchScore,matchStatus,dupGroup,dupLayer,dupScore,keep,versionTag
            1,Song One,Artist,Album,180000,,,,,dQw4w9WgXcQ,1.0,source,,,yes,
            2,Song One Dup,Artist,Album,180000,,,,,dQw4w9WgXcQ,1.0,source,,,no,
        """.trimIndent()

        val rows = CsvPlaylistReader.read(ByteArrayInputStream(csv.toByteArray(StandardCharsets.UTF_8)))
        assertEquals(2, rows.size)
        assertTrue(rows[0].keep)
        assertFalse(rows[1].keep)
    }

    @Test
    fun testCleanTitleCases() {
        assertEquals("ordinary person", TitleNormalizer.cleanTitle("Ordinary Person (From \"Leo\")", "The Weeknd"))
        assertEquals("blinding lights", TitleNormalizer.cleanTitle("Blinding Lights (Official Video)", "The Weeknd"))
        assertEquals("blinding lights", TitleNormalizer.cleanTitle("The Weeknd - Blinding Lights [HD]", "The Weeknd"))
        assertEquals("tum hi ho", TitleNormalizer.cleanTitle("Tum Hi Ho - From Aashiqui 2", "Arijit Singh"))
        assertEquals("song", TitleNormalizer.cleanTitle("Song feat. Someone (Lyrics)", "Artist"))
        assertEquals("hey jude", TitleNormalizer.cleanTitle("Hey Jude (Remastered 2015)", "The Beatles"))
        assertEquals("cafe del mar", TitleNormalizer.cleanTitle("Café del Mar", "Artist"))
    }
}
