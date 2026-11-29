# m-Box Stream — Prompt R5c: radio keeps playing, search without the flash

*29 Nov 2026, 19:13. From the 19:01 logcat and recordings (build fb1a919).*

## What R5b fixed

- **The tonearm follows the song.** Its angle runs from 9.4° to 38.7° as progress goes from 0 to 1, and the stylus sits on the record.
- **Real signal values for every song:** Opus · 160 kbps · 48 kHz, decoder `c2.android.opus.decoder`.
- **Radio fetches once.** The guard logs `radio fetch skipped (already running)`.
- **Downloads finish:** Un Paarvayil, 1.8 MB, using the link playback already had.
- **COVER mode shows about half the record** behind the art, and the time shows once.
- **The visualizer picker opens** (Aurora Borealis, Anamorphic Flare and the rest), and the ring moves.

## What's broken

1. **Playback stops at the end of a song even though radio has songs waiting.** The log shows `radio items added=25 waiting=25`, then at 19:05:33 `STATE_ENDED` and playback stops. The player's playlist has `count=1`, because radio items are added to QueueManager but never to the player.
2. **The downloaded file was never played.** Replaying Un Paarvayil at 19:05:41 logged `cache hit yt:8qv7DUfiqUQ:251` and no `playing from file`, so it came from the streaming cache. The label also didn't say DOWNLOADED.
3. **Search still flashes "NO SONGS FOUND"** while typing, and runs the same query twice ('po' ×2, 'po po' ×2) (B-016).

```
Don't run adb install or any adb commands yourself — I install builds
manually. Just build, tell me when the build finishes successfully, and
stop there.

---

M-BOX STREAM — R5c: RADIO KEEPS PLAYING, DOWNLOADS FIRST, SEARCH

Phone logcat (build fb1a919):
  19:03:50 radio items added=25 waiting=25
  19:05:33 tonearm … progress=1.00
  19:05:33 onPlaybackStateChanged: STATE_ENDED (4)   ← stops; the
           playlist only ever had "count=1"
  19:05:41 replay of the downloaded "Un Paarvayil" (8qv7DUfiqUQ):
           "cache hit yt:8qv7DUfiqUQ:251 pos=0", no "playing from file"
  Search: 'po' ×2, 'po po' ×2 for one typing burst; "NO SONGS FOUND"
  flashes while typing.

RULES: report only what tools showed you; never invent logcat lines;
NEEDS PHONE TEST for the phone; after each part assembleDebug and
commit "R5c part N"; empty commit = not done; paste the FULL final text
of every function named. :app only.

==================================================================
PART 1 — RADIO AND UP NEXT REACH THE PLAYER
==================================================================
1. Every time QueueManager adds items (radio batch, Play next, Add to
   queue), the same items must be added to the player playlist at the
   matching index with mediaController.addMediaItems(index, items) in
   the same call path. After it, log
   "playlist sync count=<mediaItemCount> queue=<queue size>"; the two
   must be equal.
2. When the current song ends and a next item exists, ExoPlayer moves
   on by itself (gapless). STATE_ENDED must only happen at the real end
   of the queue with radio off or empty.
3. On onMediaItemTransition, log
   "MBoxStream next song id=<id> reason=<AUTO|SEEK|…> gapMs=<n>".
REPORT: full text of the function(s) that add radio / Play next / Add
to queue items, showing the addMediaItems call.

==================================================================
PART 2 — A DOWNLOADED SONG ALWAYS PLAYS FROM ITS FILE
==================================================================
1. When building the MediaItem (and in the resolver), check the
   downloads table first: if the song is DONE and the file exists with
   the right size, the item's URI is the file:// URI and it must not
   use the streaming cache key. Log once per item
   "MBoxDownload playing from file id=<id>".
2. The label and Signal path Source read
   "DOWNLOADED · OPUS 160 KBPS · LOSSY" / "On this device (download)".
3. Settings ▸ Storage "Downloads <size> · <n> songs" counts the file.
REPORT: full text of the code that picks the file URI.

==================================================================
PART 3 — SEARCH WITHOUT THE FLASH (B-016)
==================================================================
1. Debounce input 350 ms and drop identical consecutive queries
   (distinctUntilChanged on the trimmed text), so one typing burst runs
   one search.
2. While a search is running, keep showing the previous results with a
   thin accent progress line; show "NO SONGS FOUND" only after a
   completed search returned zero results for the current text.
3. Cancel an older search when a newer one starts (collectLatest).
REPORT: the SearchViewModel diff.

FINAL REPORT: parts table with commit hashes, the function texts,
assembleDebug and assembleRelease results, NEEDS PHONE TEST list, push
command.
```

## Phone test after R5c

Send the recording and a logcat filtered to `MBoxStream|MBoxDownload`.

1. **Radio carries on.** Play a song and let it end. The next one should start by itself. The log should show `next song … reason=AUTO` and `playlist sync count=… queue=…`, with the two counts equal.
2. **Downloads play from the file.**
   - Download a song.
   - Open Settings and tap Clear streaming cache.
   - Turn on airplane mode and play the song. It should play, the label should say DOWNLOADED, and the log should show `playing from file`.
3. **Search.** Type "po po po". Nothing should flash, and the log should show only one search per pause in typing.
