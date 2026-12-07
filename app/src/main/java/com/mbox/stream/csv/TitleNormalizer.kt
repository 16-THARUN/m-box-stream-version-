package com.mbox.stream.csv

import java.text.Normalizer

object TitleNormalizer {

    private val NOISE_PATTERNS = listOf(
        "official\\s*(music\\s*)?(video|audio|lyric(s)?\\s*video|visuali[sz]er)",
        "(lyric|lyrics)(\\s*video)?",
        "audio",
        "video",
        "hd|hq|4k|8k",
        "full\\s*(video|song|audio)",
        "music\\s*video",
        "mv",
        "m/v",
        "(\\d{4}\\s*)?remaster(ed)?(\\s*\\d{4})?(\\s*version)?",
        "explicit",
        "clean",
        "from\\s+.*",
        "original\\s*(motion\\s*picture\\s*)?soundtrack",
        "ost",
        "radio\\s*edit",
        "single\\s*version",
        "album\\s*version",
        "visual(i[sz]er)?",
        "color\\s*coded.*"
    )

    fun isNoise(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.startsWith("from ", ignoreCase = true)) return true
        return NOISE_PATTERNS.any { pattern ->
            Regex("^\\s*$pattern\\s*$", RegexOption.IGNORE_CASE).matches(trimmed)
        }
    }

    private val VERSION_TAG_MAP = linkedMapOf(
        "live" to Regex("\\blive\\b|\\bconcert\\b|\\bunplugged\\b", RegexOption.IGNORE_CASE),
        "remix" to Regex("\\bremix\\b|\\brmx\\b|\\bmix\\b(?!tape)|\\bedit\\b(?!ion)|\\bbootleg\\b|\\bflip\\b", RegexOption.IGNORE_CASE),
        "slowed" to Regex("\\bslowed\\b|\\breverb\\b", RegexOption.IGNORE_CASE),
        "sped_up" to Regex("\\bsped\\s*up\\b|\\bspeed\\s*up\\b|\\bnightcore\\b", RegexOption.IGNORE_CASE),
        "cover" to Regex("\\bcover\\b", RegexOption.IGNORE_CASE),
        "instrumental" to Regex("\\binstrumental\\b|\\bkaraoke\\b|\\bbacking\\s*track\\b", RegexOption.IGNORE_CASE),
        "acoustic" to Regex("\\bacoustic\\b", RegexOption.IGNORE_CASE),
        "lofi" to Regex("\\blo-?fi\\b", RegexOption.IGNORE_CASE),
        "8d" to Regex("\\b8d\\b", RegexOption.IGNORE_CASE),
        "extended" to Regex("\\bextended\\b", RegexOption.IGNORE_CASE)
    )

    private val BRACKETS_REGEX = Regex("[\\[({](.*?)[\\)\\]}]")
    private val FEAT_REGEX = Regex("\\s*[\\[(]?\\s*\\b(feat\\.?|ft\\.?|featuring|with)\\b[^\\])]*[\\])]?", RegexOption.IGNORE_CASE)
    private val TOPIC_REGEX = Regex("\\s*-\\s*topic\\s*$", RegexOption.IGNORE_CASE)
    private val VEVO_REGEX = Regex("vevo$", RegexOption.IGNORE_CASE)

    fun unidecode(text: String?): String {
        if (text.isNullOrBlank()) return ""
        var s = text
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            try {
                val transliterator = android.icu.text.Transliterator.getInstance("Any-Latin; Latin-ASCII")
                s = transliterator.transliterate(s)
            } catch (_: Throwable) {
            }
        }
        val normalized = Normalizer.normalize(s, Normalizer.Form.NFD)
        return normalized.replace(Regex("\\p{M}+"), "")
    }



    fun versionTag(title: String?): String {
        if (title.isNullOrBlank()) return ""
        val t = title.lowercase()
        val tags = mutableListOf<String>()
        for ((tag, regex) in VERSION_TAG_MAP) {
            if (regex.containsMatchIn(t)) {
                tags.add(tag)
            }
        }
        return tags.joinToString("+")
    }

    fun cleanTitle(title: String?, artists: String = ""): String {
        var t = unidecode(title ?: "")

        t = BRACKETS_REGEX.replace(t) { match ->
            val inner = match.groupValues[1].trim()
            if (isNoise(inner) || inner.lowercase().startsWith("from ") || Regex("^(feat\\.?|ft\\.?|featuring|with)\\b", RegexOption.IGNORE_CASE).containsMatchIn(inner)) {
                " "
            } else {
                " $inner "
            }
        }

        t = FEAT_REGEX.replace(t, " ")

        if (t.contains(" - ")) {
            val parts = t.split(" - ", limit = 2)
            if (parts.size == 2) {
                val left = parts[0]
                val right = parts[1]
                val arts = artists.split(Regex("[;,&]")).map { unidecode(it).lowercase().trim() }.filter { it.isNotBlank() }
                if (arts.isEmpty() || arts.any { a -> a.isNotBlank() && left.lowercase().contains(a) }) {
                    t = right
                }
            }
        }

        val parts = t.split(Regex("\\s+[-|]\\s+")).filter { !isNoise(it.trim()) }
        t = parts.joinToString(" ")
        t = t.lowercase()
        t = t.replace(Regex("[^a-z0-9 ]+"), " ")
        return t.replace(Regex("\\s+"), " ").trim()
    }

    fun cleanArtist(name: String?): String {
        var a = unidecode(name ?: "")
        a = TOPIC_REGEX.replace(a, "")
        a = VEVO_REGEX.replace(a.trim(), "")
        a = a.lowercase()
        a = a.replace(Regex("[^a-z0-9 ]+"), " ")
        return a.replace(Regex("\\s+"), " ").trim()
    }
}
