# m-Box Stream — Prompt R4c: downloads that finish

*29 Nov 2026, 15:39. From build 65984ae: the 15:27 logcat and recording.*

## What R4b fixed

- **One real video ID:** `326UBY4B-ZU`, no more URLs.
- **The signal card and PATH sheet show real values:** Opus · 160 kbps · 48 kHz, decoder `c2.android.opus.decoder`, This phone · 48.0 kHz.
- **History comes from the database:** RECENTLY PLAYED and LAST PLAYED.

## What's still wrong

- **Downloads time out.** `MBoxDownload E failed (reason: timeout)`, then `SocketTimeoutException` from `DownloadEngineManager.downloadTrackInternal` (line 121), 34 seconds after starting. The engine reads the whole file with one plain GET from googlevideo. Those servers slow down and drop long single requests. Playback works because ExoPlayer reads in byte ranges.
- **The failure is invisible.** The Library shows "Nothing downloaded yet" with no message and no "!".
- **The download looks the song up again** (15:28:59) even though playback had just reused the link (15:28:49).
- **The Listen Now pills are still purple** (the Library's are gold now).
- **The log says `cache hit` when the cache is empty** (`cacheSpace=0`, 15:28:03), so it can't be trusted.

```
Don't run adb install or any adb commands yourself — I install builds
manually. Just build, tell me when the build finishes successfully, and
stop there.

---

M-BOX STREAM — R4c: DOWNLOADS THAT FINISH

Phone logcat, build 65984ae:
  15:28:59 MBoxDownload queued / start (itag=251)
  15:28:59 resolve() start … (a second resolve; playback had just
           logged "link reused" at 15:28:49)
  15:29:33 MBoxDownload E failed (reason: timeout)
           SocketTimeoutException … Socket closed
           at DownloadEngineManager.downloadTrackInternal(…kt:121)
The Library then shows "Nothing downloaded yet" — no Snackbar, no "!".

RULES: report only what tools showed you; never invent logcat lines;
NEEDS PHONE TEST for the phone; after each part assembleDebug and
commit "R4c part N"; an empty commit means not done; paste the FULL
final text of every function named. :app only.

==================================================================
PART 1 — DOWNLOAD IN BYTE RANGES
==================================================================
googlevideo drops long single GETs. Download the audio in chunks:
1. Get the content length (from the resolved stream's contentLength,
   or a HEAD / the first response's Content-Range).
2. Loop: request "Range: bytes=<start>-<start+chunk-1>" with a chunk
   of 1 MiB (1_048_576), append to downloads/yt_<id>.webm.part, update
   progress after each chunk, retry a failed chunk up to 3 times with
   1 s / 2 s / 4 s backoff; on HTTP 403 re-resolve the link once and
   continue from the same offset.
3. When all bytes are in, check the size equals the content length,
   then rename .part → .webm and mark the row DONE. On cancel or final
   failure, delete the .part file.
4. Use one shared OkHttp client with connect 15 s / read 30 s
   timeouts. Run on Dispatchers.IO; downloads continue if the screen
   changes (keep them in the existing manager scope or a foreground
   worker).
REPORT: full text of the chunk loop function.

==================================================================
PART 2 — ONE RESOLVE, VISIBLE ERRORS
==================================================================
1. The download uses the link the player already resolved for the
   same id when it is still valid (the service's link cache /
   in-flight map), instead of resolving again. Log
   "MBoxDownload link reused id=<id>" when it does.
2. On final failure: Snackbar "Couldn't download <title>" and a "!"
   badge on the song's rows (tap = retry). While downloading: a small
   progress ring on the rows and "Downloading 42 %" in the ⋯ menu.
3. When done: Snackbar "<title> downloaded", the DOWNLOADS spine lists
   it, the row shows ↓, Settings shows the downloads size.
REPORT: full text of the code that reuses the link, and of the code
that shows the Snackbar.

==================================================================
PART 3 — SMALL FIXES
==================================================================
1. Listen Now: the selected pill uses the accent (gold), same as the
   Library.
2. The "cache hit" / "cache miss" log must reflect the real cache:
   log "cache hit" only when simpleCache.isCached(key, position,
   length) is true for the requested range (or use
   CacheDataSource.EventListener.onCachedBytesRead), else "cache miss".
REPORT: the diff of both.

FINAL REPORT: table of parts with commit hashes, the function texts,
assembleDebug and assembleRelease results, NEEDS PHONE TEST list, push
command.
```

## Phone test after R4c

Send a recording plus a logcat filtered to `MBoxStream|MBoxDownload`.

1. Play a song, then choose ⋯ ▸ Download.
2. Watch the progress until the song is downloaded. The Library's DOWNLOADS spine should list it.
3. Turn on airplane mode and play that song. The log should show `playing from file`.
4. Like a song, then close and reopen the app. Check LIKED SONGS.
