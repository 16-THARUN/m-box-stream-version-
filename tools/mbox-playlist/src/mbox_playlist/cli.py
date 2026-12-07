"""mbox-playlist command line.

  mbox-playlist run <link-or-file> [-o out/]        import + match + dedup in one go
  mbox-playlist import <link-or-file> [-o out/]     -> <name>.imported.csv
  mbox-playlist match <name>.imported.csv            -> <name>.matched.csv
  mbox-playlist dedup <name>.matched.csv [--ai] [--audio] [--keep-all]
                                                     -> <name>.original.csv, <name>.clean.csv,
                                                        <name>.duplicates.csv, <name>.report.html
  mbox-playlist clean <name>.original.csv            -> <name>.clean.csv from your edited keep column
"""

from __future__ import annotations

import argparse
import re
import sys
import tempfile
from pathlib import Path

from . import __version__
from .dedup import apply_groups, chromaprint_fingerprinter, default_embedder, find_duplicates
from .match import Cache, match_all, ytmusic_searcher
from .model import read_mbox_csv, write_csv
from .report import write_report
from .sources import load


def _slug(name: str) -> str:
    s = re.sub(r"[^\w\- ]+", "", name, flags=re.UNICODE).strip().replace(" ", "_")
    return s[:60] or "playlist"


def _base(path: Path) -> str:
    return re.sub(r"\.(imported|matched|original|clean)$", "", path.stem)


def _progress(i: int, n: int) -> None:
    sys.stderr.write(f"\rMatching {i} / {n}")
    if i == n:
        sys.stderr.write("\n")
    sys.stderr.flush()


def cmd_import(a) -> Path:
    name, tracks = load(a.source)
    out = Path(a.out) / f"{_slug(name)}.imported.csv"
    write_csv(out, tracks)
    have = sum(1 for t in tracks if t.videoId)
    print(f"Imported {len(tracks)} songs from {name!r} ({have} already have a YouTube id) -> {out}")
    return out


def cmd_match(a, path: Path | None = None) -> Path:
    path = Path(path or a.csv)
    tracks = read_mbox_csv(path)
    cache = Cache(Path(a.out or path.parent) / ".mbox-playlist-cache.sqlite")
    tracks = match_all(tracks, ytmusic_searcher(), cache, _progress)
    out = Path(a.out or path.parent) / f"{_base(path)}.matched.csv"
    write_csv(out, tracks)
    counts = {s: sum(1 for t in tracks if t.matchStatus == s) for s in ("source", "auto", "check", "notfound")}
    print(f"Matched: {counts['source']} had an id, {counts['auto']} auto, {counts['check']} to check, "
          f"{counts['notfound']} not found -> {out}")
    return out


def cmd_dedup(a, path: Path | None = None) -> dict[str, Path]:
    path = Path(path or a.csv)
    tracks = read_mbox_csv(path)
    embed = default_embedder() if a.ai else None
    if a.ai and embed is None:
        print("AI text match needs: pip install 'mbox-playlist[ai]'  (running without it)")
    fp = None
    if a.audio:
        fp = chromaprint_fingerprinter(tempfile.mkdtemp(prefix="mbox-fp-"))
    groups = find_duplicates(tracks, embed=embed, fingerprint=fp, log=print)
    apply_groups(tracks, groups)
    out_dir = Path(a.out or path.parent)
    base = _base(path)
    original = [t for t in tracks]
    clean = [t for t in tracks if a.keep_all or t.keep == "yes"]
    files = {
        "original": write_csv(out_dir / f"{base}.original.csv", original),
        "clean": write_csv(out_dir / f"{base}.clean.csv", clean),
        "duplicates": write_csv(out_dir / f"{base}.duplicates.csv", [t for t in tracks if t.dupGroup]),
        "report": write_report(out_dir / f"{base}.report.html", base.replace("_", " "), tracks, groups),
    }
    removed = len(tracks) - len(clean)
    print(f"{len(groups)} duplicate groups; clean playlist has {len(clean)} of {len(tracks)} songs "
          f"({removed} removed).")
    for k, v in files.items():
        print(f"  {k:10s} {v}")
    return files


def cmd_clean(a) -> Path:
    """Rebuild <name>.clean.csv from the keep column after you edited it by hand."""
    path = Path(a.csv)
    tracks = read_mbox_csv(path)
    clean = [t for t in tracks if t.keep.strip().lower() != "no"]
    out = write_csv(Path(a.out or path.parent) / f"{_base(path)}.clean.csv", clean)
    print(f"Clean playlist: {len(clean)} of {len(tracks)} songs -> {out}")
    return out


def cmd_run(a) -> None:
    p = cmd_import(a)
    p = cmd_match(a, p)
    cmd_dedup(a, p)


def build_parser() -> argparse.ArgumentParser:
    ap = argparse.ArgumentParser(prog="mbox-playlist", description="m-Box playlist import, matching and duplicate clean-up.")
    ap.add_argument("--version", action="version", version=__version__)
    sub = ap.add_subparsers(dest="cmd", required=True)

    def dedup_opts(p):
        p.add_argument("--ai", action="store_true", help="AI text match (needs mbox-playlist[ai])")
        p.add_argument("--audio", action="store_true", help="audio fingerprints for unsure pairs (needs yt-dlp + fpcalc)")
        p.add_argument("--keep-all", action="store_true", help="only report; the clean CSV keeps every song")

    p = sub.add_parser("run", help="import + match + dedup")
    p.add_argument("source", help="playlist link or CSV file")
    p.add_argument("-o", "--out", default=".", help="output folder")
    dedup_opts(p)
    p.set_defaults(func=cmd_run)

    p = sub.add_parser("import", help="read a playlist into the m-Box CSV")
    p.add_argument("source")
    p.add_argument("-o", "--out", default=".")
    p.set_defaults(func=cmd_import)

    p = sub.add_parser("match", help="find YouTube copies for rows without one")
    p.add_argument("csv")
    p.add_argument("-o", "--out", default=None)
    p.set_defaults(func=cmd_match)

    p = sub.add_parser("dedup", help="find duplicates; write original, clean, duplicates and report")
    p.add_argument("csv")
    p.add_argument("-o", "--out", default=None)
    dedup_opts(p)
    p.set_defaults(func=cmd_dedup)

    p = sub.add_parser("clean", help="rebuild the clean CSV from an edited keep column")
    p.add_argument("csv", help="<name>.original.csv with keep set to yes/no")
    p.add_argument("-o", "--out", default=None)
    p.set_defaults(func=cmd_clean)
    return ap


def main(argv: list[str] | None = None) -> int:
    a = build_parser().parse_args(argv)
    try:
        a.func(a)
    except (ValueError, FileNotFoundError) as e:
        print(f"error: {e}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
