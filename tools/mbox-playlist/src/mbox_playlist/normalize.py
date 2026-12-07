"""Cleaning titles and artists so the same song compares equal, and spotting versions."""

from __future__ import annotations

import re

from unidecode import unidecode

# Words in brackets / after a dash that don't change which recording it is.
_NOISE = [
    r"official\s*(music\s*)?(video|audio|lyric(s)?\s*video|visuali[sz]er)",
    r"(lyric|lyrics)(\s*video)?", r"audio", r"video", r"hd|hq|4k|8k",
    r"full\s*(video|song|audio)", r"music\s*video", r"mv", r"m/v",
    r"(\d{4}\s*)?remaster(ed)?(\s*\d{4})?(\s*version)?", r"explicit", r"clean",
    r"from\s+[\"'“”]?[^)\]]*[\"'“”]?",          # (From "Leo")
    r"original\s*(motion\s*picture\s*)?soundtrack", r"ost",
    r"radio\s*edit", r"single\s*version", r"album\s*version",
    r"visual(i[sz]er)?", r"color\s*coded.*",
]
_NOISE_RE = re.compile(r"^\s*(?:" + "|".join(_NOISE) + r")\s*$", re.I)

# Words that DO make it a different version (kept apart from duplicates).
VERSION_TAGS = {
    "live": r"\blive\b|\bconcert\b|\bunplugged\b",
    "remix": r"\bremix\b|\brmx\b|\bmix\b(?!tape)|\bedit\b(?!ion)|\bbootleg\b|\bflip\b",
    "slowed": r"\bslowed\b|\breverb\b",
    "sped_up": r"\bsped\s*up\b|\bspeed\s*up\b|\bnightcore\b",
    "cover": r"\bcover\b",
    "instrumental": r"\binstrumental\b|\bkaraoke\b|\bbacking\s*track\b",
    "acoustic": r"\bacoustic\b",
    "lofi": r"\blo-?fi\b",
    "8d": r"\b8d\b",
    "extended": r"\bextended\b",
}

_BRACKETS = re.compile(r"[\(\[\{]([^\)\]\}]*)[\)\]\}]")
_FEAT = re.compile(r"\s*[\(\[]?\s*\b(feat\.?|ft\.?|featuring|with)\b[^\)\]]*[\)\]]?", re.I)
_TOPIC = re.compile(r"\s*-\s*topic\s*$", re.I)
_VEVO = re.compile(r"vevo$", re.I)


def version_tag(title: str) -> str:
    t = title.lower()
    tags = [name for name, rx in VERSION_TAGS.items() if re.search(rx, t)]
    # "remastered" is not a remix; "edition" is not an edit
    return "+".join(tags)


def clean_title(title: str, artists: str = "") -> str:
    """'Song (Official Video) [HD] ft. X' -> 'song'. Also drops a leading 'Artist - '."""
    t = unidecode(title or "")
    # drop bracketed noise but keep bracketed words that mark a version
    def repl(m: re.Match) -> str:
        inner = m.group(1).strip()
        if _NOISE_RE.match(inner) or re.match(r"^(feat\.?|ft\.?|featuring|with)\b", inner, re.I):
            return " "
        return " " + inner + " "
    t = _BRACKETS.sub(repl, t)
    t = _FEAT.sub(" ", t)
    # "Artist - Song" -> "Song" when the left side is one of the artists
    if " - " in t:
        left, right = t.split(" - ", 1)
        arts = [unidecode(a).lower().strip() for a in re.split(r"[;,&]", artists or "") if a.strip()]
        if not arts or any(a and a in left.lower() for a in arts):
            t = right
    # trailing "- Official Video" style noise
    parts = [p for p in re.split(r"\s+[-|]\s+", t) if not _NOISE_RE.match(p.strip())]
    t = " ".join(parts)
    t = t.lower()
    t = re.sub(r"[^a-z0-9 ]+", " ", t)
    return re.sub(r"\s+", " ", t).strip()


def clean_artist(name: str) -> str:
    a = unidecode(name or "")
    a = _TOPIC.sub("", a)
    a = _VEVO.sub("", a.strip())
    a = a.lower()
    a = re.sub(r"[^a-z0-9 ]+", " ", a)
    return re.sub(r"\s+", " ", a).strip()
