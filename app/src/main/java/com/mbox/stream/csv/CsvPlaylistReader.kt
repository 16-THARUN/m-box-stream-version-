package com.mbox.stream.csv

import java.io.InputStream
import java.nio.charset.StandardCharsets

object CsvPlaylistReader {

    private val ALIASES = mapOf(
        "title" to listOf("title", "trackname", "track", "name", "song", "songname", "songtitle", "videotitle"),
        "artists" to listOf("artists", "artist", "artistname", "artistnames", "artistname(s)", "performer", "channel", "channeltitle", "uploader"),
        "album" to listOf("album", "albumname", "release"),
        "duration" to listOf("durationms", "duration(ms)", "trackduration(ms)", "duration", "length", "time", "durations", "lengthseconds"),
        "isrc" to listOf("isrc"),
        "url" to listOf("url", "link", "trackurl", "spotifyurl", "videourl", "uri", "trackuri", "spotifyuri"),
        "videoId" to listOf("videoid", "youtubeid", "contentid", "id")
    )

    private val YT_ID_REGEX = Regex("(?:v=|youtu\\.be/|/shorts/|/embed/|/v/)([A-Za-z0-9_-]{11})")
    private val YT_BARE_REGEX = Regex("^[A-Za-z0-9_-]{11}$")

    private fun key(header: String?): String {
        return (header ?: "").trim().lowercase().replace(Regex("[\\s_\\-]+"), "")
    }

    private fun detectColumns(header: List<String>): Map<String, Int> {
        val keys = header.map { key(it) }
        val found = mutableMapOf<String, Int>()
        for ((field, names) in ALIASES) {
            for (n in names) {
                val idx = keys.indexOf(n)
                if (idx != -1 && !found.values.contains(idx)) {
                    found[field] = idx
                    break
                }
            }
        }
        return found
    }

    fun youtubeId(text: String?): String {
        if (text.isNullOrBlank()) return ""
        val m = YT_ID_REGEX.find(text)
        if (m != null) return m.groupValues[1]
        val trimmed = text.trim()
        return if (YT_BARE_REGEX.matches(trimmed)) trimmed else ""
    }

    fun parseDurationMs(value: String?, headerName: String = ""): Long? {
        val v = value?.trim() ?: return null
        if (v.isBlank()) return null

        // 3:45 or 1:02:03
        if (Regex("^\\d+(:\\d{1,2}){1,2}$").matches(v)) {
            val parts = v.split(":").mapNotNull { it.toIntOrNull() }
            var totalSec = 0L
            for (p in parts) {
                totalSec = totalSec * 60 + p
            }
            return totalSec * 1000L
        }

        // ISO 8601 e.g. PT3M33S
        val isoMatch = Regex("^PT(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+(?:\\.\\d+)?)S)?$", RegexOption.IGNORE_CASE).find(v)
        if (isoMatch != null && isoMatch.groupValues.drop(1).any { it.isNotEmpty() }) {
            val h = isoMatch.groupValues[1].toFloatOrNull() ?: 0f
            val m = isoMatch.groupValues[2].toFloatOrNull() ?: 0f
            val s = isoMatch.groupValues[3].toFloatOrNull() ?: 0f
            return ((h * 3600 + m * 60 + s) * 1000).toLong()
        }

        val num = v.toDoubleOrNull() ?: return null
        val k = key(headerName)
        return if (k.contains("ms") || num > 20000) {
            num.toLong()
        } else {
            (num * 1000).toLong()
        }
    }

    fun splitArtists(artistsStr: String?): List<String> {
        if (artistsStr.isNullOrBlank()) return emptyList()
        val parts = artistsStr.split(Regex("\\s*(?:;|,|&|\\band\\b|\\bx\\b|\\bfeat\\.?|\\bft\\.?|\\bfeaturing\\b)\\s*", RegexOption.IGNORE_CASE))
        return parts.map { it.trim() }.filter { it.isNotBlank() }
    }

