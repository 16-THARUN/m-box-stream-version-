# m-Box Stream — Prompt R6: the Visualizer Lab styles in the app

*29 Nov 2026. Brings the 13 styles from **m-Box Visualizer Lab** (the web page, approved 29 Nov) into Stream's VISUAL mode. This replaces R5d Part 1. R5d Parts 2–3 (radio from the first song, the crash) are still needed; run them first or after.*

## Before you paste the prompt

1. Save the Visualizer Lab file (`index.html`, sent in the chat) to:
   `C:\Users\HP\MBoxstream\docs\design\visualizer-lab\index.html`

   This is the reference. Every shader and every drawing rule the agent needs is in it.
2. Commit it with the code.

   The file is plain HTML with no secrets, so it's fine in the public repo.

## Decisions baked in

- **Stream only.** The new styles live in Stream's `:app`. m-Box Player keeps its own visualizers.
- **Approved core change, additive only:** if the shared `VisualizerManager` doesn't already offer the raw FFT and the waveform, the agent may add them as new flows. Nothing existing changes, and m-Box Player must still build.
- **Picker list (18 entries):**
  - the four core ring styles that already work: Circular Spectrum, Orbiting Stardust, Acoustic Ripples, Symmetrical Waves;
  - the 13 Lab styles;
  - Off.

  Groove Bleed, Oscilloscope, Plain Bars, Anamorphic Flare, Glass Bars, Liquid Spline, Hexagonal Grid, Particle Swarm, Volumetric Particles, Analog Glitch, Aurora Borealis, Digital Bars and Ambient Cover now mean the Lab versions. Bottom Glass Bars is removed from Stream's picker.

