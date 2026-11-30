# m-Box Stream — Prompt R6c: fix the leaks and the last broken styles

*30 Nov 2026, 22:20. From the 21:57 recording and its logcat (build 2026-11-29 22:43, git b5c442b, the R6b build). The recording goes through all 18 picker entries.*

## What the recording and log show

**Fixed by R6b:**
- **The record spins in every style.** It turns in all 13 Lab styles and in the core rings, and it is album art in the centre. Layer 1 is done.
- **Most Lab styles now move with the music.** Plain Bars, Digital Bars (lit, with peaks), Liquid Spline, Hexagonal Grid, Volumetric Particles, Anamorphic Flare, Aurora Borealis and Groovebleed all draw and react.
- **Ambient Cover shows the real album art.**
- **Oscilloscope is a round screen** with a graticule instead of the green block.
- **Values arrive:** `features updates≈20/s`, and bass and mid follow the music.

**Still broken:**

| What | Evidence |
| --- | --- |
| **Frame loops leak.** Every style ever picked keeps its frame loop running, and so does Off. By the end, 17 loops log `frame … style=` every 5 s. They keep going after `VISUAL mode left (Disposed)` until the app is closed. fps drops from 120 to 60–70 while they pile up. | logcat 21:59:40–21:59:55 |
| **No waveform.** `waveMax=0.00` on every line, so the Oscilloscope trace is a flat line. | logcat, recording t≈42–45 s |
| **Values not scaled.** `treble` sits at 0.8–1.1 all the time and `fftMax` goes over 1 (up to 1.20), while `bass` is mostly 0.05–0.4. Everything treble-driven looks pinned. | logcat |
| **bpm starts at a fake 120** before any beat is found. | first features lines |
| **Glass Bars** draws a few diagonal gold stripes in the top-left corner, with no bars at the bottom. | recording t≈37–40 s |
| **Particle Swarm** is a square cloud that shrinks into the centre. It doesn't orbit or burst on beats. | recording t≈58–68 s |
| **Analog Glitch** shows red vertical stripes only. There's no album art, no RGB split and no scanlines. | recording t≈81–84 s |
| **Off** shows an empty square. The record disappears. | recording t≈104–106 s |
| The style log prints `centre=(0.0,0.0) radius=0.0` | every `style=` line |

