# m-Box Stream — Prompt R3: finish R2

*10 Nov 2026. Covers only the parts of R2 that app-debug_4 (`d8d6a68`) didn't have; see `claude/apk-analysis-2026-11-10b.md`. Paste the text in the box into the Android Studio agent chat.*

```
Don't run adb install or any adb commands yourself — I install builds
manually. Just build, tell me when the build finishes successfully, and
stop there.

---

M-BOX STREAM — R3: FINISH R2

I decompiled app-debug_4 (commit d8d6a68). Done and correct, keep it:
the CIRCULAR SPECTRUM label, the visualizer restart on a new audio
session, ResolvingDataSource, SimpleCache + CacheDataSource, Signal
path without fixed text or VERIFIED, the decoder sent from the service,
shuffle/repeat through the player, the gap log.

NOT in the app, though R2 asked for them:
- next()/previous() still call playSourceTrack(... new ResolvedStream(
  "mbox://yt/...", "Opus", 160, 48000, ...)) and load ONE song;
- skipToQueueItem() is empty, so tapping a queue row does nothing;
- the same "Opus", 160 placeholder is in FaceplateNowPlayingScreen,
  FaceplateLibraryScreen and FaceplateListenNowScreen;
- the cache key always ends in ":251";
- Settings shows 0.0 MB used after 2 minutes of playing;
- no 403/404/410 retry, no skip, RECONNECTING… only on the mini player;
- DUMP is still in the merged manifest;
- no per-second "bands updates=" log.

REPORTING RULES
- Report only what a tool result showed you. You can't run the app:
  anything that needs the phone is "NEEDS PHONE TEST".
- A part is done only if files changed and the build passed. An empty
  commit means not done: stop and say so.
- Never write "VERIFIED". Never invent logcat lines. No bug logs.
- End each part with its PROVE IT commands and their real output.

SCOPE: :app and :source:youtube only. core/ is read-only; stop and ask
if you think it needs a change. After each part: assembleDebug, then a
local commit "R3 part N: <name>". If a part fails, stop.

==================================================================
PART 1 — ONE PLAYLIST (the important one)
==================================================================
1. QueueManager stays the source of truth for order and sections, and
   the player mirrors it as ONE ExoPlayer playlist of MediaItems:
   mediaId "yt:<videoId>", URI "mbox://yt/<videoId>", title, artist
   and artwork in MediaMetadata. No ResolvedStream is built in :app
   any more; the service resolves at load time.
2. Map every action onto the playlist through the MediaController:
   - next / previous → seekToNextMediaItem / seekToPreviousMediaItem;
   - tap a queue row → skipToQueueItem(i) → seekToDefaultPosition(i);
   - Play next / Add to queue / radio additions → addMediaItem(s) at
     the right index;
   - reorder → moveMediaItem; remove → removeMediaItem; Clear → remove
     the UP NEXT range;
   - tapping a search, Listen Now or Library song → replace the current
     item and play it (keep the rest of the queue);
   - restore on launch → setMediaItems(all, savedIndex, savedPosition),
     paused.
3. Keep QueueManager and the player in step with
   onMediaItemTransition and onTimelineChanged (current index and
   sections follow the player, not the other way round).
4. Pre-resolve the next item when ~30 s remain, so the next song starts
   without silence.
PROVE IT:
- grep -rn "\"Opus\", 160\|ResolvedStream(\"mbox" app/src/main   (must be empty)
- grep -rn "seekToNextMediaItem\|seekToDefaultPosition\|addMediaItem\|moveMediaItem\|removeMediaItem" app/src/main
- the full body of skipToQueueItem()

==================================================================
PART 2 — REAL LABELS EVERYWHERE
==================================================================
1. When the service resolves an item, it writes the real codec,
   bitrateKbps, sampleRateHz, container, itag and lossy into that
   item's metadata extras (replaceMediaItem or session extras keyed by
   mediaId), so the app sees them.
2. The signal card shows "Opus · 160 kbps · 48 kHz" built from those
   values (currently it shows only "OPUS"). Unknown parts show "—".
   The mini player and Now Playing label use the same values.
PROVE IT:
- grep -rn "bitrateKbps\|sampleRateHz" app/src/main/java/com/mbox/stream/ui

==================================================================
PART 3 — CACHE KEY AND SIZE
==================================================================
1. The cache key is "yt:<videoId>:<itag>" with the itag of the stream
   actually resolved, never a fixed ":251".
2. The cache used size in Settings reads the SAME SimpleCache instance
   (simpleCache.cacheSpace), provided once as a Hilt @Singleton; it
   updates when Settings opens and after Clear cache.
3. Log tag MBoxStream: "cache hit <id>" / "cache miss <id>" per item.
PROVE IT:
- grep -rn ":251\|cacheSpace\|cache hit\|cache miss" app/src/main

==================================================================
PART 4 — RETRY, RECONNECTING…, SKIP
==================================================================
1. When a load fails with HTTP 403, 404 or 410, or the link has
   expired: drop the cached link for that videoId, resolve again and
   retry, at most twice, keeping the playback position.
2. While retrying, show "RECONNECTING…" (mono, accent) on Now Playing
   in place of the time, and on the mini player (already there).
3. After two failures: skip to the next item and show a Snackbar
   "Couldn't play <title> — skipped".
4. Logs, tag MBoxStream: "retry n=<1|2> id=<id> code=<http>",
   "skipped id=<id>".
PROVE IT:
- grep -rn "RECONNECTING\|retry n=\|skipped id=\|Couldn't play" app/src/main

==================================================================
PART 5 — DUMP AND THE BAND LOG
==================================================================
1. android.permission.DUMP is still in the merged manifest. Open
   app/build/outputs/logs/manifest-merger-debug-report.txt (or search
   the merged manifest) and report which file adds it. Then add to
   app/src/main/AndroidManifest.xml:
     <uses-permission android:name="android.permission.DUMP"
         tools:node="remove" />
   (with xmlns:tools on the manifest tag).
2. While VISUAL is shown, once per second, tag MBoxVis:
   "bands updates=<real count of fftFlow emissions in the last second>
   max=<..> mean=<..>". Count real emissions; no fixed numbers.
PROVE IT:
- the manifest-merger line naming where DUMP comes from
- grep -rn "DUMP" app/src/main/AndroidManifest.xml
- grep -rn "bands updates=" app/src/main

==================================================================
FINAL REPORT
==================================================================
- Table: part, done / partly / not done, commit hash.
- Under each part: real diffs and the PROVE IT outputs.
- assembleDebug and assembleRelease results.
- "NEEDS PHONE TEST" list: tap a queue row; two songs back to back
  with no gap; next/previous; Settings cache size after 2 songs;
  replay a song with mobile data off; Wi-Fi off mid-song
  (RECONNECTING… on Now Playing); signal card shows codec · kbps · kHz.
- The git push command (don't push).
```

## After it builds

Send these three things together:

1. **The agent's final report.**
2. **The APK.** Check that its build stamp matches the build on your phone.
3. **A recording of about 90 seconds:**
   - the build stamp;
   - tap a different song in the queue;
   - let one song run into the next;
   - the signal card;
   - Settings showing the cache size;
   - Wi-Fi off for 30 seconds mid-song, then back on.
