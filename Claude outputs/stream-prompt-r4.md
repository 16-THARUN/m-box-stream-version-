# m-Box Stream — Prompt R4: Library and downloads, wired in (week 5)

*29 Nov 2026. Based on app-debug_6 (build 2026-11-10 23:02, commit a14dcc7). Paste the text in the box into the Android Studio agent chat.*

## Where app-debug_6 stands

**Done in code (needs a phone test):**
- Songs play through the resolver and cache (R3c).
- The whole queue is one playlist: next and previous only seek, and add, move and remove change the playlist in place (R3b).
- The signal card has no fixed numbers.
- The cache key uses the real itag.

**Still open:**
- The Room database (`LibraryRepository`), the downloads engine and `NetworkMonitor` exist, but **no screen uses them**.
- Library and Listen Now still read the in-memory queue.
- Clear cache deletes the cache folder while SimpleCache has it open, which can corrupt the cache or crash the app.
- `android.permission.DUMP` is still in the final manifest.
- There's no per-second band log.
- Still not built:
  - fonts;
  - tonearm;
  - cover record at 45 %;
  - time shown once;
  - scratch sound;
  - landscape layout;
  - Library pill colour;
  - morph transitions.

  These are in R5 (Faceplate).

R4 adds the week 5 features on top of what's already built.

