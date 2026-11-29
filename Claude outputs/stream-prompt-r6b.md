# m-Box Stream — Prompt R6b: make the Lab styles move, spin the record

*29 Nov 2026, 22:15. From the 22:10 recording (R6 build), which goes through all 18 picker entries.*

## What the recording shows

**Working:**
- The picker lists all 18 entries in the right order.
- Every Lab style draws inside the deck square, with the album-art disc in the centre.
- The four core ring styles move with the music, and the record spins in them.

**Broken in every Lab style.** Motion in the stage drops from about 6–11 (core rings) to about 1.5, measured as the average change between frames:

| Style | On screen |
| --- | --- |
| Plain Bars | a flat dotted line, no bars |
| Digital Bars | the LED grid, nothing lit |
| Glass Bars | one faint diagonal line |
| Oscilloscope | a big solid green rectangle over the grid, not a round screen with a trace |
| Liquid Spline | a flat line |
| Hexagonal Grid | dark dots |
| Particle Swarm | dots that barely move |
| Volumetric Particles | a gold sphere |
| Ambient Cover | a gold circle with an empty square outline: no album art |
| Analog Glitch | black |
| Anamorphic Flare | one faint still streak |
| Aurora Borealis | drawn, but barely moving |
| Groovebleed | black |

**The record (the art disc) doesn't spin** in any Lab style. It only spins in the four core ring styles.

The likely causes are two:
- **No audio values reach the new styles.** Bars and splines sit at zero.
- **No frame clock is running.** The particles, Groovebleed's feedback and the glitch need a draw every frame; they look painted once and frozen.

The core rings work because they still read the old `fftFlow` directly.

```
Don't run adb install or any adb commands yourself — I install builds
manually. Just build, tell me when the build finishes successfully, and
stop there.

---

M-BOX STREAM — R6b: LAB STYLES MUST MOVE WITH THE MUSIC; THE RECORD
SPINS IN EVERY STYLE

Phone recording of the R6 build: the 4 core ring styles move and the
record spins. All 13 Lab styles are nearly still: Plain Bars a flat
line, Digital Bars unlit, Liquid Spline flat, Analog Glitch and
Groovebleed black, Particle Swarm frozen, Oscilloscope a solid green
rectangle, Ambient Cover an empty square (no art). The centre disc does
not spin in any Lab style.

RULES: report only what tools showed you; never invent logcat lines or
numbers; NEEDS PHONE TEST for the phone; after each part assembleDebug
and commit "R6b part N"; empty commit = not done; paste the FULL final
text of every function named. :app only.

==================================================================
PART 1 — REAL AUDIO VALUES INTO AudioFeatureEngine
==================================================================
1. Find why the Lab styles get no values: is AudioFeatureEngine
   started and collecting VisualizerManager's flows? Are the raw
   FFT / waveform flows emitting (log their size and max once per
   second)? Is the engine scoped to the same Hilt singleton the
   service starts?
2. Feed it from the SAME source the working core rings use (fftFlow
   that already moves). If the raw FFT/waveform flows are empty,
   build fft[256] from fftFlow's bands (interpolate) and wave[1024]
   from Visualizer.getWaveForm via the manager; never leave them at
   zero while music plays.
3. Log once per second while VISUAL is shown:
   "MBoxVis features updates=<n> bass=<..> mid=<..> treble=<..>
   fftMax=<..> waveMax=<..> bpm=<..>" — values must change with the
   music.
REPORT: what was wrong (from the code), the fix, the full
AudioFeatureEngine.

==================================================================
PART 2 — ONE FRAME CLOCK FOR EVERYTHING ON THE STAGE
==================================================================
1. Canvas styles: drive them from a single
   LaunchedEffect { while(isActive) withFrameNanos { … } } that
   updates a frame-time state and the AudioFeatures snapshot every
   frame (dt clamped to 50 ms); every Canvas style reads that state so
   it redraws every frame. Simulations (Particle Swarm, Volumetric,
   Digital Bars peaks, Oscilloscope trail) advance by dt.
2. GL styles: RENDERMODE_CONTINUOUSLY while VISUAL is visible and the
   app is in the foreground (pause otherwise); upload the fft texture
   and uniforms every onDrawFrame; uTime advances.
3. Log every 5 s: "MBoxVis frame avg=<ms> worst=<ms> fps=<n>
   style=<id>".
REPORT: the frame-clock code and the GL renderer's onDrawFrame.

==================================================================
PART 3 — THE RECORD SPINS AND STAYS IN SYNC
==================================================================
1. The centre disc in VISUAL uses the SAME rotation state as RECORD
   mode's turntable record (one shared angle: 33⅓ rpm while playing,
   600 ms slow-down on pause), so switching RECORD ↔ VISUAL never jumps
   and the disc spins in every style, Lab and core.
2. The disc pulses slightly with the beat (scale 1 + 0.03 × pulse),
   same as the reference.
REPORT: where the shared rotation lives and how both modes read it.

==================================================================
PART 4 — TWO STYLES THAT DRAW WRONG
==================================================================
1. Oscilloscope: it shows a solid green rectangle. The phosphor fade
   must be a translucent dark fill (alpha ≈ 0.22) over an offscreen
   trail layer, clipped to the ROUND screen, then the bright trace on
   top — see Oscilloscope.draw() in
   docs/design/visualizer-lab/index.html. The graticule and bezel are
   drawn every frame.
2. Ambient Cover: it shows an empty square. Load the current song's
   album art bitmap (the same one Now Playing uses) for both the sharp
   centre square and the blurred, slowly turning background; fall back
   to the generated cover only when there is no art.
REPORT: diff of both.

FINAL REPORT: parts table with commit hashes, the function texts,
assembleDebug and assembleRelease results, NEEDS PHONE TEST list, push
command.
```

## Phone test after R6b

Send the recording plus a logcat filtered to `MBoxVis|MBoxStream|MBoxCrash`. The `features` and `frame` lines tell me straight away whether values and frames arrive.

1. Play a song in VISUAL. Go through all 18 styles for about 4 seconds each. Every one should move with the beat, and the centre record should keep spinning.
2. Switch RECORD → VISUAL → RECORD. The record shouldn't jump.
3. Pause. The record slows down and stops, and the styles calm down.