```
Don't run adb install or any adb commands yourself — I install builds
manually. Just build, tell me when the build finishes successfully, and
stop there.

---

M-BOX STREAM — R6: VISUALIZER LAB STYLES IN VISUAL MODE

Reference (read it fully first): docs/design/visualizer-lab/index.html
— a working web version of all 13 styles. Port each style's look and
its audio reactions faithfully; the GLSL shaders in it are GLSL ES 3.0
and can be used almost as-is with OpenGL ES 3.0 on Android.

RULES: report only what tools showed you; never invent logcat lines,
frame rates or screenshots; NEEDS PHONE TEST for anything on the phone;
after each part assembleDebug and commit "R6 part N"; empty commit = not
done; paste the FULL final text of every file you create for Parts 1–2
and the shader sources you port. Stream :app only, except the one
approved additive core change in Part 1. No new third-party libraries.

==================================================================
PART 1 — ONE AUDIO FEATURE STREAM FOR ALL STYLES
==================================================================
Create com.mbox.stream.visualizer.AudioFeatures (data class) and an
AudioFeatureEngine (Hilt @Singleton) fed by the shared VisualizerManager:
- fft: FloatArray(256), log-spaced 30 Hz–16 kHz, 0..1 (like bands(256)
  in the reference), sensitivity applied;
- wave: FloatArray(1024), -1..1 time-domain samples;
- bass (20–150 Hz), mid (150–2000 Hz), treble (2 kHz+): attack 0.5 /
  release 0.12 smoothing per frame, as in the reference analyse();
- beat (Boolean this frame), pulse (1 on beat, ×0.9 per frame),
  glitch (1 on loud beat, ×0.9), bpm (median of beat intervals,
  60–200).
If VisualizerManager has no raw FFT / waveform output, add them
additively to core (new flows backed by Visualizer.getFft /
getWaveForm with captureSize 1024 at getMaxCaptureRate); change
nothing else in core and confirm m-Box Player still builds.
Between Visualizer updates (~10–20 per second) interpolate values per
frame so motion stays smooth at 60 fps.
Settings ▸ Visualizer: "Sensitivity" slider 0.3–2.5 (default 1.0).
Log once per second while VISUAL is shown, tag MBoxVis:
"features updates=<n> bass=<..> mid=<..> treble=<..> bpm=<..>".

==================================================================
PART 2 — THE STAGE AND THE RENDERERS
==================================================================
1. The VISUAL stage is the same square as the turntable deck (same
   position and size), with rounded corners 14 dp, clipped. The album
   art disc (current label, 30 % of the stage) stays in the centre on
   top for every style except Ambient Cover, Analog Glitch and Aurora.
2. Two renderers:
   a. Canvas styles (Compose Canvas / DrawScope): Plain Bars, Digital
      Bars, Glass Bars, Oscilloscope, Liquid Spline, Particle Swarm,
      Volumetric Particles, Ambient Cover.
   b. GL styles (one GLSurfaceView or TextureView with an OpenGL ES 3.0
      renderer, inside the stage via AndroidView, render-on-demand
      driven by Choreographer while VISUAL is visible): Hexagonal Grid,
      Analog Glitch, Anamorphic Flare, Aurora Borealis, Groovebleed.
      Upload fft as a 256×1 R8 texture each frame; uniforms uRes,
      uTime, uBass, uMid, uTreble, uBeat(pulse), uLevel, uGlitch, uP,
      uS exactly as in the reference. Groovebleed uses two
      framebuffers at half resolution (ping-pong) like the reference.
      If OpenGL ES 3.0 is missing, show the Canvas Plain Bars instead
      and log why.
3. Colours: uP = the Faceplate accent (gold by default, or the chosen
   accent), uS = the album art's dominant colour (Palette), falling
   back to mint #7FD3A8.
4. Stop all rendering when VISUAL isn't visible, the screen is off or
   the app is in the background (no battery drain).

==================================================================
PART 3 — PORT THE 13 STYLES
==================================================================
Port each from the reference, same name, same behaviour:
 1 Plain Bars — 64 mirrored rounded bars, accent→album-colour gradient
 2 Digital Bars — 32 LED columns × 22 segments, falling peak caps
 3 Glass Bars — diagonal frosted prisms, 1 px specular edge, red/blue
   fringes, blurred moving blobs behind (use RenderEffect blur on
   API 31+, a small scaled-up bitmap below)
 4 Oscilloscope — triggered waveform, phosphor trail, round graticule
 5 Liquid Spline — 3 Catmull-Rom layers over 32 nodes, mirrored
 6 Hexagonal Grid — shader (port as-is)
 7 Particle Swarm — 2,000 particles, curl-noise flow, burst on beat
   (keep allocation-free per frame; FloatArrays)
 8 Volumetric Particles — 1,000-point sphere + 500 drifting bokeh,
   depth sort, fog, drift at bpm
 9 Ambient Cover — the real album art large and blurred behind,
   slowly turning, the sharp art in the centre pulsing on beats
10 Analog Glitch — shader over a low-res source drawn from the album
   art + spectrum (port the reference's source drawing)
11 Anamorphic Flare — shader (port as-is)
12 Aurora Borealis — shader with simplex noise (port as-is)
13 Groovebleed — feedback shader + display pass (port as-is)
Keep the four working core ring styles (Circular Spectrum, Orbiting
Stardust, Acoustic Ripples, Symmetrical Waves) and Off. Remove Bottom
Glass Bars from Stream's picker. The picker shows the 18 entries in
this order: the 4 ring styles, the 13 Lab styles, Off; the selection
is remembered (DataStore).
For each style log once when selected:
"MBoxVis style=<id> renderer=<canvas|gl> stage=<w>x<h>".
Frame-time log every 5 s while VISUAL is shown:
"MBoxVis frame avg=<ms> worst=<ms> style=<id>" measured with
Choreographer timestamps (real values only).

FINAL REPORT: parts table with commit hashes; the AudioFeatures and
AudioFeatureEngine code; the GL renderer class; every ported shader;
which styles you could not port and why; any core change (diff) and
the m-Box Player build result; assembleDebug and assembleRelease
results; NEEDS PHONE TEST list; push command (and, if core changed,
remind me to run git submodule update --remote shared in m-Box
Player).
```

## Phone test after R6

1. Play a song and open VISUAL. Go through all 18 picker entries, giving each about 4 seconds. Every one should move with the music inside the deck square, with the art disc in the centre where it belongs.
2. Lock the screen for 10 seconds, then unlock. The visualizer should resume.
3. Send the recording plus a logcat filtered to `MBoxVis|MBoxStream|MBoxCrash`. The `frame avg / worst` lines show whether any style is too heavy for your phone.
