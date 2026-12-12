package com.mbox.stream.lyrics

data class LrcLine(
    val timeMs: Long,
    val text: String
)

object LrcParser {

    private val TIMESTAMP_REGEX = Regex("""\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?]""")
    private val METADATA_REGEX = Regex("""^\[(ar|ti|al|by|offset|length|re|ve):.*]""", RegexOption.IGNORE_CASE)

    fun parse(lrcText: String?): List<LrcLine> {
        if (lrcText.isNullOrBlank()) return emptyList()

        val lines = lrcText.lines()
        val result = mutableListOf<LrcLine>()

        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.isBlank()) continue
            if (METADATA_REGEX.containsMatchIn(trimmed)) continue

            val matches = TIMESTAMP_REGEX.findAll(trimmed).toList()
            if (matches.isEmpty()) continue

            val text = TIMESTAMP_REGEX.replace(trimmed, "").trim()
            val cleanText = text.ifBlank { "♪" }

            for (match in matches) {
                val min = match.groupValues[1].toLongOrNull() ?: 0L
                val sec = match.groupValues[2].toLongOrNull() ?: 0L
                val msStr = match.groupValues[3]

                val ms = when {
                    msStr.isEmpty() -> 0L
                    msStr.length == 1 -> (msStr.toLongOrNull() ?: 0L) * 100L
                    msStr.length == 2 -> (msStr.toLongOrNull() ?: 0L) * 10L
                    else -> (msStr.take(3).toLongOrNull() ?: 0L)
                }

                val totalMs = (min * 60L + sec) * 1000L + ms
                result.add(LrcLine(timeMs = totalMs, text = cleanText))
            }
        }

        return result.sortedBy { it.timeMs }
    }
}
