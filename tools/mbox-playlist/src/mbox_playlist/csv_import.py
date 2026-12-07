"""Read any playlist CSV (Exportify/Spotify, Google Takeout, Apple, hand-made) by guessing its columns."""

from __future__ import annotations

import csv
import io
import re
from pathlib import Path

from .model import Track, is_mbox_csv, read_mbox_csv

# Header names seen in common exports, lower-cased with spaces/underscores removed.
ALIASES = {
    "title": ["title", "trackname", "track", "name", "song", "songname", "songtitle", "videotitle"],
    "artists": ["artists", "artist", "artistname", "artistnames", "artistname(s)", "performer", "channel", "channeltitle", "uploader"],
    "album": ["album", "albumname", "release"],
    "duration": ["durationms", "duration(ms)", "trackduration(ms)", "duration", "length", "time", "durations", "lengthseconds"],
    "isrc": ["isrc"],
    "url": ["url", "link", "trackurl", "spotifyurl", "videourl", "uri", "trackuri", "spotifyuri"],
    "videoId": ["videoid", "youtubeid", "contentid", "id"],
}

_YT_ID = re.compile(r"(?:v=|youtu\.be/|/shorts/|/embed/|/v/)([A-Za-z0-9_-]{11})")
_YT_BARE = re.compile(r"^[A-Za-z0-9_-]{11}$")


def _key(h: str) -> str:
    return re.sub(r"[\s_\-]+", "", (h or "").strip().lower())


def detect_columns(header: list[str]) -> dict[str, int]:
    keys = [_key(h) for h in header]
    found: dict[str, int] = {}
    for field, names in ALIASES.items():
        for n in names:                       # alias order = preference
            if n in keys and keys.index(n) not in found.values():
                found[field] = keys.index(n)
                break
    return found


def parse_duration_ms(value: str, header_name: str = "") -> int | None:
    v = (value or "").strip()
    if not v:
        return None
    if re.fullmatch(r"\d+(:\d{1,2}){1,2}", v):          # 3:45 or 1:02:03
        parts = [int(p) for p in v.split(":")]
        s = 0
        for p in parts:
            s = s * 60 + p
        return s * 1000
    m = re.fullmatch(r"PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?", v, re.I)   # ISO 8601
    if m and any(m.groups()):
        h, mi, s = (float(x) if x else 0 for x in m.groups())
        return int((h * 3600 + mi * 60 + s) * 1000)
    try:
        n = float(v)
    except ValueError:
        return None
    h = _key(header_name)
    if "ms" in h or n > 20000:      # milliseconds
        return int(n)
    return int(n * 1000)            # seconds


def youtube_id(text: str) -> str:
    if not text:
        return ""
    m = _YT_ID.search(text)
    if m:
        return m.group(1)
    t = text.strip()
    return t if _YT_BARE.fullmatch(t) else ""


def _sniff(text: str) -> csv.Dialect:
    try:
        return csv.Sniffer().sniff(text[:4096], delimiters=",;\t|")
    except csv.Error:
        return csv.excel


def read_any_csv(path: str | Path) -> list[Track]:
    """Return tracks from any CSV. A CSV already in m-Box format is read as is."""
    path = Path(path)
    if is_mbox_csv(path):
        return read_mbox_csv(path)
    text = path.read_text(encoding="utf-8-sig", errors="replace")
    rows = list(csv.reader(io.StringIO(text), _sniff(text)))
    # Google Takeout playlists have a few info lines before the real header.
    # Pick the row among the first 15 that names the most known columns (ties: the first one).
    start, best = 0, -1
    for i, r in enumerate(rows[:15]):
        cols = detect_columns(r)
        n = len(cols) + (2 if ("videoId" in cols or "url" in cols) else 0)
        if ("title" in cols or "videoId" in cols or "url" in cols) and n > best:
            start, best = i, n
    header, body = rows[start], rows[start + 1:]
    cols = detect_columns(header)
    if not cols:
        raise ValueError(f"{path.name}: can't find a title, URL or video id column in {header!r}")

    def get(row, field):
        i = cols.get(field)
        return row[i].strip() if i is not None and i < len(row) else ""

    out: list[Track] = []
    for row in body:
        if not any(c.strip() for c in row):
            continue
        url = get(row, "url")
        vid = youtube_id(get(row, "videoId")) or youtube_id(url)
        title = get(row, "title")
        if not title and not vid:
            continue
        source_id = ""
        if "spotify" in url:
            m = re.search(r"track[:/]([A-Za-z0-9]{22})", url)
            source_id = m.group(1) if m else ""
        out.append(Track(
            position=len(out) + 1,
            title=title,
            artists="; ".join(a.strip() for a in re.split(r"\s*[;,]\s*", get(row, "artists")) if a.strip()),
            album=get(row, "album"),
            durationMs=parse_duration_ms(get(row, "duration"), header[cols["duration"]] if "duration" in cols else ""),
            isrc=get(row, "isrc").upper(),
            sourceUrl=url,
            sourceId=source_id or vid,
            videoId=vid,
            matchStatus="source" if vid else "",
            matchScore=1.0 if vid else None,
        ))
    return out
