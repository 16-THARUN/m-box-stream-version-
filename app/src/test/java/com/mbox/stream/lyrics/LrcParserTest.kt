package com.mbox.stream.lyrics

import org.junit.Assert.*
import org.junit.Test

class LrcParserTest {

    @Test
    fun testParseLrcMultiTagMetadataAndFormats() {
        val lrc = """
            [ar:Anirudh Ravichander]
            [ti:Uyirey]
            [al:Master]
            [00:10.00][01:20.00]Multi-tag line
            [01:02.3]One digit ms
            [01:02.34]Two digit ms
            [01:02.345]Three digit ms
            [02:00.00]
        """.trimIndent()

        val parsed = LrcParser.parse(lrc)
        assertFalse(parsed.isEmpty())

        // Metadata skipped
        assertFalse(parsed.any { it.text.contains("Anirudh") })

        // Multi-tag line -> 2 entries
        val multi = parsed.filter { it.text == "Multi-tag line" }
        assertEquals(2, multi.size)
        assertEquals(10000L, multi[0].timeMs)
        assertEquals(80000L, multi[1].timeMs)

        // Time formats
        val oneDigit = parsed.find { it.text == "One digit ms" }
        assertEquals(62300L, oneDigit?.timeMs)

        val twoDigit = parsed.find { it.text == "Two digit ms" }
        assertEquals(62340L, twoDigit?.timeMs)

        val threeDigit = parsed.find { it.text == "Three digit ms" }
        assertEquals(62345L, threeDigit?.timeMs)

        // Empty line -> ♪
        val emptyLine = parsed.find { it.timeMs == 120000L }
        assertNotNull(emptyLine)
        assertEquals("♪", emptyLine?.text)
    }
}
