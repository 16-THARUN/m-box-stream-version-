# Privacy Policy — m-Box Stream

**Last updated:** 15 December 2026

m-Box Stream is free software built with privacy as a primary feature.

### 1. No Accounts, No Analytics, No Ads
- **No User Account:** You do not need an account to use m-Box Stream.
- **No Analytics / Telemetry:** The app does not collect, track, or report usage statistics, crash logs, or diagnostic data to any external server.
- **No Ads:** The app contains no advertisements or tracking SDKs.

### 2. Network Requests & Data Sources
m-Box Stream sends network requests only to fulfill media playback, metadata, artwork, and lyrics requests:
- **YouTube / YouTube Music:** Requests are made via the open-source NewPipeExtractor library directly to public YouTube endpoints without logging in.
- **Spotify Public Endpoints:** Read-only requests for playlist importing are sent directly to Spotify's public web player endpoints.
- **Lyrics:** Synchronized and plain lyrics are fetched directly from [LRCLIB](https://lrclib.net).
- **Artwork:** Album covers and thumbnails are downloaded directly from YouTube (`i.ytimg.com`) or Spotify CDNs.

### 3. On-Device Storage
- All your personal app data — including playlists, liked tracks, playback history, audio cache, and loudness measurements — remains strictly on your phone.
- If you provide an optional Spotify Client ID, it is stored locally on your device in protected app storage.

### 4. Third-Party Services
m-Box Stream is not affiliated with, endorsed by, or sponsored by YouTube, Google, Spotify, or LRCLIB.
