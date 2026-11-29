# m-Box Stream — Prompt R5a: a real turntable on Now Playing

*29 Nov 2026. Tharun's note: "check now playing picture: no turntable". Reference: a looping GIF of a DJ turntable spinning a record (Giphy, "Loop DJ" by Shing02: vinyl spinning on a direct-drive DJ deck).*

## What Now Playing shows today

In RECORD mode (recordings 29 Nov, builds f75683c and 65984ae) the record floats on its own: a dark disc with the album art as the label, spinning while playing. Missing:
- the deck (plinth);
- the platter;
- the tonearm;
- everything that makes it read as a turntable.

COVER shows only a thin edge of the record behind the art, and the time appears twice.

## The look to build

A **generic DJ turntable seen from above**, drawn in Faceplate colours.

The look is the classic direct-drive deck: square plinth, platter with a strobe-dot rim, S-shaped tonearm on the right, start/stop button bottom-left, pitch slider on the right. **No brand names, logos or wordmarks**, and not a copy of any one model.

```
┌──────────────────────────────────────────┐  plinth #17191B, 1 dp #2A2D30 edge,
│ ○ 33  ○ 45                         ◉──┐   │  radius 14, soft top highlight
│      ╭───────────────────╮         │  │   │  ◉ = tonearm pivot + counterweight
│    ╭─┤ · · · · · · · · · ├─╮       │  │   │  arm: S-curve, metal #CFCBC2
│    │ │   ╭───────────╮   │ │       │  ║   │  headshell #ECEAE4, stylus = accent
│    │ │   │  album    │   │ │      ╱   ║   │  pitch slider ║ (right edge)
│    │ │   │  art  ●   │   │ │  ◜──╱    ║   │
│    │ │   ╰───────────╯   │ │          ║   │
│    ╰─┤ · · · · · · · · · ├─╯              │  · = strobe dots on the platter rim
│      ╰───────────────────╯                │
│ [START·STOP]          ● (accent lamp)     │
└──────────────────────────────────────────┘
```

```
Don't run adb install or any adb commands yourself — I install builds
manually. Just build, tell me when the build finishes successfully, and
stop there.

---

M-BOX STREAM — R5a: A REAL TURNTABLE ON NOW PLAYING (RECORD MODE)

Today RECORD mode shows only a floating record. Build a turntable deck
around it, seen from directly above, drawn with Compose Canvas in
Faceplate colours. It is a GENERIC DJ turntable: no brand names, logos,
model numbers or text other than "33" and "45". Don't copy any real
model's exact layout.

RULES: report only what tools showed you; never invent logcat lines or
frame times; NEEDS PHONE TEST for the phone; assembleDebug and commit
after each part ("R5a part N"); empty commit = not done; paste the FULL
final text of the Turntable composable and the tonearm angle function.
:app only (core/ read-only; the core VinylStage stays as is — draw the
deck around it or in a new app composable that reuses it).

==================================================================
PART 1 — THE DECK (static parts)
==================================================================
Size: the deck is a square, width = screen width − 32 dp, centred,
in the same area the record uses today (above the title). Draw, back
to front:
1. Plinth: rounded rect, radius 14 dp, fill #17191B, 1 dp border
   #2A2D30, a soft 1-px highlight on the top edge (white 6 %), drop
   shadow 0 12 32 rgba(0,0,0,.5).
2. Platter: circle, diameter 78 % of the deck, centred slightly left
   (centre x = 44 % of width, y = 50 %), fill #141618, with a ring of
   ~72 small strobe dots on its rim (#3A3D41; every 4th dot slightly
   larger). A thin lighter rim line (#2A2D30).
3. Slipmat: circle 92 % of the platter, fill #0E0F10.
4. The record (existing vinyl + album-art label + spindle) on the
   slipmat, ~96 % of the slipmat.
5. Controls, all small and quiet:
   - bottom-left: START·STOP pill (mono 9 sp, #9A9C9F, 1 dp border);
   - top-left: two speed dots "33" "45" (mono 9 sp); "33" lit accent;
   - right edge: a vertical pitch slider track (2 dp, #2A2D30) with a
     small knob at centre;
   - a tiny accent "lamp" dot near the bottom-right corner, lit while
     playing.
6. Tonearm base on the right, near the top: a 22 dp disc #141618 with
   a #3A3D41 ring, a 8 dp #CFCBC2 pivot, and a counterweight (12×16 dp
   rounded rect, #CFCBC2) behind the pivot.

==================================================================
PART 2 — THE TONEARM (moving)
==================================================================
1. Shape: an S-curved arm (cubic path), 3.5 dp stroke #CFCBC2, from
   the pivot to a headshell (small rounded trapezoid #ECEAE4, 14×9 dp)
   with a 3 dp accent stylus dot under it.
2. Angle from progress: rest angle (arm parked off the record, beside
   the platter) when stopped; at 0 % the stylus sits on the outer
   groove; at 100 % it sits at the label edge. Interpolate linearly by
   playback position / duration. Write
     fun tonearmAngle(progress: Float, playing: Boolean): Float
   with unit tests for 0 %, 50 %, 100 % and stopped.
3. Motion:
   - play: arm swings from rest to the groove (450 ms,
     CubicBezierEasing(0.2,0,0,1)), then follows progress;
   - pause: arm lifts — draw it 6 % larger with a softer, offset
     shadow (250 ms) — and stays over the groove;
   - drag-seek: arm follows the seek position live;
   - new song: arm returns toward the outer groove (400 ms);
   - the record spins at 33⅓ rpm (1.8 s per turn) only while playing;
     on pause it slows to a stop over 600 ms (not an instant stop);
   - reduce motion (system setting): no swing/lift animation, positions
     only.
4. Progress arc: a dotted 2 dp arc on the record from the outer groove
   to the stylus (text #ECEAE4 at 22 %), the played part solid 2.5 dp
   accent.

==================================================================
PART 3 — VISUAL, COVER AND TIME
==================================================================
1. VISUAL mode: the deck fades to 0 and the existing visualizer ring
   shows as now (no change to the visualizer).
2. COVER mode: the square art (radius 6 dp, shadow 0 18 40
   rgba(0,0,0,.55)) on the left; the record slides out to the right
   behind it until ~45 % of the record shows, spinning while playing;
   420 ms in CubicBezierEasing(0.2,0,0,1), out (0.3,0,0.8,0.15).
3. Show the elapsed time ONCE: keep "0:24 / 4:10" beside the title,
   remove the times drawn inside the seek pill.
4. Landscape (B-031): deck on the left half, title/seek/controls on
   the right half; nothing off-screen.
5. Logs, tag MBoxStream: "tonearm angle=<deg> progress=<0..1>" once
   per second while RECORD is visible and playing.

FINAL REPORT: parts table with commit hashes, the full Turntable
composable, tonearmAngle + its tests, assembleDebug/assembleRelease
results, NEEDS PHONE TEST list, push command.
```

## Phone test after R5a

Record about 60 seconds.

1. **RECORD:**
   - The deck, platter, strobe dots and tonearm are visible.
   - Press play: the arm swings onto the record.
   - Pause: the arm lifts and the record slows to a stop.
   - Drag the seek bar: the arm follows.
2. **COVER:** about half the record shows behind the art.
3. **VISUAL:** the ring still moves.
4. **Landscape:** turn the phone. Nothing should go off screen.
5. **Time:** it shows only once.

Send the recording and the `MBoxStream` logcat with the `tonearm angle` lines.
