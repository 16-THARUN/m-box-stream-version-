# m-Box Stream — what's left (app-debug_465102, 29 Nov 2026)

*Build `2026-11-29 19:36:51`, commit `13cfc6e` (the R5c build). Decompiled with jadx 1.5.1. No more week dates: the list is in working order, top to bottom.*

## 1. In this build, waiting for a phone test

| Item | What the code now does | Test |
| --- | --- | --- |
| Radio and Play next reach the player | Adding items calls `addMediaItems(index, …)` and logs `playlist sync count=… queue=…`; transitions log `next song id=…` | Let a song end: the next one starts by itself. The two counts in the log match |
| Downloads play from the file | The service checks the downloads table (state DONE) and logs `playing from file`; DOWNLOADED and "On this device (download)" labels exist | Clear streaming cache, turn on airplane mode, play a downloaded song |
| Download errors shown | A "Couldn't download" message exists | Only seen if a download fails |
| Search without the flash (B-016) | debounce + distinctUntilChanged + collectLatest, with a searching flag | Type slowly: nothing flashes, and one search runs per pause |
| Offline mode | OFFLINE chip and "isn't downloaded" message on Listen Now | Airplane mode |
| Song menu, likes, playlists | toggleLike, createPlaylist and the menu sheet are wired to Room | Like a song, make a playlist, then close and reopen the app |
| Turntable, tonearm, COVER record, time shown once | Confirmed on the phone (19:01 recording) | Check the arm at the very end of a song |
| Scratch sound | `VinylEffectManager` is now injected into the controller | Drag the seek bar in RECORD |

## 2. Not built yet

| Area | What's missing | Where it belongs |
| --- | --- | --- |
| **Playback engine** | Same loudness for every song (B-015). No loudness code anywhere | Engine |
| | RECONNECTING… on Now Playing. Only the mini player has it; Now Playing couldn't be fully decompiled, so check it on the phone | Engine |
| **Faceplate look** | **Fonts:** Archivo and IBM Plex Mono are not bundled. The only font file is `roboto_medium_numbers.ttf` | Now Playing / screens |
| | **Landscape** (B-031): no orientation handling in the code | Now Playing |
| | **Morph transitions:** no shared-element code | Now Playing / screens |
| | Visualizer ticks shorter than m-Box Player's rays | Now Playing |
| **Clean-up** | `android.permission.DUMP` is still in the final manifest (B-024) | Clean-up |
| | The per-second visualizer band log is still missing | Clean-up |
| **m-Box Cast** | **Nothing yet.** No pairing, no TV discovery and no protocol messages (TV_READY, PAIR_REQUEST, LOAD_QUEUE). The Play on sheet has only "This phone", the output switcher and the line "Open m-Box on a TV on the same Wi-Fi…" | Casting |
| | DLNA under Other devices | Casting |
| **Release** | README, release notes, licences, signed v1.0.0 | Release |

## 3. Suggested order from here

1. **Phone test of this build** (section 1). It confirms the engine and Library groups, so most of their items can be marked done.
2. **R6, the Faceplate finish:**
   - fonts;
   - landscape;
   - RECONNECTING… on Now Playing;
   - DUMP and the band log;
   - visualizer tick length;
   - morph transitions.
3. **R7, m-Box Cast on the phone,** built against `claude/tizen-gen2-protocol-2.md`:
   - find the TV;
   - pairing code;
   - send the queue;
   - reconnect and switch the source.
4. **Joint test with the TV,** then DLNA if there's time.
5. **Loudness levelling** (could also come before casting).
6. **Feature freeze, beta fixes, release 1.0.**
