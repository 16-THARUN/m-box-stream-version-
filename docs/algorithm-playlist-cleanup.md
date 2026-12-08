# The m-Box Playlist Clean-up Algorithm (by Tharun)

*Designed by Tharun (THARUN), 7–8 Dec 2026, for m-Box Stream. Written down from his notebook pages and messages. This is the reference every implementation follows: the phone app (P4g/P4h/P4i) and the PC tool `mbox-playlist`. Credit line in the app and README: **"Playlist clean-up algorithm by Tharun"**.*

## The pipeline

```
 1. LINK      paste a playlist link (Spotify · YouTube · YouTube Music) or a CSV
 2. READ      read ALL songs, any size, page by page
 3. ANALYSE   find duplicate songs inside the playlist (4 layers, below)
 4. DECIDE    one copy kept per group; versions are never duplicates
 5. UPDATE    the ORIGINAL playlist is updated without the duplicates
              (backup first, verify after, undo possible)
 6. READY     the clean playlist is ready: on Spotify, and/or in m-Box
```

## Step 2 — Read

- **No size limit.** Read in pages (Spotify 100 per page, YouTube page by page, CSV line by line) and store as you go. Never drop songs silently.
- **True total first.** If fewer songs were read than the source says it has, the user is told ("Read 100 of 1067").

## Step 3 — Analyse: four layers

Each layer only looks at what the earlier layers didn't already settle.

| Layer | Name | Rule | Catches |
| --- | --- | --- | --- |
| **L1** | Identity | Same track id (Spotify id / YouTube video id), or same **ISRC**, or same source URL | The same song added twice |
| **L2** | Clean match | Clean the title (drop "Official Video", "Lyrics", "Remastered", "feat. …", "From \"…\"", brackets, "Artist - " prefix; transliterate other scripts to Latin), then: token-set similarity ≥ 90 **and** plain similarity ≥ 60 **and** at least one artist in common **and** length within **3 s** | "Song" vs "Song (Official Video)", "तुम ही हो" vs "Tum Hi Ho" |
| **L3** | Meaning (AI) | Multilingual sentence embeddings of "title — artists", cosine ≥ **0.88** and length within **5 s** (PC tool and later the phone) | Translated titles, different spellings of the same song |
| **L4** | Sound | Audio fingerprint (Chromaprint) of the first 30 s, ≥ **85 %** of bits equal; only for the pairs L3 isn't sure about (cosine 0.80–0.88) | The same recording uploaded under a different title |

**Speed for any size:** L2 and L3 compare only inside buckets: the first 6 letters of the cleaned title, plus each artist. That keeps 10,000 songs fast, with no all-pairs comparison.

## Step 4 — Decide

1. **Versions are never duplicates.** A song tagged as live, remix, slowed/reverb, sped up/nightcore, cover, instrumental/karaoke, acoustic, lo-fi, 8D or extended stays, even if the title matches. Two songs are only grouped if their version tags are the same.
2. **One copy is kept per group:** the **first occurrence** in the playlist (lowest position). The user can change the kept copy per group before anything is changed.
3. Every group records **why** it matched (L1–L4) and the score, so the decision can be shown and checked.

## Step 5 — Update the original

1. **Backup first.** The full current list (id + position) is saved before any change.
2. **Remove only the extra copies, by position.** Never "every copy of this song". Work from the highest position down, in batches.
3. **Verify after.** Re-read the playlist. The count must equal *total − removed*, and no group may still have more than one copy.
4. **Undo** puts the removed songs back at their old positions from the backup.
5. **If the service refuses** (no login, not the owner, 403): change nothing more, say so, and give the user the list plus a clean copy or CSV.

## Step 6 — Ready

- **On Spotify:** the original is now duplicate-free (or there's a "<name> (clean)" copy).
- **In m-Box:** the clean playlist is matched to YouTube (song.link first, search second), imported and playable, with album art.

## Where it's implemented

| Part | Phone app | PC tool |
| --- | --- | --- |
| Read, any size | P4d, P4h | `sources.py` |
| L1 + L2 | P4i Part 1 | `dedup.py` |
| L3 + L4 | later on the phone | `dedup.py` (`--ai`, `--audio`) |
| Decide + review | P4i Part 2 | report.html, `keep` column |
| Update original + backup / verify / undo | P4i Parts 3–4 | — (later) |
| Match + import into m-Box | P4g, P4h | `match.py` + Import CSV |