    fun read(inputStream: InputStream): List<ImportRow> {
        val bytes = inputStream.readBytes()
        val text = String(bytes, StandardCharsets.UTF_8).removePrefix("\uFEFF")

        val delimiter = sniffDelimiter(text)
        val rows = parseCsvRows(text, delimiter)
        if (rows.isEmpty()) return emptyList()

        // Check if exact mbox-playlist header
        val firstRow = rows[0].map { it.trim() }
        val mboxColumns = listOf(
            "position", "title", "artists", "album", "durationMs", "isrc",
            "sourceUrl", "sourceId", "videoId", "matchScore", "matchStatus",
            "dupGroup", "dupLayer", "dupScore", "keep", "versionTag"
        )
        val isMboxCsv = firstRow.take(mboxColumns.size) == mboxColumns

        if (isMboxCsv) {
            val out = mutableListOf<ImportRow>()
            for (rowIndex in 1 until rows.size) {
                val row = rows[rowIndex]
                if (row.all { it.isBlank() }) continue

                fun col(idx: Int): String = if (idx < row.size) row[idx].trim() else ""

                val pos = col(0).toIntOrNull() ?: (out.size + 1)
                val title = col(1)
                val artistsStr = col(2)
                val album = col(3)
                val durationMs = col(4).toLongOrNull()
                val isrc = col(5).uppercase()
                val sourceUrl = col(6)
                val sourceId = col(7)
                val videoId = col(8)
                val matchScore = col(9).toFloatOrNull()
                val matchStatus = col(10)
                val keepVal = col(14).lowercase() != "no"
                val versionTag = col(15)

                out.add(
                    ImportRow(
                        position = pos,
                        title = title,
                        artists = splitArtists(artistsStr),
                        album = album,
                        durationMs = durationMs,
                        isrc = isrc,
                        sourceUrl = sourceUrl,
                        videoId = videoId,
                        matchScore = matchScore,
                        matchStatus = matchStatus.ifBlank { if (videoId.isNotBlank()) "source" else "" },
                        keep = keepVal,
                        versionTag = versionTag.ifBlank { TitleNormalizer.versionTag(title) }
                    )
                )
            }
            return out
        }

        // Find header row among first 15 rows
        var startIdx = 0
        var bestScore = -1
        for (i in 0 until minOf(15, rows.size)) {
            val cols = detectColumns(rows[i])
            var score = cols.size
            if (cols.containsKey("videoId") || cols.containsKey("url")) score += 2
            if ((cols.containsKey("title") || cols.containsKey("videoId") || cols.containsKey("url")) && score > bestScore) {
                startIdx = i
                bestScore = score
            }
        }

        val header = rows[startIdx]
        val cols = detectColumns(header)
        if (cols.isEmpty()) {
            return emptyList()
        }

        fun get(row: List<String>, field: String): String {
            val idx = cols[field] ?: return ""
            return if (idx < row.size) row[idx].trim() else ""
        }

        val out = mutableListOf<ImportRow>()
        for (rowIndex in startIdx + 1 until rows.size) {
            val row = rows[rowIndex]
            if (row.all { it.isBlank() }) continue

            val url = get(row, "url")
            val vidCol = get(row, "videoId")
            val vid = youtubeId(vidCol).ifBlank { youtubeId(url) }
            val title = get(row, "title")

            if (title.isBlank() && vid.isBlank()) continue

            val durationHeader = if (cols.containsKey("duration")) header[cols["duration"]!!] else ""
            val dur = parseDurationMs(get(row, "duration"), durationHeader)

            out.add(
                ImportRow(
                    position = out.size + 1,
                    title = title,
                    artists = splitArtists(get(row, "artists")),
                    album = get(row, "album"),
                    durationMs = dur,
                    isrc = get(row, "isrc").uppercase(),
                    sourceUrl = url,
                    videoId = vid,
                    matchStatus = if (vid.isNotBlank()) "source" else "",
                    matchScore = if (vid.isNotBlank()) 1.0f else null,
                    keep = true,
                    versionTag = TitleNormalizer.versionTag(title)
                )
            )
        }

        return out
    }

    private fun sniffDelimiter(sample: String): Char {
        val sampleChunk = sample.take(4096)
        val commas = sampleChunk.count { it == ',' }
        val semicolons = sampleChunk.count { it == ';' }
        val tabs = sampleChunk.count { it == '\t' }
        val pipes = sampleChunk.count { it == '|' }

        return when {
            semicolons > commas && semicolons >= tabs && semicolons >= pipes -> ';'
            tabs > commas && tabs >= semicolons && tabs >= pipes -> '\t'
            pipes > commas && pipes >= semicolons && pipes >= tabs -> '|'
            else -> ','
        }
    }

    private fun parseCsvRows(text: String, delimiter: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val currentField = StringBuilder()

        var inQuotes = false
        var i = 0
        val len = text.length

        while (i < len) {
            val c = text[i]

            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < len && text[i + 1] == '"') {
                        currentField.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    currentField.append(c)
                }
            } else {
                when {
                    c == '"' -> inQuotes = true
                    c == delimiter -> {
                        currentRow.add(currentField.toString())
                        currentField.setLength(0)
                    }
                    c == '\r' -> {}
                    c == '\n' -> {
                        currentRow.add(currentField.toString())
                        currentField.setLength(0)
                        rows.add(currentRow.toList())
                        currentRow.clear()
                    }
                    else -> currentField.append(c)
                }
            }
            i++
        }

        if (currentField.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(currentField.toString())
            rows.add(currentRow.toList())
        }

        return rows
    }
}
