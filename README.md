# m-Box Stream

A hi-res music player for Android featuring a tactile vinyl turntable faceplate, EBU R128 loudness levelling, OpenGL spectrum visualizers, and offline playlist management.

![Faceplate Overview](docs/screenshots/now_playing.png)
![Visualizers](docs/screenshots/visualizers.png)
![Playlist Import](docs/screenshots/import.png)

## Features
- **Tactile Turntable Faceplate:** Real-time 33/45 RPM motor control, pitch bend (±10%), tonearm dropping/rest animations, and START·STOP physics.
- **Loudness Normalization:** Integrated EBU R128 loudness meter and 5 ms look-ahead peak limiter for consistent volume across tracks.
- **OpenGL Spectrum Visualizers:** Real-time audio FFT visualization with multiple custom shader presets.
- **Smart Import & Clean-up:** Import playlists from YouTube, Spotify, or CSV files with Tharun's deduplication algorithm.
- **Synchronized Lyrics:** Live LRC lyric scrolling powered by LRCLIB with manual timing adjustment.
- **Offline & Cache Engine:** Background chunked downloads, local file playback, and configurable cache limits.

## Installation
Download the signed release APK from [GitHub Releases](https://github.com/mbox-stream/mbox-stream/releases).

## Build Instructions
1. Clone the repository:
   ```bash
   git clone https://github.com/mbox-stream/mbox-stream.git
   cd mbox-stream
   ```
2. Build debug APK:
   ```bash
   ./gradlew assembleDebug
   ```
3. Release build (requires `keystore.properties` in root project directory):
   ```bash
   ./gradlew assembleRelease
   ```

## Licence & Credits
- Released as free software under the [GNU General Public License v3.0](LICENSE).
- Playlist clean-up algorithm by Tharun.
- Uses [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) (GPL-3.0), [AndroidX Media3](https://developer.android.com/media/media3) (Apache-2.0), and [LRCLIB](https://lrclib.net).
- m-Box Stream is independent software and is not affiliated with YouTube, Google, or Spotify.
