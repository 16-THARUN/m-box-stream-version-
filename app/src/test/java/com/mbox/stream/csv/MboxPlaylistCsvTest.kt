package com.mbox.stream.csv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

class MboxPlaylistCsvTest {

    @Test
    fun testQuotedCommaInTitle() {
        val csv = """
            position,title,artists,album,durationMs,videoId
            1,"Love, Peace and Harmony",Artist One,Album One,180000,dQw4w9WgXcQ
        """.trimIndent()

        val result = MboxPlaylistCsv.parse(ByteArrayInputStream(csv.toByteArray(StandardCharsets.UTF_8)))
        assertEquals(1, result.validItems.size)
        assertEquals("Love, Peace and Harmony", result.validItems[0].title)
        assertEquals("dQw4w9WgXcQ", result.validItems[0].videoId)
    }

    @Test
    fun testHindiTitleUtf8() {
        val csv = """
            position,title,artists,album,durationMs,videoId
            1,तेरे बिना,A. R. Rahman,Guru,320000,L_LUpnjgPso
        """.trimIndent()

        val result = MboxPlaylistCsv.parse(ByteArrayInputStream(csv.toByteArray(StandardCharsets.UTF_8)))
        assertEquals(1, result.validItems.size)
        assertEquals("तेरे बिना", result.validItems[0].title)
        assertEquals("L_LUpnjgPso", result.validItems[0].videoId)
    }

    @Test
    fun testBomHeader() {
        val bomCsv = "\uFEFFposition,title,artists,album,durationMs,videoId\n1,Song Title,Artist,Album,200000,abc123XYZ00"
        val result = MboxPlaylistCsv.parse(ByteArrayInputStream(bomCsv.toByteArray(StandardCharsets.UTF_8)))
        assertEquals(1, result.validItems.size)
        assertEquals("Song Title", result.validItems[0].title)
        assertEquals("abc123XYZ00", result.validItems[0].videoId)
    }

    @Test
    fun testEmptyDurationMs() {
        val csv = """
            position,title,artists,album,durationMs,videoId
            1,Song Without Duration,Artist,Album,,abc123XYZ11
        """.trimIndent()

        val result = MboxPlaylistCsv.parse(ByteArrayInputStream(csv.toByteArray(StandardCharsets.UTF_8)))
        assertEquals(1, result.validItems.size)
        assertEquals(0L, result.validItems[0].durationMs)
    }

    @Test
    fun testRowWithNoVideoId() {
        val csv = """
            position,title,artists,album,durationMs,videoId
            1,Found Song,Artist,Album,180000,dQw4w9WgXcQ
            2,Missing Song,Artist,Album,200000,notfound
            3,Empty Id Song,Artist,Album,210000,
        """.trimIndent()

        val result = MboxPlaylistCsv.parse(ByteArrayInputStream(csv.toByteArray(StandardCharsets.UTF_8)))
        assertEquals(1, result.validItems.size)
        assertEquals(2, result.skippedNoIdCount)
        assertEquals("Found Song", result.validItems[0].title)
    }

    @Test
    fun testKeepNoDuplicates() {
        val csv = """
            position,title,artists,album,durationMs,videoId,keep
            1,Song One,Artist,Album,180000,dQw4w9WgXcQ,yes
            2,Song One Dup,Artist,Album,180000,dQw4w9WgXcQ,no
        """.trimIndent()

        val resultUnfiltered = MboxPlaylistCsv.parse(ByteArrayInputStream(csv.toByteArray(StandardCharsets.UTF_8)), skipDuplicates = false)
        assertEquals(2, resultUnfiltered.validItems.size)
        assertEquals(1, resultUnfiltered.duplicateCount)
        assertTrue(resultUnfiltered.hasKeepColumn)

        val resultFiltered = MboxPlaylistCsv.parse(ByteArrayInputStream(csv.toByteArray(StandardCharsets.UTF_8)), skipDuplicates = true)
        assertEquals(1, resultFiltered.validItems.size)
        assertEquals(1, resultFiltered.duplicateCount)
        assertEquals("Song One", resultFiltered.validItems[0].title)
    }
}
