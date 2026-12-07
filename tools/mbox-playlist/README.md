# mbox-playlist

The m-Box playlist tool, which runs on your PC. It takes a playlist from YouTube, YouTube Music, Spotify or any CSV, finds a playable YouTube copy of every song, finds the duplicates and writes:

| File | What it is |
| --- | --- |
| `<name>.original.csv` | The playlist exactly as imported (every song, duplicates marked) |
| `<name>.clean.csv` | The same playlist with the duplicates removed |
| `<name>.duplicates.csv` | Only the songs that are in a duplicate group |
| `<name>.report.html` | Open it in a browser: each duplicate group, why the songs matched, which copy is kept, plus "Check these" and "Not found" |

Import either CSV on the phone with **Library ▸ + NEW ▸ Import CSV**. Every row carries its YouTube video id, so the phone doesn't need to search again.

GPL-3.0-or-later, part of m-Box Stream.

## Install (Windows, macOS, Linux; Python 3.10+)

```
cd tools/mbox-playlist
python -m pip install -e .            # basic: import, match, duplicates (exact + cleaned titles)
python -m pip install -e ".[ai]"      # + AI text match (downloads a ~470 MB model the first time)
python -m pip install -e ".[spotify]" # + read Spotify playlists from your own account
```

The audio fingerprint check (`--audio`) also needs `fpcalc` from Chromaprint on your PATH:
- Windows: download `chromaprint-fpcalc` from acoustid.org and put `fpcalc.exe` next to Python or on PATH.
- macOS: `brew install chromaprint`.
- Linux: `apt install libchromaprint-tools`.

## Use

```
mbox-playlist run "https://music.youtube.com/playlist?list=PL..." -o out
mbox-playlist run "C:\Users\HP\Downloads\My Spotify Playlist.csv" -o out --ai
mbox-playlist run "https://open.spotify.com/playlist/..." -o out --ai     # your own Spotify app, see below
```

Or step by step:

```
mbox-playlist import <link or file> -o out        # -> out/<name>.imported.csv
mbox-playlist match out/<name>.imported.csv        # -> out/<name>.matched.csv
mbox-playlist dedup out/<name>.matched.csv --ai    # -> original, clean, duplicates, report
```

Options for `dedup` and `run`:
- `--ai` uses the AI text match (layer 3). It catches translated and transliterated titles, and different artist spellings.
- `--audio` adds audio fingerprints (layer 4) for the pairs the AI isn't sure about. It downloads 30 s of each with yt-dlp, so it's slow.
- `--keep-all` writes the report only. The clean CSV keeps every song.

## Where playlists come from

| Source | How |
| --- | --- |
| YouTube Music link | `music.youtube.com/playlist?list=…`, read with ytmusicapi. Works for public and unlisted playlists, with no sign-in. |
| YouTube link | `youtube.com/playlist?list=…`, read with yt-dlp. |
| Any CSV | The columns are found automatically. It reads Spotify exports (e.g. Exportify: Track Name, Artist Name(s), Duration (ms), ISRC…), Google Takeout YouTube playlists (Video Id), Apple Music exports and hand-made lists (Title, Artist, Length, Link). Comma, semicolon or tab separated. |
| Spotify link (optional) | Needs **your own** Spotify developer app, because Spotify now limits developer apps: Premium is needed, there's one Client ID per developer, up to five users, and fewer endpoints. Create an app at developer.spotify.com, add the redirect URI `http://127.0.0.1:8888/callback`, then set `SPOTIPY_CLIENT_ID=<your id>` and `SPOTIPY_REDIRECT_URI=http://127.0.0.1:8888/callback`. A browser opens once to sign in. If you'd rather not, export the playlist to CSV and import the file. |

## How songs are matched

Rows without a YouTube id (Spotify, Apple) are searched on YouTube Music as "title + main artist", songs first and then videos. The top 5 results are scored:
- title: 40 %;
- artist: 30 %;
- length within ±3 s: 20 %;
- official / Topic channel: 10 %.

A remix found for an original costs 0.25.

| Score | Result |
| --- | --- |
| ≥ 0.80 | Matched (`auto`) |
| 0.55–0.80 | Matched but listed under **Check these** in the report (`check`) |
| < 0.55 | **Not found** (`notfound`) |

Searches are cached in `.mbox-playlist-cache.sqlite` next to the output, so running it again is instant.

## How duplicates are found

| Layer | Test | Catches |
| --- | --- | --- |
| L1 exact | Same video id, ISRC or link | The same upload twice |
| L2 text | Cleaned title (no "Official Video", "Lyrics", "Remastered", "feat.", "From …", "Artist - ") ≥ 90 % alike, same artist, length within 3 s. Other scripts are transliterated, so "तुम ही हो" = "Tum Hi Ho". | Most real duplicates |
| L3 AI (`--ai`) | Multilingual sentence embeddings (paraphrase-multilingual-MiniLM-L12-v2), cosine ≥ 0.88, length within 5 s | Translated titles, different spellings |
| L4 audio (`--audio`) | Chromaprint fingerprints of 30 s, ≥ 85 % bits alike | The same recording under different titles |

**Versions are never removed as duplicates.** Live, remix, slowed/reverb, sped up, cover, instrumental/karaoke, acoustic, lo-fi, 8D and extended are tagged in `versionTag` and kept.

**Kept copy:** the official / Topic / directly imported copy first, then the earliest position in the playlist. To change it, edit the `keep` column (`yes` / `no`) in `<name>.original.csv` (Excel works), then run `mbox-playlist clean out/<name>.original.csv` to rebuild the clean CSV.

## Tests

```
python -m pip install -e ".[dev]"
python -m pytest
```

The tests use no network: search, AI and fingerprints are replaced with fakes.
