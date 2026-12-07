"""Find duplicates in four layers. Each layer only looks at what the one before couldn't decide.

L1 exact     same videoId, ISRC or source URL
L2 text      cleaned title + artist, rapidfuzz token-set >= 90, length within 3 s
L3 AI        multilingual sentence embeddings of "title — artist", cosine >= 0.88, length within 5 s
L4 audio     Chromaprint fingerprints of 30 s (optional, slow), for L3 "maybe" pairs

Versions (live, remix, slowed, cover, ...) never merge with the original; they're only tagged.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Callable, Sequence

from rapidfuzz import fuzz

from .model import Track, split_artists
from .normalize import clean_artist, clean_title, version_tag

L2_MIN, L2_SEC = 90, 3.0
L3_MIN, L3_MAYBE, L3_SEC = 0.88, 0.80, 5.0
L4_MIN = 0.85

Embedder = Callable[[list[str]], "Sequence[Sequence[float]]"]
Fingerprinter = Callable[[Track], "list[int] | None"]


@dataclass
class Group:
    id: str
    members: list[int]                       # indexes into the track list
    layer: dict[int, str] = field(default_factory=dict)
    score: dict[int, float] = field(default_factory=dict)
    keep: int = -1


class _UF:
    def __init__(self, n):
        self.p = list(range(n))

    def find(self, a):
        while self.p[a] != a:
            self.p[a] = self.p[self.p[a]]
            a = self.p[a]
        return a

    def union(self, a, b):
        a, b = self.find(a), self.find(b)
        if a != b:
            self.p[max(a, b)] = min(a, b)
        return a != b


def _len_ok(a: Track, b: Track, sec: float) -> bool:
    if a.durationMs is None or b.durationMs is None:
        return True
    return abs(a.durationMs - b.durationMs) / 1000 <= sec


def _artist_ok(a: Track, b: Track) -> bool:
    aa = [clean_artist(x) for x in split_artists(a.artists)]
    bb = [clean_artist(x) for x in split_artists(b.artists)]
    if not aa or not bb:
        return True
    return any(fuzz.ratio(x, y) >= 80 or (x and y and (x in y or y in x)) for x in aa for y in bb)


def _cos(u, v) -> float:
    num = sum(x * y for x, y in zip(u, v))
    du = sum(x * x for x in u) ** 0.5
    dv = sum(y * y for y in v) ** 0.5
    return num / (du * dv) if du and dv else 0.0


def default_embedder() -> Embedder | None:
    """sentence-transformers multilingual MiniLM, if installed (pip install 'mbox-playlist[ai]')."""
    try:
        from sentence_transformers import SentenceTransformer
    except ImportError:
        return None
    model = SentenceTransformer("paraphrase-multilingual-MiniLM-L12-v2")
    return lambda texts: model.encode(texts, normalize_embeddings=True, show_progress_bar=False).tolist()


def find_duplicates(tracks: list[Track], embed: Embedder | None = None,
                    fingerprint: Fingerprinter | None = None,
                    log: Callable[[str], None] = lambda s: None) -> list[Group]:
    n = len(tracks)
    uf = _UF(n)
    why: dict[tuple[int, int], tuple[str, float]] = {}
    tags = [version_tag(t.title) for t in tracks]
    for t, tag in zip(tracks, tags):
        t.versionTag = tag
    titles = [clean_title(t.title, t.artists) for t in tracks]

    def link(i, j, layer, s):
        if tags[i] != tags[j]:          # a remix is never a duplicate of the original
            return
        if uf.union(i, j):
            why[(min(i, j), max(i, j))] = (layer, s)

    # L1 exact
    for key in ("videoId", "isrc", "sourceUrl"):
        seen: dict[str, int] = {}
        for i, t in enumerate(tracks):
            v = getattr(t, key)
            if v:
                if v in seen:
                    link(seen[v], i, "L1", 1.0)
                else:
                    seen[v] = i
    log(f"L1 exact: {sum(1 for v in why.values() if v[0] == 'L1')} links")

    # L2 cleaned text + length (compare within a first-letter-free block: all pairs, fine for < 5k songs)
    l2 = 0
    for i in range(n):
        for j in range(i + 1, n):
            if uf.find(i) == uf.find(j) or not titles[i] or not titles[j]:
                continue
            s = fuzz.token_set_ratio(titles[i], titles[j])
            if s >= L2_MIN and _len_ok(tracks[i], tracks[j], L2_SEC) and _artist_ok(tracks[i], tracks[j]):
                # token-set alone says "love" == "love me do"; the plain ratio stops that
                if fuzz.ratio(titles[i], titles[j]) >= 60:
                    link(i, j, "L2", s / 100)
                    l2 += 1
    log(f"L2 text: {l2} links")

    # L3 AI text match
    maybe: list[tuple[int, int, float]] = []
    if embed is not None and n > 1:
        texts = [f"{t.title} — {t.artists}" for t in tracks]
        vecs = embed(texts)
        l3 = 0
        for i in range(n):
            for j in range(i + 1, n):
                if uf.find(i) == uf.find(j):
                    continue
                c = _cos(vecs[i], vecs[j])
                if c >= L3_MIN and _len_ok(tracks[i], tracks[j], L3_SEC):
                    link(i, j, "L3", c)
                    l3 += 1
                elif c >= L3_MAYBE and _len_ok(tracks[i], tracks[j], L3_SEC):
                    maybe.append((i, j, c))
        log(f"L3 AI: {l3} links, {len(maybe)} maybe")
    else:
        log("L3 AI: skipped (install 'mbox-playlist[ai]' to turn it on)")

    # L4 audio fingerprint for the maybes
    if fingerprint is not None and maybe:
        fps: dict[int, list[int] | None] = {}
        l4 = 0
        for i, j, _c in maybe:
            for k in (i, j):
                if k not in fps:
                    fps[k] = fingerprint(tracks[k])
            if fps[i] and fps[j]:
                s = fingerprint_similarity(fps[i], fps[j])
                if s >= L4_MIN:
                    link(i, j, "L4", s)
                    l4 += 1
        log(f"L4 audio: {l4} links")

    # build groups
    by_root: dict[int, list[int]] = {}
    for i in range(n):
        by_root.setdefault(uf.find(i), []).append(i)
    groups: list[Group] = []
    for members in sorted((m for m in by_root.values() if len(m) > 1), key=lambda m: m[0]):
        g = Group(id=f"G{len(groups) + 1}", members=members)
        for (a, b), (layer, s) in why.items():
            if a in members:
                for k in (a, b):
                    if k not in g.layer or _rank(layer) > _rank(g.layer[k]):
                        g.layer[k], g.score[k] = layer, s
        g.keep = choose_keep([tracks[k] for k in members], members)
        groups.append(g)
    return groups


def _rank(layer: str) -> int:
    return {"L1": 1, "L2": 2, "L3": 3, "L4": 4}.get(layer, 0)


def choose_keep(members: list[Track], idx: list[int]) -> int:
    """Official/Topic or auto-matched first, then the earliest position."""
    def key(pair):
        t, i = pair
        official = 0 if (t.matchStatus in ("source", "auto") or "topic" in t.artists.lower()) else 1
        return (official, t.position, i)
    return min(zip(members, idx), key=key)[1]


def fingerprint_similarity(a: list[int], b: list[int]) -> float:
    """Share of matching bits between two Chromaprint raw fingerprints (best small offset)."""
    if not a or not b:
        return 0.0
    best = 0.0
    for off in range(-8, 9):
        pairs = [(a[i], b[i + off]) for i in range(len(a)) if 0 <= i + off < len(b)]
        if len(pairs) < 20:
            continue
        same = sum(32 - bin((x ^ y) & 0xFFFFFFFF).count("1") for x, y in pairs)
        best = max(best, same / (32 * len(pairs)))
    return best


def chromaprint_fingerprinter(workdir: str, seconds: int = 30) -> Fingerprinter:
    """Download `seconds` of audio with yt-dlp and fingerprint it with fpcalc (Chromaprint)."""
    import os
    import subprocess

    def run(t: Track):
        if not t.videoId:
            return None
        base = os.path.join(workdir, t.videoId)
        try:
            subprocess.run(["yt-dlp", "-q", "-f", "bestaudio", "--download-sections", f"*0-{seconds}",
                            "-o", base + ".%(ext)s", f"https://www.youtube.com/watch?v={t.videoId}"],
                           check=True, timeout=120)
            f = next(p for p in os.listdir(workdir) if p.startswith(t.videoId + "."))
            out = subprocess.run(["fpcalc", "-raw", "-length", str(seconds), os.path.join(workdir, f)],
                                 check=True, capture_output=True, text=True, timeout=60).stdout
            line = next(l for l in out.splitlines() if l.startswith("FINGERPRINT="))
            return [int(x) for x in line.split("=", 1)[1].split(",") if x]
        except Exception:
            return None
    return run


def apply_groups(tracks: list[Track], groups: list[Group]) -> None:
    for t in tracks:
        t.dupGroup, t.dupLayer, t.dupScore, t.keep = "", "", None, "yes"
    for g in groups:
        for k in g.members:
            t = tracks[k]
            t.dupGroup = g.id
            t.dupLayer = g.layer.get(k, "")
            t.dupScore = round(g.score[k], 3) if k in g.score else None
            t.keep = "yes" if k == g.keep else "no"
