package com.mbox.stream.csv

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

data class MboxCsvItem(
    val position: Int = 0,
    val title: String = "",
    val artists: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val isrc: String = "",
    val sourceUrl: String = "",
    val sourceId: String = "",
    val videoId: String = "",
    val matchScore: Float = 0f,
    val matchStatus: String = "",
    val dupGroup: String = "",
    val dupLayer: String = "",
    val dupScore: Float = 0f,
    val keep: String = "",
    val versionTag: String = ""
)

data class MboxCsvParseResult(
    val totalRows: Int,
    val validItems: List<MboxCsvItem>,
    val duplicateCount: Int,
    val skippedNoIdCount: Int,
    val hasKeepColumn: Boolean
)

object MboxPlaylistCsv {

    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")

    fun parse(inputStream: InputStream, skipDuplicates: Boolean = false): MboxCsvParseResult {
        val records = readRfc4180Records(inputStream)
        if (records.isEmpty()) {
            return MboxCsvParseResult(0, emptyList(), 0, 0, false)
        }

        // Header row
        val rawHeader = records[0]
        val headerMap = mutableMapOf<String, Int>()
        for (i in rawHeader.indices) {
            var colName = rawHeader[i].trim()
            if (i == 0 && colName.startsWith("\uFEFF")) {
                colName = colName.removePrefix("\uFEFF").trim()
            }
            headerMap[colName.lowercase()] = i
        }

        val hasKeepColumn = headerMap.containsKey("keep")

        val validItems = mutableListOf<MboxCsvItem>()
        var totalDataRows = 0
        var duplicateCount = 0
        var skippedNoIdCount = 0

        fun getCol(record: List<String>, name: String): String {
            val idx = headerMap[name.lowercase()] ?: return ""
            return if (idx < record.size) record[idx].trim() else ""
        }

        for (rowIndex in 1 until records.size) {
            val record = records[rowIndex]
            if (record.isEmpty() || (record.size == 1 && record[0].isBlank())) {
                continue
            }
            totalDataRows++

            val keepVal = getCol(record, "keep").lowercase()
            val isDuplicate = (keepVal == "no")
            if (isDuplicate) {
                duplicateCount++
                if (skipDuplicates) {
                    continue
                }
            }

            val videoId = getCol(record, "videoid")
            if (!VIDEO_ID_REGEX.matches(videoId)) {
                skippedNoIdCount++
                continue
            }

            val pos = getCol(record, "position").toIntOrNull() ?: totalDataRows
            val title = getCol(record, "title")
            val artists = getCol(record, "artists")
            val album = getCol(record, "album")
            val durationMs = getCol(record, "durationms").toLongOrNull() ?: 0L
            val isrc = getCol(record, "isrc")
            val sourceUrl = getCol(record, "sourceurl")
            val sourceId = getCol(record, "sourceid")
            val matchScore = getCol(record, "matchscore").toFloatOrNull() ?: 0f
            val matchStatus = getCol(record, "matchstatus")
            val dupGroup = getCol(record, "dupgroup")
            val dupLayer = getCol(record, "duplayer")
            val dupScore = getCol(record, "dupscore").toFloatOrNull() ?: 0f
            val versionTag = getCol(record, "versiontag")

            val item = MboxCsvItem(
                position = pos,
                title = title,
                artists = artists,
                album = album,
                durationMs = durationMs,
                isrc = isrc,
                sourceUrl = sourceUrl,
                sourceId = sourceId,
                videoId = videoId,
                matchScore = matchScore,
                matchStatus = matchStatus,
                dupGroup = dupGroup,
                dupLayer = dupLayer,
                dupScore = dupScore,
                keep = getCol(record, "keep"),
                versionTag = versionTag
            )
            validItems.add(item)
        }

        return MboxCsvParseResult(
            totalRows = totalDataRows,
            validItems = validItems,
            duplicateCount = duplicateCount,
            skippedNoIdCount = skippedNoIdCount,
            hasKeepColumn = hasKeepColumn
        )
    }

    private fun readRfc4180Records(inputStream: InputStream): List<List<String>> {
        val reader = BufferedReader(InputStreamReader(inputStream, StandardCharsets.UTF_8))
        val records = mutableListOf<List<String>>()
        val currentRecord = mutableListOf<String>()
        val currentField = StringBuilder()

        var inQuotes = false

        while (true) {
            val ch = reader.read()
            if (ch == -1) {
                if (currentField.isNotEmpty() || currentRecord.isNotEmpty()) {
                    currentRecord.add(currentField.toString())
                    records.add(currentRecord.toList())
                }
                break
            }

            val c = ch.toChar()

            if (inQuotes) {
                if (c == '"') {
                    reader.mark(1)
                    val nextCh = reader.read()
                    if (nextCh != -1 && nextCh.toChar() == '"') {
                        currentField.append('"')
                    } else {
                        inQuotes = false
                        if (nextCh != -1) {
                            reader.reset()
                        }
                    }
                } else {
                    currentField.append(c)
                }
            } else {
                when (c) {
                    '"' -> {
                        inQuotes = true
                    }
                    ',' -> {
                        currentRecord.add(currentField.toString())
                        currentField.setLength(0)
                    }
                    '\r' -> {
                        // ignore \r, handled on \n
                    }
                    '\n' -> {
                        currentRecord.add(currentField.toString())
                        currentField.setLength(0)
                        records.add(currentRecord.toList())
                        currentRecord.clear()
                    }
                    else -> {
                        currentField.append(c)
                    }
                }
            }
        }

        return records
    }
}
