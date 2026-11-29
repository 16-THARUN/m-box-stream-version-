# m-Box Stream — Prompt R4b: video id, real signal values, download errors

*29 Nov 2026, 15:05. From the 14:59 logcat, the 15:01 recording and app-debug_7 (build f75683c).*

## What the logcat shows

- **Download fails every time:**
  `FileNotFoundException: …/files/downloads/yt_https:/music.youtube.com/watch?v=plqIksy6HEg.webm (ENOENT)`.

  The song's id is the **whole watch URL**, not the video id (`plqIksy6HEg`). The file name ends up containing `https:/music.youtube.com/…`, a folder that doesn't exist. The same URL-as-id is used for the `yt:` media id, the cache key, the history and likes, and the art file name.
- **The screen says nothing.** No Snackbar or "!" badge appears when the download fails.
- **The real values exist, but never reach the screen.** The service logs `Real Audio Decoder Initialized: c2.android.opus.decoder` and `codec=audio/opus, rate=48000Hz`, and the resolver logs `codec=Opus, bitrate=160 kbps, container=webm`. Yet the signal card shows "—" for all three. The controller sets `signalPath` once with "—" in `playSourceTrack`, and nothing updates it afterwards.
- **The same song is resolved twice at the same moment** (15:00:02.615, two threads), once for playback and once for the download.

```
Don't run adb install or any adb commands yourself — I install builds
manually. Just build, tell me when the build finishes successfully, and
stop there.

---

M-BOX STREAM — R4b: VIDEO ID, REAL SIGNAL VALUES, DOWNLOAD ERRORS

From the phone logcat of build f75683c:
  MBoxDownload E failed (reason: /data/user/0/com.mbox.stream/files/
  downloads/yt_https:/music.youtube.com/watch?v=plqIksy6HEg.webm:
  open failed: ENOENT)
  MBoxStream I Real Audio Decoder Initialized: c2.android.opus.decoder
  MBoxStream I Real Audio Input Format: codec=audio/opus, rate=48000Hz
  MBoxStream I resolve() result: codec=Opus, bitrate=160 kbps,
  container=webm
...but the signal card shows "—" under Source, Engine and Output.

RULES: report only what tools showed you; never invent logcat lines;
NEEDS PHONE TEST for the phone; after each part assembleDebug and
commit "R4b part N"; an empty commit means not done; paste the FULL
final text of every function named. :app and :source:youtube only.

==================================================================
PART 1 — ONE REAL VIDEO ID EVERYWHERE
==================================================================
1. In :source:youtube, SourceTrack.id must be the 11-character video
   id (e.g. "plqIksy6HEg"), parsed from the watch URL (v= parameter,
   or the last path segment for youtu.be). Keep the full URL only
   where NewPipe needs it, built from the id
   ("https://music.youtube.com/watch?v=<id>").
   Write: fun videoIdFromUrl(url: String): String? with unit tests
   for music.youtube.com, www.youtube.com, youtu.be and a URL with
   extra parameters (&list=…).
2. Anything already saved with a URL as id (Room songs, history,
   likes, downloads, the saved queue) is converted once on start-up to
   the plain id (a Room migration or a one-time fix-up), so nothing is
   lost.
3. File names: downloads/yt_<id>.webm and art/<id>.jpg. Before
   opening a file, call parentFile.mkdirs(). Reject any id that isn't
   [A-Za-z0-9_-]{11}.
4. mediaId "yt:<id>", URI "mbox://yt/<id>", cache key
   "yt:<id>:<itag>", likes, history, playlists: all use the plain id.
REPORT: full text of videoIdFromUrl, its tests, the fix-up code, and
the line that builds the download file path.

==================================================================
PART 2 — REAL VALUES ON THE SIGNAL CARD AND PATH SHEET
==================================================================
1. In the service, when the resolver returns a stream for <id>, and
   when onAudioDecoderInitialized / onAudioInputFormatChanged /
   onAudioTrackInitialized fire, put the values into the session
   extras (mediaSession.setSessionExtras) under "signal.<field>" with
   the current mediaId: codec, bitrateKbps, sampleRateHz, container,
   decoderName, outputSampleRateHz, outputEncoding.
2. In StreamPlayerController, implement
   MediaController.Listener.onExtrasChanged and update
   nowPlayingState.signalPath from those extras whenever the mediaId
   matches the current item. Card: Source "Opus · 160 kbps · 48 kHz",
   Engine = decoder name, Output "This phone · 48.0 kHz". The text
   wraps to two lines instead of cutting off with "…".
3. Never fill a value that wasn't received; keep "—" until it arrives.
REPORT: full text of the service code that sets the extras and of
onExtrasChanged in the controller.

==================================================================
PART 3 — DOWNLOADS: SHOW ERRORS, RESOLVE ONCE
==================================================================
1. When a download fails: Snackbar "Couldn't download <title>" and a
   "!" badge on the row (tap = retry). Log the reason (already done).
2. If the same id is already being resolved (playback), the download
   waits for and reuses that result instead of resolving again (one
   in-flight resolve per id, e.g. a Mutex/Deferred map in the
   resolver).
3. When the download finishes: the row shows ↓, the DOWNLOADS spine
   in the Library lists the song, and playing it logs
   "MBoxDownload playing from file id=<id>".
REPORT: full text of the download start function and of the
one-resolve-per-id code.

FINAL REPORT: table of parts with commit hashes, the function texts,
assembleDebug and assembleRelease results, NEEDS PHONE TEST list, push
command.
```

## Phone test after R4b

Send a recording, the APK and a logcat filtered to `MBoxStream|MBoxDownload`.

1. Play a song. The signal card should show `Opus · 160 kbps · 48 kHz` and the decoder name.
2. Choose ⋯ ▸ Download. The log should show `done`, and the Library's DOWNLOADS spine should list the song.
3. Turn on airplane mode and play that song. The log should show `playing from file`.
4. Like a song, then close and reopen the app. It should still be in LIKED SONGS.
