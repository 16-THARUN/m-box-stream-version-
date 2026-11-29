# m-Box Stream — Prompt R4c + R5a combined

*29 Nov 2026, 15:56. One run: downloads that finish (R4c), then a real turntable on Now Playing (R5a). The two prompts touch different files. Paste the text in the box into the Android Studio agent chat.*

```
Don't run adb install or any adb commands yourself — I install builds
manually. Just build, tell me when the build finishes successfully, and
stop there.

---

M-BOX STREAM — R4c + R5a IN ONE RUN: DOWNLOADS THAT FINISH, THEN A REAL
TURNTABLE ON NOW PLAYING

Do Part 1 to Part 6 in order. Parts 1–3 are downloads (R4c), Parts 4–6
the turntable (R5a). After EACH part: assembleDebug, then commit
"R4c+R5a part N". If a part fails or its commit is empty, stop and say
so — don't start the next part on a broken build.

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
commit "R4c+R5a part N"; an empty commit means not done; paste the FULL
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

==================================================================
PARTS 4–6 — A REAL TURNTABLE ON NOW PLAYING (RECORD MODE)
==================================================================
Today RECORD mode shows only a floating record. Build a turntable deck
around it, seen from directly above, drawn with Compose Canvas in
Faceplate colours. It is a GENERIC DJ turntable: no brand names, logos,
model numbers or text other than "33" and "45". Don't copy any real
model's exact layout.

RULES: report only what tools showed you; never invent logcat lines or
frame times; NEEDS PHONE TEST for the phone; assembleDebug and commit
after each part ("R4c+R5a part N"); empty commit = not done; paste the FULL
final text of the Turntable composable and the tonearm angle function.
:app only (core/ read-only; the core VinylStage stays as is — draw the
deck around it or in a new app composable that reuses it).

==================================================================
PART 4 — THE DECK (static parts)
==================================================================
Size: the deck is a square, width = screen width − 32 dp, centred,
in the same area the record uses today (above the title). Draw, back
to front:
1. Plinth: rounded rect, radius 14 dp, fill #17191B, 1 dp border
   #2A2D30, a soft 1-px highlight on the top edge (white 6 %), drop
   shadow 0 12 32 rgba(0,0,0,.5).
2. Platter: circle, diameter 78 % of the deck, centred slightly left
   (centre x = 44 % of width, y = 50 %), fill #141618, with a ring of
   ~72 small strobe dots on its rim (#3A3D41; every 4th dot slightly
   larger). A thin lighter rim line (#2A2D30).
3. Slipmat: circle 92 % of the platter, fill #0E0F10.
4. The record (existing vinyl + album-art label + spindle) on the
   slipmat, ~96 % of the slipmat.
5. Controls, all small and quiet:
   - bottom-left: START·STOP pill (mono 9 sp, #9A9C9F, 1 dp border);
   - top-left: two speed dots "33" "45" (mono 9 sp); "33" lit accent;
   - right edge: a vertical pitch slider track (2 dp, #2A2D30) with a
     small knob at centre;
   - a tiny accent "lamp" dot near the bottom-right corner, lit while
     playing.
6. Tonearm base on the right, near the top: a 22 dp disc #141618 with
   a #3A3D41 ring, a 8 dp #CFCBC2 pivot, and a counterweight (12×16 dp
   rounded rect, #CFCBC2) behind the pivot.

==================================================================
PART 5 — THE TONEARM (moving)
==================================================================
1. Shape: an S-curved arm (cubic path), 3.5 dp stroke #CFCBC2, from
   the pivot to a headshell (small rounded trapezoid #ECEAE4, 14×9 dp)
   with a 3 dp accent stylus dot under it.
2. Angle from progress: rest angle (arm parked off the record, beside
   the platter) when stopped; at 0 % the stylus sits on the outer
   groove; at 100 % it sits at the label edge. Interpolate linearly by
   playback position / duration. Write
     fun tonearmAngle(progress: Float, playing: Boolean): Float
   with unit tests for 0 %, 50 %, 100 % and stopped.
3. Motion:
   - play: arm swings from rest to the groove (450 ms,
     CubicBezierEasing(0.2,0,0,1)), then follows progress;
   - pause: arm lifts — draw it 6 % larger with a softer, offset
     shadow (250 ms) — and stays over the groove;
   - drag-seek: arm follows the seek position live;
   - new song: arm returns toward the outer groove (400 ms);
   - the record spins at 33⅓ rpm (1.8 s per turn) only while playing;
     on pause it slows to a stop over 600 ms (not an instant stop);
   - reduce motion (system setting): no swing/lift animation, positions
     only.
4. Progress arc: a dotted 2 dp arc on the record from the outer groove
   to the stylus (text #ECEAE4 at 22 %), the played part solid 2.5 dp
   accent.

==================================================================
PART 6 — VISUAL, COVER AND TIME
==================================================================
1. VISUAL mode: the deck fades to 0 and the existing visualizer ring
   shows as now (no change to the visualizer).
2. COVER mode: the square art (radius 6 dp, shadow 0 18 40
   rgba(0,0,0,.55)) on the left; the record slides out to the right
   behind it until ~45 % of the record shows, spinning while playing;
   420 ms in CubicBezierEasing(0.2,0,0,1), out (0.3,0,0.8,0.15).
3. Show the elapsed time ONCE: keep "0:24 / 4:10" beside the title,
   remove the times drawn inside the seek pill.
4. Landscape (B-031): deck on the left half, title/seek/controls on
   the right half; nothing off-screen.
5. Logs, tag MBoxStream: "tonearm angle=<deg> progress=<0..1>" once
   per second while RECORD is visible and playing.

FINAL REPORT (one, for all six parts): a table of Parts 1–6 with done /
partly / not done and commit hashes; the function texts Parts 1–3 ask
for; the full Turntable composable and tonearmAngle + its tests;
assembleDebug and assembleRelease results; NEEDS PHONE TEST list; push
command.
```

## Phone test after this run

Record about 2 minutes, then send the recording plus a logcat filtered to `MBoxStream|MBoxDownload`.

1. **Download:**
   - Play a song, then choose ⋯ ▸ Download and wait until it finishes. The DOWNLOADS spine should list it.
   - Turn on airplane mode and play that song. The log should show `playing from file`.
2. **Like:** like a song, close and reopen the app, and check LIKED SONGS.
3. **RECORD:**
   - The deck, the platter with its strobe dots and the tonearm should all be visible.
   - Press play: the arm swings onto the record.
   - Pause: the arm lifts and the record slows to a stop.
   - Drag the seek bar: the arm follows.
4. **COVER:** about half the record shows behind the art.
5. **VISUAL:** the ring still moves.
6. **Landscape:** nothing goes off screen.
7. **Time:** it shows only once.
