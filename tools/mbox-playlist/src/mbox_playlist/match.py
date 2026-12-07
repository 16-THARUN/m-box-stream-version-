"""Find a playable YouTube copy for every row that doesn't have one yet."""

from __future__ import annotations

import json
import sqlite3
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Callable, Iterable

from rapidfuzz import fuzz

from .model import Track, split_artists
from .normalize import clean_artist, clean_title, version_tag

AUTO = 0.80      # matched without asking
CHECK = 0.55     # 0.55–0.80: on the "Check these" list


@dataclass
class Candidate:
    videoId: str
    title: str
    artists: str
    durationMs: int | None
    official: bool       # official / Topic channel / YT Music "song"


Searcher = Callable[[str], list[Candidate]]


def score(track: Track, c: Candidate) -> float:
    """0..1. Title 40 %, artist 30 %, length 20 %, official channel 10 %. Version mismatch is penalised."""
    t = fuzz.token_set_ratio(clean_title(track.title, track.artists), clean_title(c.title, c.artists)) / 100
    want = [clean_artist(a) for a in split_artists(track.artists)] or [""]
    have = clean_artist(c.artists) + " " + clean_title(c.title)
    a = max(fuzz.partial_ratio(w, have) / 100 for w in want) if want[0] else 0.5
    if track.durationMs and c.durationMs:
        diff = abs(track.durationMs - c.durationMs) / 1000
        d = 1.0 if diff <= 3 else 0.6 if diff <= 8 else 0.2 if diff <= 20 else 0.0
    else:
        d = 0.5
    s = 0.4 * t + 0.3 * a + 0.2 * d + 0.1 * (1.0 if c.official else 0.0)
    if version_tag(track.title) != version_tag(c.title):   # asked for the original, got a remix (or vice versa)
        s -= 0.25
    return max(0.0, min(1.0, s))


class Cache:
    """Search results kept in SQLite so a re-run doesn't search again."""

    def __init__(self, path: str | Path):
        self.db = sqlite3.connect(str(path))
        self.db.execute("create table if not exists search(q text primary key, json text, at real)")

    def get(self, q: str) -> list[Candidate] | None:
        row = self.db.execute("select json from search where q=?", (q,)).fetchone()
        return [Candidate(**d) for d in json.loads(row[0])] if row else None

    def put(self, q: str, cands: list[Candidate]) -> None:
        self.db.execute("insert or replace into search values(?,?,?)",
                        (q, json.dumps([c.__dict__ for c in cands]), time.time()))
        self.db.commit()


def ytmusic_searcher(min_interval: float = 0.35) -> Searcher:
    """Real search through YouTube Music (songs first, then videos), about 3 per second."""
    from ytmusicapi import YTMusic
    yt = YTMusic()
    last = [0.0]

    def run(q: str) -> list[Candidate]:
        out: list[Candidate] = []
        for flt in ("songs", "videos"):
            wait = min_interval - (time.time() - last[0])
            if wait > 0:
                time.sleep(wait)
            last[0] = time.time()
            for r in yt.search(q, filter=flt, limit=5)[:5]:
                vid = r.get("videoId")
                if not vid:
                    continue
                arts = "; ".join(a.get("name", "") for a in r.get("artists") or [] if a)
                secs = r.get("duration_seconds")
                out.append(Candidate(vid, r.get("title", ""), arts, int(secs * 1000) if secs else None,
                                     official=(flt == "songs")))
            if out and flt == "songs":
                break
        return out
    return run


def match_all(tracks: Iterable[Track], search: Searcher, cache: Cache | None = None,
              progress: Callable[[int, int], None] | None = None) -> list[Track]:
    tracks = list(tracks)
    todo = [t for t in tracks if not t.videoId]
    for i, t in enumerate(todo, 1):
        q = f"{t.title} {t.main_artist}".strip()
        cands = cache.get(q) if cache else None
        if cands is None:
            try:
                cands = search(q)
            except Exception as e:  # network trouble: leave it for the next run
                cands = []
                t.matchStatus = f"error:{type(e).__name__}"
            if cache and cands:
                cache.put(q, cands)
        best, best_s = None, 0.0
        for c in cands[:5]:
            s = score(t, c)
            if s > best_s:
                best, best_s = c, s
        if best and best_s >= CHECK:
            t.videoId = best.videoId
            if not t.durationMs and best.durationMs:
                t.durationMs = best.durationMs
        t.matchScore = round(best_s, 3) if best else 0.0
        if not t.matchStatus.startswith("error"):
            t.matchStatus = "auto" if best_s >= AUTO else "check" if best_s >= CHECK else "notfound"
        if progress:
            progress(i, len(todo))
    return tracks
