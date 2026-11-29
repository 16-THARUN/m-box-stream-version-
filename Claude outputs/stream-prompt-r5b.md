# m-Box Stream — Prompt R5b: play downloads, move the tonearm, bring back the signal values

*29 Nov 2026, 17:38. From the 17:35 logcat and recording (the R4c + R5a build).*

## What works now

- **Downloads finish.** `start chunked download (totalBytes=3684652)` reached `progress 100%` in 2 seconds, with `link reused`.
- **The turntable deck looks right:** plinth, platter with strobe dots, slipmat with the album-art label, 33/45 dots, START·STOP, pitch slider and lamp.
- **The time shows once,** beside the title. The seek bar no longer shows it.

## What's broken

1. **Downloaded songs stop playing.** After the download, every read goes to the file, `playing from file id=8VEqzGViPrc`, and then:
   `ClassCastException: FileURLConnection cannot be cast to HttpURLConnection at DefaultHttpDataSource.open ← ResolvingDataSource.open ← CacheDataSource`.

   The resolver hands a `file://` URI to an HTTP-only data source. Playback dies whenever it needs bytes that aren't cached (`cache miss … pos=934493`), and pressing play repeats the error 8 times.
2. **The tonearm doesn't follow the song.** The log shows `tonearm angle=22.2 progress=0.02` every second for 25 seconds while the song played from 0:05 to 0:27. It changed only on seek. In the recording, the arm stays up by its pivot, beside the platter, and never reaches the record. When paused, it drops off to the side of the platter instead.
3. **The signal card is back to "—"** for Source and Engine. There are no `handleExtrasChanged` lines in this log at all, so R4b's extras path is no longer running for a song started from Search.
4. **Radio is fetched three times at once.** `radio fetch start seed=8VEqzGViPrc` appears 3 times in 30 ms, and `radio items added=25` 3 times.
5. **Dragging the seek bar calls `seekTo` 8 times a second.** Each call rebuffers.

```
Don't run adb install or any adb commands yourself — I install builds
manually. Just build, tell me when the build finishes successfully, and
stop there.

---

M-BOX STREAM — R5b: PLAY DOWNLOADS, MOVE THE TONEARM, SIGNAL VALUES

Phone logcat (17:35, the R4c+R5a build):
  MBoxDownload I playing from file id=8VEqzGViPrc
  MBoxStream E onPlayerError: ERROR_CODE_IO_UNSPECIFIED
    ClassCastException: sun.net.www.protocol.file.FileURLConnection
    cannot be cast to java.net.HttpURLConnection
    at DefaultHttpDataSource.open
    at ResolvingDataSource.open
    at TeeDataSource.open
    at CacheDataSource.openNextSource
  MBoxStream I tonearm angle=22.2 progress=0.02   (same value every
    second from 17:35:34 to 17:35:58 while the song played 0:05→0:27)
  (no "handleExtrasChanged" lines at all; card shows "—")
  radio fetch start seed=8VEqzGViPrc  ×3 within 30 ms, items added=25 ×3

RULES: report only what tools showed you; never invent logcat lines;
NEEDS PHONE TEST for the phone; after each part assembleDebug and
commit "R5b part N"; empty commit = not done; paste the FULL final text
of every function named. :app only.

==================================================================
PART 1 — DOWNLOADED SONGS PLAY FROM THE FILE
==================================================================
1. In the service's data source chain, the upstream under
   ResolvingDataSource must be a DefaultDataSource.Factory(context,
   httpFactory) — it opens both file:// and https:// — not the bare
   DefaultHttpDataSource.Factory.
2. A downloaded song must not go through the streaming cache at all:
   when the resolver finds a DONE download for <id>, return a DataSpec
   with the file:// URI and flag it so the CacheDataSource is bypassed
   (e.g. CacheDataSource FLAG_IGNORE_CACHE_ON_ERROR is NOT enough — use
   a separate MediaSource/DataSource path for downloaded items, or set
   the DataSpec key so it is never cached). Log once per item
   "MBoxDownload playing from file id=<id>" (not once per read).
3. If the file is missing or shorter than its row's byte count, mark
   the download FAILED and fall back to streaming.
REPORT: full text of the data source factory setup and the resolver
branch for downloaded files.

==================================================================
PART 2 — THE TONEARM FOLLOWS THE SONG
==================================================================
1. The angle must come from the live position: collect the player's
   position every 250 ms while playing (the same ticker that moves the
   seek bar) and pass progress = position / duration to the Turntable.
   Today it only changes on seek.
2. Geometry: with the pivot top-right, the stylus must land ON the
   record: at progress 0 on the outer groove (radius ≈ 0.97 × record
   radius), at progress 1 at the label edge (≈ 0.36 × record radius).
   Compute the two angles from the pivot position, arm length and
   record centre (law of cosines) instead of fixed degrees, so it fits
   any screen. Rest position (stopped): arm parked off the record,
   parallel to the right edge of the platter.
3. Pause: the arm stays over the groove where it was (lifted look),
   it does NOT swing off the record. Stop/new song: back toward the
   outer groove.
4. Seek drag: update the tonearm and the seek bar live while dragging,
   but call player.seekTo ONCE on release (no seek spam). Play the
   core VinylEffectManager scratch sound while dragging, like m-Box
   Player.
5. Update tonearmAngle's unit tests: stylus distance from the record
   centre at progress 0 / 0.5 / 1 within 2 % of the targets above.
6. Log once per second while RECORD is visible and playing:
   "tonearm angle=<deg> progress=<0..1> pos=<ms>" (progress must change
   as the song plays).
REPORT: full text of tonearmAngle (or the geometry function), its
tests, and the code that feeds live progress.

==================================================================
PART 3 — SIGNAL VALUES FOR EVERY SONG, ONE RADIO FETCH
==================================================================
1. Find why handleExtrasChanged no longer runs for a song started from
   Search (no log lines at all). The service must set the signal extras
   on every resolve and decoder init, and the controller must apply
   them whenever the mediaId matches — including the first song of a
   new playlist and songs playing from a download (Source then
   "On this device (download) · Opus · 160 kbps").
2. Radio: one fetch per seed at a time (a guard per seed id). Log
   "radio fetch skipped (already running) seed=<id>" when a second
   request arrives.
REPORT: what was wrong in step 1 (from the code), the diff, and the
radio guard.

FINAL REPORT: parts table with commit hashes, the function texts,
assembleDebug and assembleRelease results, NEEDS PHONE TEST list, push
command.
```

## Phone test after R5b

Record about 90 seconds and send it with the logcat filtered to `MBoxStream|MBoxDownload`.

1. **Tonearm on the record:** play a song in RECORD.
   - The arm should rest on the record and creep inward over 30 seconds.
   - The `tonearm` log's progress value should rise.
2. **Pause:** the arm stays over the record.
3. **Drag the seek bar:**
   - the arm follows while you drag;
   - you hear the scratch sound;
   - the song seeks once, when you let go.
4. **Downloads:** download a song, then seek through it and play it in airplane mode. There should be no "Source error".
5. **Signal card:** it shows Opus · 160 kbps · 48 kHz and the decoder for a song started from Search.
