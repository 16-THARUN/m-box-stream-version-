# m-Box Stream — Prompt R6d: 403 recovery, tame the audio values, quiet the log

*30 Nov 2026, 22:40. From the 22:26 recording and its logcat (build 2026-11-30 22:25, git c83661a, the R6c build). There are two app runs in the log, and the recording covers the second.*

## What the log and recording show

**Fixed by R6c:**
- **The frame-loop leak is gone.** Every style change logs `loop stop <old>` then `loop start <new>`, leaving VISUAL logs `loop stop`, and nothing keeps running afterwards.
- **The style log has real numbers:** `stage=827x827 centre=(540,866) radius=289.8`.
- **The visualizers move much more.** Plain Bars, Digital Bars and Groovebleed now measure 5–9 on my motion scale, against 1.7–2.9 before. Plain Bars is full height with a gold-to-green gradient, and Digital Bars has red peaks.
- **The record still spins in every style.**
- **bpm no longer starts at a fake 120.** It shows 0 until beats are found.

**New and still open:**

| What | Evidence |
| --- | --- |
| **Song fails with 403 and never recovers (run 1).** "Soviet Connection" resolved at 22:26:05, then got `Response code: 403` at 22:26:10, 22:26:16 and 22:26:21. Every retry logs `link reused` with the same dead link, so play/pause can never fix it. You had to kill the app. After a restart the same song resolved fresh and played. | log lines 1–214 |
| **The `style=… renderer=` line prints about 20 times a second.** That's 1,904 lines in one minute, so it's logged on every recomposition. The old picker line still prints `centre=(0.0,0.0) radius=0.0` as well. | run 2 |
| **The `frame avg` log is gone.** It doesn't print at all now. | run 2 |
| **Auto-gain is too hot.** `fftMax=1.00` on nearly every line, treble at 0.8–1.0, and bass and mid often 0.95–1.00. Everything sits near full. | features lines |
| **The waveform isn't real.** `waveMax=0.40` on every line during play, and 0.20 in run 1 while nothing was playing because of the 403. A live waveform changes every second and is 0 when silent. | features lines |
| **bpm jumps between octaves:** 98 → 200 → 99 → 200 → 80. | features lines |
| **Acoustic Ripples shows only the record.** No ripples are visible. | recording t≈44–47 s, motion 2.4 |
| **Not tested in this recording:** Glass Bars, Particle Swarm, Analog Glitch, Oscilloscope and Off, which were the R6c Part 3–4 fixes. | — |

