"""The m-Box CSV: one row per song, the same shape whatever the source was."""

from __future__ import annotations

import csv
from dataclasses import asdict, dataclass, fields
from pathlib import Path
from typing import Iterable

# Column order of every CSV this tool writes. The phone's Import CSV reads these names.
COLUMNS = [
    "position", "title", "artists", "album", "durationMs", "isrc",
    "sourceUrl", "sourceId", "videoId", "matchScore", "matchStatus",
    "dupGroup", "dupLayer", "dupScore", "keep", "versionTag",
]


@dataclass
class Track:
    position: int
    title: str
    artists: str = ""          # "Artist A; Artist B"
    album: str = ""
    durationMs: int | None = None
    isrc: str = ""
    sourceUrl: str = ""
    sourceId: str = ""         # id in the source service (Spotify id, YouTube id, ...)
    videoId: str = ""          # playable YouTube id (11 chars) once matched
    matchScore: float | None = None
    matchStatus: str = ""      # source | auto | check | notfound | manual
    dupGroup: str = ""         # "" or "G1", "G2" ...
    dupLayer: str = ""         # L1..L4 (why it joined the group)
    dupScore: float | None = None
    keep: str = "yes"          # yes | no
    versionTag: str = ""       # live, remix, slowed, cover, ...

    @property
    def main_artist(self) -> str:
        return split_artists(self.artists)[0] if self.artists else ""

    @property
    def duration_s(self) -> float | None:
        return None if self.durationMs is None else self.durationMs / 1000.0


def split_artists(value: str) -> list[str]:
    """Split 'A; B', 'A, B', 'A & B', 'A feat. B' into names (first is the main artist)."""
    import re
    if not value:
        return []
    parts = re.split(r"\s*(?:;|,|&|\band\b|\bx\b|\bfeat\.?|\bft\.?|\bfeaturing\b)\s*", value, flags=re.I)
    return [p.strip() for p in parts if p and p.strip()]


def _cell(v) -> str:
    if v is None:
        return ""
    if isinstance(v, float):
        return f"{v:.3f}"
    return str(v)


def write_csv(path: str | Path, tracks: Iterable[Track]) -> Path:
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(COLUMNS)
        for t in tracks:
            d = asdict(t)
            w.writerow([_cell(d[c]) for c in COLUMNS])
    return path


def read_mbox_csv(path: str | Path) -> list[Track]:
    """Read a CSV written by this tool (exact column names)."""
    names = {f.name: f.type for f in fields(Track)}
    out: list[Track] = []
    with Path(path).open(newline="", encoding="utf-8-sig") as f:
        for row in csv.DictReader(f):
            kw = {}
            for k, v in row.items():
                if k not in names:
                    continue
                if k in ("position",):
                    kw[k] = int(v or 0)
                elif k == "durationMs":
                    kw[k] = int(float(v)) if v else None
                elif k in ("matchScore", "dupScore"):
                    kw[k] = float(v) if v else None
                else:
                    kw[k] = v or ""
            out.append(Track(**kw))
    return out


def is_mbox_csv(path: str | Path) -> bool:
    with Path(path).open(newline="", encoding="utf-8-sig") as f:
        header = next(csv.reader(f), [])
    return header[: len(COLUMNS)] == COLUMNS