```
Don't run adb install or any adb commands yourself — I install builds
manually. Just build, tell me when the build finishes successfully, and
stop there.

---

M-BOX STREAM — R4: LIBRARY AND DOWNLOADS, WIRED IN (WEEK 5)

Starting point (decompiled app-debug_6, commit a14dcc7): Room v2
(StreamDatabase, LibraryRepository, Song/Playlist/Liked/History/
Download entities), DownloadEngineManager and NetworkMonitor exist,
but nothing in the UI or the service uses them. Library and Listen
Now read QueueManager's in-memory history, so they are empty after a
restart. This run connects them.

RULES
- Report only what a tool result showed you. Never invent logcat
  lines. Anything on the phone: "NEEDS PHONE TEST". Never "VERIFIED".
- After each part: assembleDebug, then commit "R4 part N: <name>". An
  empty commit means not done: stop and say so.
- The report pastes the FULL final text of every function this prompt
  names, plus the files changed.
- :app only. core/ is read-only; stop and ask if it needs a change.
- Downloads stay inside the app (no export). Labels only from real
  stream values; unknown shows "—". Never call a lossy stream lossless.

==================================================================
PART 1 — HISTORY AND LIKES IN ROOM
==================================================================
1. When a song starts (onMediaItemTransition with a real item), call
   LibraryRepository.addHistory(song). Upsert the SongEntity with
   title, artist, art URL, duration, and codec/bitrate/sampleRate/itag
   once the service has resolved it.
2. The ♥ on Now Playing and in the mini player calls
   LibraryRepository.toggleLike(videoId) and shows the liked state from
   a Flow (filled heart, accent).
3. Listen Now (LAST PLAYED, RECENTLY PLAYED) and Library read Room
   Flows, not QueueManager. After closing and reopening the app, both
   still show the songs.
REPORT: full text of the code that calls addHistory and toggleLike,
and of the ViewModel(s) that expose the Room Flows to Listen Now and
Library.

==================================================================
PART 2 — THE SONG MENU
==================================================================
One menu (bottom sheet, Faceplate style) opened from "⋯" on Now
Playing and by long-press on any song row (Search, Listen Now,
Library, queue):
- Play next / Add to queue (existing behaviour)
- Add to playlist… → sheet listing playlists + "+ NEW PLAYLIST"
  (name field) → LibraryRepository.createPlaylist / addTrackToPlaylist
- Like / Unlike
- Download / Remove download / Cancel download
- Go to artist → runs a Search for the artist name
REPORT: full text of the menu composable's action handler.

==================================================================
PART 3 — DOWNLOADS THAT PLAY OFFLINE
==================================================================
1. "Download" calls DownloadEngineManager.startDownload(song). Before
   starting, check free space: refuse with a Snackbar "Not enough
   space for <title>" if less than 500 MB would remain. Respect a
   "Download on Wi-Fi only" setting (default ON).
2. The download row in Room stores codec, bitrateKbps, sampleRateHz,
   container, itag, file path, bytes, state, progress.
3. Row badges in mono: ↓ when downloaded, a small progress ring while
   downloading, "!" when failed (tap to retry).
4. PLAYBACK: when a queued song is downloaded, the service plays the
   local file (file:// URI or a FileDataSource) instead of
   "mbox://yt/<id>" — no network. Label: "DOWNLOADED · <CODEC>
   <kbps> KBPS · LOSSY" from the download row; Signal path Source
   "On this device (download)".
5. Logs, tag MBoxDownload: queued, start, progress every 25 %, done
   (bytes), failed (reason), removed, "playing from file id=<id>".
REPORT: full text of the code that chooses file vs mbox URI, and of
the download start function with the space and Wi-Fi checks.

==================================================================
PART 4 — LIBRARY: THE CRATE
==================================================================
Match docs/design/faceplate "Library the crate.png".
1. Segmented control All / Online / On this device (downloaded only).
   Selected pill uses the ACCENT colour (it's purple now — fix it).
2. A horizontal crate of spines: LIKED SONGS, DOWNLOADS, RECENTLY
   PLAYED, then each playlist (newest first), then "+ NEW". Spine:
   vertical uppercase name, coloured from its first song's art
   (darkened); selected spine lifts 8 dp with an accent outline.
3. Below: the pulled-out record (first song's art, accent play button
   = play the whole spine), title, "N SONGS · H:MM" and
   "N DOWNLOADED" in mono, then the rows. Playlist rename, delete
   (confirm sheet: downloads stay), drag to reorder, swipe to remove.
4. Empty DOWNLOADS: "Nothing downloaded yet. Use ⋯ ▸ Download on any
   song."
REPORT: the list of composables added and the file names.

==================================================================
PART 5 — OFFLINE AND STORAGE
==================================================================
1. Observe NetworkMonitor. When offline: an "OFFLINE" mono chip on
   Listen Now and Library; songs that aren't downloaded are dimmed
   and tapping one shows "This song isn't downloaded — connect to play
   it"; Search shows "You're offline"; radio stops fetching; the
   player skips songs that aren't downloaded.
2. Settings ▸ Storage: "Downloads <size> · <n> songs", "Streaming
   cache <size>", free space; Download on Wi-Fi only; Remove all
   downloads (confirm sheet). Clear streaming cache must use the
   SimpleCache singleton (remove every key via
   simpleCache.keys / removeResource), NOT delete the folder while the
   cache is open.
REPORT: full text of the Clear cache function.

==================================================================
PART 6 — TWO LEFTOVERS
==================================================================
1. android.permission.DUMP is STILL in the final APK manifest even
   with tools:node="remove". Open
   app/build/outputs/logs/manifest-merger-debug-report.txt, paste the
   lines that mention DUMP, and fix it at the source the report names.
2. While VISUAL is shown, once per second, tag MBoxVis:
   "bands updates=<real count> max=<..> mean=<..>". It isn't in the
   APK; add it.
REPORT: the merger-report lines about DUMP, and the code of the band
log.

FINAL REPORT: table of parts (done / partly / not done + commit
hash), the function texts asked for, assembleDebug and
assembleRelease results, NEEDS PHONE TEST list, push command.
```

## Phone test after R4

Record about 2 minutes, then send the recording, the APK and a logcat filtered to `MBoxStream|MBoxDownload|MBoxVis`.

1. Play 2 songs and like one. Close the app fully, then reopen it. Listen Now and Library should still show them.
2. Make a playlist of 3 songs from the "⋯" menu, then download it.
3. Turn on airplane mode and play the downloaded songs. Check:
   - the label says DOWNLOADED;
   - the OFFLINE chip shows;
   - songs that aren't downloaded are dimmed.
4. Back online:
   - Clear streaming cache, and check the app doesn't crash.
   - Check the downloads still play.
