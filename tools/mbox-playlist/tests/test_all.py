import csv
from pathlib import Path

import pytest

from mbox_playlist.cli import main
from mbox_playlist.csv_import import detect_columns, parse_duration_ms, read_any_csv, youtube_id
from mbox_playlist.dedup import apply_groups, find_duplicates, fingerprint_similarity
from mbox_playlist.match import Candidate, match_all, score
from mbox_playlist.model import COLUMNS, Track, read_mbox_csv, write_csv
from mbox_playlist.normalize import clean_title, version_tag

# ---------- normalise ----------

@pytest.mark.parametrize("raw,want", [
    ("Ordinary Person (From \"Leo\")", "ordinary person"),
    ("Blinding Lights (Official Video)", "blinding lights"),
    ("The Weeknd - Blinding Lights [HD]", "blinding lights"),
    ("Tum Hi Ho - From Aashiqui 2", "tum hi ho"),
    ("Song feat. Someone (Lyrics)", "song"),
    ("Hey Jude (Remastered 2015)", "hey jude"),
    ("Café del Mar", "cafe del mar"),
])
def test_clean_title(raw, want):
    assert clean_title(raw, "The Weeknd") == want


def test_version_tags():
    assert version_tag("Blinding Lights (Remix)") == "remix"
    assert version_tag("Song - Slowed + Reverb") == "slowed"
    assert version_tag("Song (Live at Wembley)") == "live"
    assert version_tag("Hey Jude (Remastered 2015)") == ""


# ---------- CSV import ----------

def _write(tmp: Path, name: str, rows: list[list[str]], delim=",") -> Path:
    p = tmp / name
    with p.open("w", newline="", encoding="utf-8") as f:
        csv.writer(f, delimiter=delim).writerows(rows)
    return p


def test_exportify_style(tmp_path):
    p = _write(tmp_path, "spotify.csv", [
        ["Track URI", "Track Name", "Artist Name(s)", "Album Name", "Duration (ms)", "ISRC"],
        ["spotify:track:4cOdK2wGLETKBW3PvgPWqT", "Never Gonna Give You Up", "Rick Astley", "Whenever", "213573", "gbarl9300135"],
        ["spotify:track:0VjIjW4GlUZAMYd2vXMi3b", "Blinding Lights", "The Weeknd", "After Hours", "200040", "USUG11904206"],
    ])
    tr = read_any_csv(p)
    assert [t.title for t in tr] == ["Never Gonna Give You Up", "Blinding Lights"]
    assert tr[0].durationMs == 213573 and tr[0].isrc == "GBARL9300135"
    assert tr[0].videoId == "" and tr[0].matchStatus == ""


def test_takeout_style(tmp_path):
    p = _write(tmp_path, "takeout.csv", [
        ["Playlist Id", "PLabc"], ["Title", "My list"], [],
        ["Video Id", "Playlist Video Creation Timestamp"],
        ["dQw4w9WgXcQ", "2024-01-01T00:00:00+00:00"],
        ["9bZkp7q19f0", "2024-01-02T00:00:00+00:00"],
    ])
    tr = read_any_csv(p)
    assert [t.videoId for t in tr] == ["dQw4w9WgXcQ", "9bZkp7q19f0"]
    assert all(t.matchStatus == "source" for t in tr)


def test_semicolon_and_mmss(tmp_path):
    p = _write(tmp_path, "hand.csv", [["Song", "Artist", "Length", "Link"],
                                      ["Kesariya", "Arijit Singh", "4:28", "https://youtu.be/BddP6PYo2gs"]], delim=";")
    t = read_any_csv(p)[0]
    assert t.durationMs == 268000 and t.videoId == "BddP6PYo2gs"


def test_helpers():
    assert youtube_id("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=x") == "dQw4w9WgXcQ"
    assert youtube_id("4cOdK2wGLETKBW3PvgPWqT") == ""          # Spotify id is 22 chars
    assert parse_duration_ms("PT3M33S") == 213000
    assert parse_duration_ms("213") == 213000
    assert detect_columns(["Track Name", "Artist Name(s)"]) == {"title": 0, "artists": 1}


def test_roundtrip(tmp_path):
    tr = [Track(position=1, title="A, with comma", artists="X; Y", durationMs=1000, matchScore=0.9)]
    p = write_csv(tmp_path / "x.csv", tr)
    assert p.read_text().splitlines()[0].split(",") == COLUMNS
    back = read_any_csv(p)
    assert back[0].title == "A, with comma" and back[0].matchScore == pytest.approx(0.9)


# ---------- match ----------

def test_score_prefers_right_song():
    t = Track(1, "Blinding Lights", "The Weeknd", durationMs=200040)
    good = Candidate("4NRXx6U8ABQ", "Blinding Lights", "The Weeknd", 200000, True)
    remix = Candidate("aaaaaaaaaaa", "Blinding Lights (Remix)", "The Weeknd", 210000, False)
    other = Candidate("bbbbbbbbbbb", "Blinding Lights", "Cover Band", 230000, False)
    assert score(t, good) >= 0.8 > score(t, remix)
    assert score(t, good) > score(t, other)


def test_match_all_statuses():
    db = {
        "Blinding Lights The Weeknd": [Candidate("4NRXx6U8ABQ", "Blinding Lights", "The Weeknd", 200000, True)],
        "Obscure Track Nobody": [Candidate("ccccccccccc", "Something Else Entirely", "Other", 100000, False)],
        "Kesariya Arijit Singh": [Candidate("BddP6PYo2gs", "Kesariya (From Brahmastra)", "Pritam; Arijit Singh", None, False)],
    }
    tracks = [Track(1, "Blinding Lights", "The Weeknd", durationMs=200040),
              Track(2, "Obscure Track", "Nobody", durationMs=180000),
              Track(3, "Kesariya", "Arijit Singh", durationMs=268000),
              Track(4, "Already", "Here", videoId="dQw4w9WgXcQ", matchStatus="source")]
    out = match_all(tracks, lambda q: db.get(q, []))
    assert [t.matchStatus for t in out] == ["auto", "notfound", "check", "source"]
    assert out[0].videoId == "4NRXx6U8ABQ" and out[1].videoId == ""


