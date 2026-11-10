# m-Box Stream — app-debug_4 and the 10 Nov recording: what's left

*10 Nov 2026, 19:10. Inputs:*
- *`app-debug_4.apk`, decompiled: build `2026-11-10 18:51:51`, commit `d8d6a68`;*
- *a 62-second screen recording;*
- *the "m-Box Stream UI concepts" canvas (Faceplate).*

**Two different builds.** The phone in the recording shows build `2026-11-10 18:59:13, Git b15085b`, eight minutes newer than the APK you sent (`d8d6a68`). The code findings below are from the APK. Anything changed in `b15085b` will show up when you send that APK.

## 1. Good news first

- **The visualizer works.** In VISUAL, the tick ring moves with the music. Frame-to-frame change is 19.8 now, against 3.8 when it was frozen on 7 Nov. B-018 is closed.
- **Search, Listen Now, Library and Settings all ran without errors.** Listen Now now shows LAST PLAYED and RECENTLY PLAYED.
- **Build stamp is real** (B-022 closed). The picker label reads CIRCULAR SPECTRUM (B-019 closed).
- **Signal path no longer shows fixed values or VERIFIED** (B-009), and the service now sends the real decoder name.
- **Shuffle and repeat now go through the player** (B-030), and a song cache (SimpleCache) exists.

## 2. R2 checked part by part

| R2 part | State in app-debug_4 |
| --- | --- |
| 1. Leftovers | Label ✅ · restart on a song change ✅ · DUMP permission ❌ still in the final manifest · per-second band log ❌ missing |
| 2. One playlist | ❌ **Not done.** Next and previous still load one song with an `"Opus", 160` placeholder. Tapping a song in the queue does nothing, because `skipToQueueItem()` is empty. Listen Now, Library and Now Playing also still build placeholders |
| 3. Real labels and Signal path | ✅ Fixed text gone; decoder passed on. The signal card now shows only "OPUS", with no bitrate. Check the PATH sheet on the phone |
| 4. Retry and RECONNECTING… | ⚠️ Partly. The label exists on the mini player only. There's no retry on 403 and no skip with a message |
| 5. Song cache | ⚠️ Partly. SimpleCache and CacheDataSource exist, but the cache key always says itag `251` instead of the real one. Settings still showed **0.0 MB USED** after 2 minutes of playing |
| 6. Gapless, shuffle, repeat | ⚠️ Shuffle and repeat ✅. A gap is logged, but songs still load one at a time, so there's no gapless playback |

## 3. Canvas boards against the app

| Canvas board | In the app now | What's left |
| --- | --- | --- |
| **Now Playing: record or cover view** | RECORD, VISUAL and COVER all work. The ring moves | Tonearm with progress arc · in COVER the record shows only a thin edge (spec: about 45 %, sliding out) · time shown twice (beside the title **and** inside the seek bar) · Archivo and Plex Mono fonts · scratch sound on drag-seek · ticks much shorter than Player's Circular Spectrum rays (Player's reach about 1.5× the record radius) |
| **Signal path: the honest panel** | Fixed values removed | Card shows "OPUS" only. It should be "Opus · 160 kbps · 48 kHz" from the real stream. Big status word in Archivo |
| **Library: the crate** | A plain list, "Downloads arrive in a later update" | Crate of spines, LIKED SONGS / DOWNLOADS / RECENTLY PLAYED / playlists, pulled-out record, FOUND BY THE FINDER, song menu. The selected pill is still purple, not gold (B-032). The Room database exists but isn't used |
| **Play on: one device list** | This phone, output switcher, honest TV line | "M-BOX CAST" heading, and real TVs in week 6 |
| **m-Box on the TV** | n/a | TV chat |
| **Prototype: morph and flow** | Listen Now built; four-tab bar built | Shared-element morphs: mini player ↔ Now Playing, record ↔ cover |

**On every screen:** the titles are still the phone's own font. No Archivo or IBM Plex Mono is bundled; `OFL.txt` is a 103-byte placeholder.

## 4. Open bugs

| Bug | State |
| --- | --- |
| B-010 Tonearm, cover record, single time | Open (cover record partly in) |
| B-014 Scratch sound | Open |
| B-016 Search flashes NO SONGS FOUND | Not seen in this recording; recheck |
| B-021 Retry and RECONNECTING… | Partly done |
| B-024 DUMP permission | Open |
| B-026 Fonts | Open |
| B-027 Placeholder labels | Open (comes with one playlist) |
| B-028 Song cache | Partly done (wrong key, size shows 0) |
| B-029 One playlist | Open |
| B-031 Landscape Now Playing | Not tested |
| B-032 Purple Library pill | Open |
| New: short visualizer ticks | Open |

## 5. Next prompt: R3

Run in this order, with PROVE IT greps as in R2:

1. **Finish R2 part 2, one playlist.** This is the big one, and it unlocks gapless playback, tapping a queue row, real labels and retry. Remove every `"Opus", 160` placeholder and fill `skipToQueueItem`.
2. **Cache key** uses the real itag of the resolved stream, and Settings shows the real cache size.
3. **Retry on 403/404/410**, with RECONNECTING… on Now Playing as well, and a skip with a Snackbar.
4. **Remove DUMP** at its source (`tools:node="remove"`), and add the per-second band log.
5. **Signal card** shows codec · bitrate · sample rate from the real stream.

After R3 comes the Faceplate prompt:
- fonts;
- tonearm;
- cover record at 45 %;
- time shown once;
- scratch sound;
- tick length to match Player;
- Library pill colour;
- landscape.

Then week 5, wired to Room (crate, song menu, downloads), and finally the morphs.
