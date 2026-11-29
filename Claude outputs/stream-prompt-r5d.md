# m-Box Stream — Prompt R5d: every visualizer style works, radio from the first song, no crash

*29 Nov 2026, 20:05. From the 19:55 recording and logcat (build 13cfc6e).*

## Visualizer: style by style (VISUAL mode, 0:37–1:49 of the recording)

| Style | What the screen shows |
| --- | --- |
| Orbiting Stardust | ✅ a particle ring around the record, moving |
| Acoustic Ripples | ✅ rings |
| Dots ring | ✅ moving |
| Symmetrical Waves | ✅ radial bars |
| Ticks (Circular Spectrum) | ✅ moving (shorter than m-Box Player's rays) |
| **Groove Bleed** | ❌ jagged lines drawn at the **screen corners**, half off-screen, not around the record |
| **Oscilloscope** | ❌ a single **still** thin circle |
| **Plain Bars** | ❌ the same still thin circle |
| **Anamorphic Flare** | ❌ **nothing at all** (1:33–1:45) |
| Aurora Borealis, Hexagonal Grid, Analog Glitch, Volumetric Particles, Particle Swarms, Digital Bars, Liquid Spline, Glass Bars, Ambient Cover | not shown in the recording |

The styles live in the shared core (`:core:ui`), and they all work in m-Box Player. So the likely cause is what Stream feeds them, not the styles themselves:
- Stream passes only the 32 FFT bands.
- Oscilloscope and the wave styles need the **waveform**.
- Flare- and energy-driven styles need **bass or energy and beat** values.
- Groove Bleed needs the **stage size and centre**.

m-Box Player's `PlayerViewModel` (in `docs/reference/player/`) shows exactly what it passes.

## Other problems in this session

- **The first song from Search started no radio.** There's no `radio fetch` line at 19:56. Un Paarvayil ended at 19:57:51 with `STATE_ENDED`, and nothing played next.
- **The app closed by itself.** At 19:58:32 the log shows `radio items added=25`, then `PROCESS ENDED` within 2 seconds. In the recording at 2:33, tapping "In the Air Tonight" drops to the home screen, and the app restarts. The `MBoxStream` filter hides the crash itself.

```
Don't run adb install or any adb commands yourself — I install builds
manually. Just build, tell me when the build finishes successfully, and
stop there.

---

M-BOX STREAM — R5d: ALL VISUALIZER STYLES, RADIO FROM THE FIRST SONG,
THE CRASH

From the phone (build 13cfc6e):
- VISUAL styles: Groove Bleed draws at the screen corners (clipped);
  Oscilloscope and Plain Bars show a still thin circle; Anamorphic
  Flare draws nothing. Orbiting Stardust, Acoustic Ripples, Symmetrical
  Waves and Circular Spectrum move correctly.
- The first song played from Search logged no "radio fetch" and ended
  with STATE_ENDED.
- 19:58:32 "radio items added=25", then the process ended within 2 s
  (the app vanished when a second song was tapped).

RULES: report only what tools showed you; never invent logcat lines;
NEEDS PHONE TEST for the phone; after each part assembleDebug and
commit "R5d part N"; empty commit = not done; paste the FULL final text
of every function named. core/ stays read-only (the styles work in
m-Box Player, so fix Stream's inputs, not the styles).

==================================================================
PART 1 — FEED EVERY STYLE WHAT IT NEEDS
==================================================================
1. Open docs/reference/player/PlayerViewModel.kt (and wherever m-Box
   Player calls VinylStage / the visualizer composables). List every
   input it passes: FFT bands, waveform, bass/mid/treble or energy,
   beat/onset, smoothing, colour/palette, stage size/centre, isPlaying,
   anything else. Paste that list in the report.
2. Make Stream pass the same inputs from the shared VisualizerManager
   (it already provides fftFlow; use its waveform/energy flows too, or
   compute energy/beat in :app exactly as Player does).
3. Groove Bleed (and any style that uses the canvas size): draw it in
   the same stage box and centre as the record, not the full screen.
4. For each of the 19 picker entries, log once when selected:
   "MBoxVis style=<id> inputs=<fft,wave,energy,…> centre=<x,y>
   radius=<r>". If a style needs an input Stream can't provide, say so.
REPORT: the input list from Player, the full composable call in Stream
after the change, and the diff.

==================================================================
PART 2 — RADIO FROM THE FIRST SONG
==================================================================
Tapping a song in Search, Listen Now or Library must start the radio
check for that song (same as later songs), so songs keep playing.
Log "radio fetch start seed=<id>" for the very first song of a
session.
REPORT: the call site you added and why the first song skipped it.

==================================================================
PART 3 — THE CRASH AFTER RADIO ADDS ITEMS
==================================================================
1. Add a Thread.setDefaultUncaughtExceptionHandler in StreamApp that
   logs the full stack trace with tag MBoxCrash (then passes it to the
   previous handler).
2. Review the code that runs right after "radio items added=…": the
   addMediaItems call (main thread? index within 0..mediaItemCount?
   called while the controller is releasing or a new playlist is being
   set?) and the next-song tap that replaces the playlist at the same
   moment. Make playlist edits run on the main thread, one at a time
   (a single queue/mutex), and clamp indexes to 0..mediaItemCount.
3. If you can reproduce or find the cause from the code, fix it and
   explain; otherwise say "NEEDS CRASH LOG" and leave the handler in.
REPORT: the handler code, what you found, the diff.

FINAL REPORT: parts table with commit hashes, the function texts,
assembleDebug and assembleRelease results, NEEDS PHONE TEST list, push
command.
```

## Phone test after R5d

Send the recording plus a logcat filtered to `MBoxStream|MBoxVis|MBoxCrash|AndroidRuntime`. The last two tags matter if it crashes again.

1. In VISUAL, pick each style in turn and give each about 3 seconds. Every style should move, centred on the record.
2. Tap a song in Search and let it end. The next song should start by itself.
3. Tap a second song while radio is loading. The app must not close.