```
Don't run adb install or any adb commands yourself — I install builds
manually. Just build, tell me when the build finishes successfully, and
stop there.

---

M-BOX STREAM — R6d: RECOVER FROM 403, REAL WAVEFORM, GENTLER AUTO-GAIN,
STABLE BPM, ACOUSTIC RIPPLES, LOG ONCE

The R6c build works: there is exactly one frame loop, and it stops
when it should. The logcat shows:
- a song that got HTTP 403 retried forever with "link reused" (the same
  dead link) and never played until the app was restarted;
- "style=… renderer=" logged ~20 times a second (1904 lines/min);
- the "frame avg" log missing;
- fftMax=1.00 on nearly every line and treble 0.8–1.0 (auto-gain too
  hot);
- waveMax=0.40 on every line (0.20 while nothing played);
- bpm jumping 98 → 200 → 99 → 200;
- Acoustic Ripples drawing nothing but the record.

RULES: report only what tools showed you; never invent logcat lines or
numbers; NEEDS PHONE TEST for the phone; after each part assembleDebug
and commit "R6d part N"; empty commit = not done; paste the FULL final
text of every function named. :app only, no core changes.

==================================================================
PART 1 — A 403 MUST NOT KILL THE SONG
==================================================================
1. When playback fails with ERROR_CODE_IO_BAD_HTTP_STATUS (403/410) on
   an mbox://yt/<id> item:
   - drop the cached link for that id (the "link reused" cache) and any
     cache entry for that id, so the next resolve is fresh;
   - re-resolve and re-prepare at the same position, at most 2 times
     per song;
   - if it still fails, show a short toast "Can't play <title> —
     skipped" and seek to the next item (keep the radio queue).
2. A link is reused only if it has not failed. Store the time it was
   resolved and never reuse it after a 403 or after its "expire"
   parameter has passed.
3. Log "MBoxStream 403 retry=<n> id=<id>" and "MBoxStream 403 skip
   id=<id>".
REPORT: the error-handling code in the service/controller and the link
cache, full text.

==================================================================
PART 2 — REAL WAVEFORM, GENTLER AUTO-GAIN, STABLE BPM
==================================================================
1. waveMax is 0.40 on every line, and 0.20 when nothing played, so the
   waveform is not the live capture. Find where wave[] is filled.
   It must be copied from the Visualizer waveform capture on every
   capture: ((b & 0xFF) - 128) / 128f, resampled to 1024. waveMax in
   the log = the max |sample| seen in that second, reset each second.
   It must vary with the music and be 0 when paused.
2. Auto-gain is too hot (fftMax=1.00 almost always). Per band:
   - peak = max(value, peak × 0.9995) per frame (decay over ~20–30 s);
   - floor 0.08;
   - out = clamp(value / (peak × 1.15), 0, 1).
   fft[] uses ONE shared peak for all bins (not per bin), so the
   spectrum keeps its shape. Typical values while music plays should
   sit around 0.3–0.7, with peaks near 0.9. Paused = all go to 0.
3. bpm: accept only intervals that give 70–180 bpm. Fold doubles and
   halves toward the running median (200 → 100, 49 → 98). Show the
   median of the last 8 intervals and change it only if it moves by
   more than 3 bpm. 0 until 4 beats.
4. Keep the "features" log; with these fixes the numbers should look
   like the targets above.
REPORT: the full AudioFeatureEngine and the capture code.

==================================================================
PART 3 — LOGS ONCE, AND THE FRAME LOG BACK
==================================================================
1. "MBoxVis style=<id> renderer=… stage=… centre=… radius=…" prints
   only when the style or the stage size changes (LaunchedEffect(style,
   size)), never from the composition body. Remove the old "style=…
   inputs=… centre=(0.0,0.0) radius=0.0" line.
2. Bring back "MBoxVis frame avg=<ms> worst=<ms> fps=<n> style=<id>"
   every 5 s from the single frame loop, for the current style only.
REPORT: diff.

==================================================================
PART 4 — ACOUSTIC RIPPLES SHOWS NOTHING
==================================================================
Acoustic Ripples draws only the record. Fix it so that rings spawn at
the record's edge on every beat (and at least every 0.6 s while music
plays). They grow outward to the stage edge over ~1.6 s, with stroke
width 2–6 dp from bass, and alpha fading from 0.9 to 0, in the accent
colour with every other ring in the album colour. Check that alpha
isn't stuck near 0, that the radius uses the measured stage radius
(not 0), and that the ring list is kept between frames.
REPORT: the full Acoustic Ripples style.

FINAL REPORT: parts table with commit hashes, the function texts,
assembleDebug and assembleRelease results, NEEDS PHONE TEST list, push
command.
```

## Phone test after R6d

Send the recording plus a logcat filtered to `MBoxVis|MBoxStream|MBoxCrash`.

1. Play a song in VISUAL and go through **all 18 styles** for about 4 seconds each. Glass Bars, Particle Swarm, Analog Glitch, Oscilloscope, Acoustic Ripples and Off weren't in the last recording, so include them this time.
2. Pause for 5 seconds. All `features` values and `waveMax` should drop to 0.
3. If a song ever stops with an error, wait 10 seconds. It should retry or skip to the next song by itself, and the log should show `403 retry` or `403 skip`.