# ---------- dedup ----------

def _playlist():
    return [
        Track(1, "Blinding Lights", "The Weeknd", durationMs=200040, videoId="4NRXx6U8ABQ", matchStatus="auto"),
        Track(2, "Blinding Lights (Official Video)", "The Weeknd", durationMs=201000, videoId="fHI8X4OXluQ", matchStatus="auto"),
        Track(3, "Blinding Lights", "The Weeknd", durationMs=200040, videoId="4NRXx6U8ABQ", matchStatus="auto"),   # L1
        Track(4, "Blinding Lights (Remix)", "The Weeknd", durationMs=260000, videoId="ddddddddddd"),                 # version
        Track(5, "Love", "Kendrick Lamar", durationMs=213000, videoId="eeeeeeeeeee"),
        Track(6, "Love Me Do", "The Beatles", durationMs=142000, videoId="fffffffffff"),                            # not a dup of 5
        Track(7, "Tum Hi Ho", "Arijit Singh", durationMs=262000, videoId="ggggggggggg"),
        Track(8, "तुम ही हो", "अरिजीत सिंह", durationMs=263000, videoId="hhhhhhhhhhh"),                                # L2 via transliteration
        Track(9, "Jai Ho", "A. R. Rahman", durationMs=320000, videoId="iiiiiiiiiii"),
        Track(10, "जय हो", "ए. आर. रहमान", durationMs=321000, videoId="jjjjjjjjjjj"),                                   # only AI catches
    ]


def test_dedup_l1_l2_versions():
    tr = _playlist()
    groups = find_duplicates(tr)
    apply_groups(tr, groups)
    assert [sorted(g.members) for g in groups] == [[0, 1, 2], [6, 7]]   # Hindi script matched by transliteration
    g = groups[0]
    assert tr[0].keep == "yes" and tr[1].keep == "no" and tr[2].keep == "no"
    assert tr[3].versionTag == "remix" and tr[3].dupGroup == ""
    assert tr[4].dupGroup == "" and tr[5].dupGroup == ""
    assert {tr[2].dupLayer, tr[1].dupLayer} == {"L1", "L2"}


def test_dedup_ai_layer_with_fake_embedder():
    # Pretend embedder: the two Tum Hi Ho titles land on the same vector, everything else apart.
    def embed(texts):
        out = []
        for i, t in enumerate(texts):
            if "Jai Ho" in t or "जय हो" in t:
                out.append([1.0, 0.0, 0.0])
            else:
                v = [0.0] * 3 + [0.0] * len(texts)
                v[3 + i] = 1.0
                out.append(v[:3] + v[3:])
        width = max(len(v) for v in out)
        return [v + [0.0] * (width - len(v)) for v in out]
    tr = _playlist()
    groups = find_duplicates(tr, embed=embed)
    ids = [sorted(g.members) for g in groups]
    assert [8, 9] in ids and [6, 7] in ids
    l3 = [g for g in groups if sorted(g.members) == [8, 9]][0]
    assert set(l3.layer.values()) == {"L3"}


def test_fingerprint_similarity():
    a = [i * 2654435761 & 0xFFFFFFFF for i in range(100)]
    assert fingerprint_similarity(a, a) == 1.0
    assert fingerprint_similarity(a, a[3:]) == 1.0          # offset
    b = [x ^ 0xFFFFFFFF for x in a]
    assert fingerprint_similarity(a, b) < 0.85                # below the L4 threshold


# ---------- end to end (no network: CSV that already has ids) ----------

def test_cli_dedup_end_to_end(tmp_path):
    src = write_csv(tmp_path / "mix.matched.csv", _playlist())
    rc = main(["dedup", str(src), "-o", str(tmp_path)])
    assert rc == 0
    clean = read_mbox_csv(tmp_path / "mix.clean.csv")
    original = read_mbox_csv(tmp_path / "mix.original.csv")
    assert len(original) == 10 and len(clean) == 7
    assert (tmp_path / "mix.report.html").read_text().count("<section>") == 2
    assert len(read_mbox_csv(tmp_path / "mix.duplicates.csv")) == 5


def test_cli_import_csv(tmp_path):
    p = _write(tmp_path, "My Songs.csv", [["Title", "Artist", "Video Id"], ["A", "B", "dQw4w9WgXcQ"]])
    assert main(["import", str(p), "-o", str(tmp_path)]) == 0
    assert read_mbox_csv(tmp_path / "My_Songs.imported.csv")[0].videoId == "dQw4w9WgXcQ"


def test_cli_clean_from_edited_keep(tmp_path):
    src = write_csv(tmp_path / "mix.matched.csv", _playlist())
    main(["dedup", str(src), "-o", str(tmp_path)])
    orig = read_mbox_csv(tmp_path / "mix.original.csv")
    orig[0].keep, orig[1].keep = "no", "yes"            # keep the official video instead
    write_csv(tmp_path / "mix.original.csv", orig)
    assert main(["clean", str(tmp_path / "mix.original.csv")]) == 0
    clean = read_mbox_csv(tmp_path / "mix.clean.csv")
    assert clean[0].videoId == "fHI8X4OXluQ" and len(clean) == 7