```
Don't run adb install or any adb commands yourself — I install builds
manually. Just build, tell me when the build finishes successfully, and
stop there.

---

M-BOX STREAM — R6c: STOP THE FRAME-LOOP LEAK, REAL WAVEFORM, SCALED
VALUES, FIX GLASS BARS / PARTICLE SWARM / ANALOG GLITCH / OFF

The R6b build works: the record spins in every style, and most Lab
styles move. The logcat and recording show what is left:
- every style that was ever selected keeps its frame loop running (17
  loops log "frame … style=" after VISUAL mode left (Disposed), until
  the app closes; fps falls to 60–70);
- waveMax=0.00 on every features line, so the Oscilloscope trace is flat;
- treble stays at 0.8–1.1 and fftMax goes above 1;
- bpm starts at a fake 120;
- Glass Bars draws diagonal stripes in the top-left corner;
- Particle Swarm is a shrinking square;
- Analog Glitch is red stripes with no art;
- Off loses the record.

RULES: report only what tools showed you; never invent logcat lines or
numbers; NEEDS PHONE TEST for the phone; after each part assembleDebug
and commit "R6c part N"; empty commit = not done; paste the FULL final
text of every function named. :app only, no core changes.

==================================================================
PART 1 — ONE FRAME LOOP, CANCELLED WHEN IT SHOULD BE
==================================================================
1. Find where each style starts its frame loop and its "frame avg"
   logger (grep withFrameNanos, RENDERMODE_CONTINUOUSLY, "frame avg",
   GlobalScope, viewModelScope.launch, CoroutineScope( in the
   visualizer code). Every loop must be tied to the composition that
   shows it: LaunchedEffect(styleId) / DisposableEffect inside the
   stage composable, never a ViewModel or global scope.
2. Exactly ONE frame loop for the stage. On a style change the old
   style's loop and logger stop. Leaving VISUAL, Off, app in
   background or screen off stop it. GL styles: glSurfaceView.onPause()
   and release the GL view when the style changes away from GL.
3. Log "MBoxVis loop start style=<id>" and "MBoxVis loop stop
   style=<id>". The "frame" log prints only for the current style.
REPORT: the cause from the code and the full stage composable.

==================================================================
PART 2 — REAL WAVEFORM AND SCALED VALUES
==================================================================
1. waveMax is 0.00 on every line. Enable waveform capture on the
   Visualizer (setDataCaptureListener(…, waveform=true, fft=true,
   rate=getMaxCaptureRate())) or poll getWaveForm in the same capture
   tick, convert the unsigned bytes ((b & 0xFF) - 128) / 128f, and fill
   wave[1024] (resample from the capture size). The waveMax log must
   show non-zero values while music plays.
2. Scale every value into 0..1 with a slow auto-gain per band: keep a
   running peak per band (decay 0.995 per frame, floor 0.05), divide by
   it, clamp to 0..1. fft[] is scaled the same way per bin group, so
   fftMax ≤ 1.0. Treble must drop when the music is quiet, the same
   as bass.
3. bpm stays 0 (shown as "—") until at least 4 beats have been found;
   no hard-coded 120.
4. Log the same "features" line. Values must stay within 0..1 and
   change with the music.
REPORT: the full AudioFeatureEngine, and the capture listener code.

==================================================================
PART 3 — THREE STYLES THAT STILL DRAW WRONG
==================================================================
Use docs/design/visualizer-lab/index.html as the reference for each.
1. Glass Bars: it draws diagonal stripes in the top-left corner, so
   the transform is wrong (rotate/translate left from another style,
   or the origin is not the stage). Wrap the style in withTransform /
   save-restore. Draw the bars standing on a baseline at about 72 % of
   the stage height, across the full width, with rounded glass tops,
   a highlight strip and a faded reflection below the baseline. Match
   GlassBars.draw() in the Lab file.
2. Particle Swarm: it shows a square cloud that shrinks into the
   centre. Spawn particles on a disc, not a square. Each frame they
   orbit the centre (tangential velocity from mid), drift outward a
   little with treble noise, and burst outward on a beat. A soft pull
   back to the target radius keeps them from collapsing. Draw small
   glowing dots in the accent and album colours. Match
   ParticleSwarm.update/draw() in the Lab file.
3. Analog Glitch: it shows red vertical stripes only. The source
   texture must be the current album art (the same bitmap Ambient
   Cover now uses), uploaded to the GL texture, with R/G/B sampled at
   offsets driven by glitch/bass, scanlines, row tearing blocks on a
   beat, and a little noise. Check the texture upload (format RGBA,
   GL_UNPACK_ALIGNMENT, the texture bound to the unit the uniform
   points at). Match the Lab Glitch shader.
REPORT: diff of all three.

==================================================================
PART 4 — OFF KEEPS THE RECORD, AND THE STYLE LOG
==================================================================
1. Off: no visualizer, but the album-art record stays in the centre
   and keeps spinning with the shared rotation, the same as every
   other style.
2. Log "MBoxVis style=<id> … centre=(x,y) radius=r" after the stage
   has measured itself (onSizeChanged / BoxWithConstraints), not
   with 0,0 / 0.0.
REPORT: diff.

FINAL REPORT: parts table with commit hashes, the function texts,
assembleDebug and assembleRelease results, NEEDS PHONE TEST list, push
command.
```

## Phone test after R6c

Send the recording plus a logcat filtered to `MBoxVis|MBoxStream|MBoxCrash`.

1. Play a song in VISUAL and go through all 18 styles for about 4 seconds each. Glass Bars, Particle Swarm, Analog Glitch, Oscilloscope (moving trace) and Off (spinning record) are the ones to look at.
2. Leave VISUAL for RECORD and wait 10 seconds. No `frame` lines should print. Come back, and only one style's `frame` line should print every 5 s.
3. Pause for 5 seconds. Treble, mid and bass in the `features` line should all drop near 0.
