# m-Box Stream — Prompt R3c: songs don't play ("unknown protocol: mbox")

*10 Nov 2026, 22:55. From the 22:48 logcat and recording: the song sits at 0:00 and never plays.*

## Cause

```
HttpDataSourceException: MalformedURLException: unknown protocol: mbox
  at DefaultHttpDataSource.open
  at DefaultDataSource.open
  at ProgressiveMediaPeriod$ExtractingLoadable.load
```

The player opened `mbox://yt/<id>` with the plain HTTP data source, so the resolver and the cache were never in the path.

In `StreamMediaSessionService` (decompiled app-debug_4, line 177), the service builds `DefaultMediaSourceFactory(this).setDataSourceFactory(cacheDataSourceFactory)` and then throws it away. The ExoPlayer comes from the core `PlayerEngineFactory.createExoPlayer(...)`, which has no way to take a media source factory.

Before R3b, songs played because the app handed the player a real googlevideo URL. Now every item is `mbox://yt/<id>`, as planned, but nothing turns it into a real URL.

## Fix

A small **additive** core change. It's allowed, because m-Box Player builds unchanged with the default:

- `PlayerEngineFactory.createExoPlayer(..., mediaSourceFactory: MediaSource.Factory? = null)`;
- if the factory isn't null, call `builder.setMediaSourceFactory(it)`.

The Stream service passes its factory in.

```
Don't run adb install or any adb commands yourself — I install builds
manually. Just build, tell me when the build finishes successfully, and
stop there.

---

M-BOX STREAM — R3c: SONGS DON'T PLAY ("unknown protocol: mbox")

Logcat from the phone, 22:48:40:
  ExoPlaybackException: Source error
  Caused by: HttpDataSourceException: MalformedURLException:
    unknown protocol: mbox
    at DefaultHttpDataSource.open
    at DefaultDataSource.open
    at ProgressiveMediaPeriod$ExtractingLoadable.load
The song stays at 0:00.

CAUSE: StreamMediaSessionService builds
  DefaultMediaSourceFactory(this).setDataSourceFactory(cacheDataSourceFactory)
and never uses it. The ExoPlayer comes from core
PlayerEngineFactory.createExoPlayer(...), which uses ExoPlayer's
default media source factory, so "mbox://yt/<id>" goes straight to
the HTTP data source and the ResolvingDataSource is never called.

FIX — this one core change is approved:
1. core/audio PlayerEngineFactory.createExoPlayer: add a LAST
   parameter `mediaSourceFactory: MediaSource.Factory? = null`. If not
   null, call `.setMediaSourceFactory(mediaSourceFactory)` on the
   ExoPlayer.Builder before build(). Change nothing else in core/.
   With null, behaviour is exactly as before (m-Box Player passes
   nothing).
2. StreamMediaSessionService: keep the DefaultMediaSourceFactory it
   already builds in a val and pass it as mediaSourceFactory.
3. Log once when the service creates the player:
   "MBoxStream player mediaSourceFactory=custom".
   In the ResolvingDataSource resolver, log
   "MBoxStream resolve mbox -> https id=<id>" before returning the
   resolved DataSpec.

RULES: report only what tools showed you; NEEDS PHONE TEST for
anything on the phone; never invent logcat lines.

REPORT:
- The full diff of PlayerEngineFactory.kt (core/) and of the service.
- assembleDebug and assembleRelease results.
- Commit "R3c: pass the resolving media source factory to ExoPlayer".
- Push commands for Stream, then for m-Box Player:
    cd C:\Users\HP\mbox2
    git submodule update --remote shared
    (build m-Box Player once to confirm it still builds)
```

## Phone test after R3c

1. Play any song. It should start within a few seconds.
2. In the logcat filtered to `MBoxStream`, look for `resolve mbox -> https` and then `cache miss`.
3. Play the same song again. You should see `cache hit`.
4. Then carry on with the R3b checks:
   - add 3 songs to the queue;
   - tap the third;
   - press Next and Previous;
   - check the cache size in Settings.
