"""Reading playlists from YouTube, YouTube Music and Spotify (needs the internet)."""

from __future__ import annotations

import os
import re
from pathlib import Path

from .csv_import import read_any_csv
from .model import Track

_LIST = re.compile(r"[?&]list=([A-Za-z0-9_-]+)")
_SPOTIFY = re.compile(r"open\.spotify\.com/playlist/([A-Za-z0-9]{22})|spotify:playlist:([A-Za-z0-9]{22})")


def load(source: str) -> tuple[str, list[Track]]:
    """Return (playlist name, tracks) for a file path, a YouTube/YT Music link or a Spotify link."""
    p = Path(source)
    if p.exists():
        return p.stem, read_any_csv(p)
    if _SPOTIFY.search(source):
        return load_spotify(source)
    if _LIST.search(source):
        return load_youtube(source)
    raise ValueError(f"Not a file or a playlist link I know: {source}")


def _artists_of(item) -> str:
    arts = item.get("artists") or []
    names = [a.get("name", "") for a in arts if a and a.get("name")]
    return "; ".join(names)


def load_youtube(url: str) -> tuple[str, list[Track]]:
    """YouTube Music link: ytmusicapi (has artists, album, duration). Plain YouTube: yt-dlp flat list."""
    list_id = _LIST.search(url).group(1)
    if "music.youtube.com" in url or list_id.startswith(("OLAK5", "VL", "RDCLAK")):
        try:
            return _load_ytmusic(list_id)
        except Exception:  # fall back to yt-dlp
            pass
    return _load_ytdlp(f"https://www.youtube.com/playlist?list={list_id}")


def _load_ytmusic(list_id: str) -> tuple[str, list[Track]]:
    from ytmusicapi import YTMusic
    pl = YTMusic().get_playlist(list_id, limit=None)
    out = []
    for it in pl.get("tracks", []):
        vid = it.get("videoId") or ""
        if not vid:
            continue
        secs = it.get("duration_seconds")
        out.append(Track(
            position=len(out) + 1, title=it.get("title", ""), artists=_artists_of(it),
            album=(it.get("album") or {}).get("name", "") if it.get("album") else "",
            durationMs=int(secs * 1000) if secs else None,
            sourceUrl=f"https://music.youtube.com/watch?v={vid}", sourceId=vid,
            videoId=vid, matchStatus="source", matchScore=1.0))
    return pl.get("title") or list_id, out


def _load_ytdlp(url: str) -> tuple[str, list[Track]]:
    from yt_dlp import YoutubeDL
    with YoutubeDL({"extract_flat": "in_playlist", "quiet": True, "skip_download": True}) as y:
        info = y.extract_info(url, download=False)
    out = []
    for e in info.get("entries") or []:
        vid = e.get("id") or ""
        if len(vid) != 11:
            continue
        dur = e.get("duration")
        out.append(Track(
            position=len(out) + 1, title=e.get("title") or "",
            artists=e.get("channel") or e.get("uploader") or "",
            durationMs=int(dur * 1000) if dur else None,
            sourceUrl=f"https://www.youtube.com/watch?v={vid}", sourceId=vid,
            videoId=vid, matchStatus="source", matchScore=1.0))
    return info.get("title") or "playlist", out


def load_spotify(url: str) -> tuple[str, list[Track]]:
    """Your own Spotify developer app (Client ID in SPOTIPY_CLIENT_ID, redirect in SPOTIPY_REDIRECT_URI).

    Spotify limits developer apps (Premium, one Client ID, five users), so this is for your own account.
    For anyone else: export the playlist to CSV and import the file.
    """
    try:
        import spotipy
        from spotipy.oauth2 import SpotifyPKCE
    except ImportError as e:
        raise SystemExit("Spotify needs: pip install 'mbox-playlist[spotify]'  (or export the playlist to CSV)") from e
    if not os.environ.get("SPOTIPY_CLIENT_ID"):
        raise SystemExit("Set SPOTIPY_CLIENT_ID (your own Spotify developer app) and SPOTIPY_REDIRECT_URI, "
                         "or export the playlist to CSV and import the file.")
    m = _SPOTIFY.search(url)
    pid = m.group(1) or m.group(2)
    sp = spotipy.Spotify(auth_manager=SpotifyPKCE(scope="playlist-read-private playlist-read-collaborative",
                                                  open_browser=True))
    meta = sp.playlist(pid, fields="name")
    out: list[Track] = []
    offset = 0
    while True:
        # Spotify renamed /tracks to /items in 2026; call it directly so old spotipy versions still work.
        page = sp._get(f"playlists/{pid}/items", limit=100, offset=offset)
        for it in page.get("items", []):
            tr = it.get("item") or it.get("track") or {}
            if not tr or tr.get("type") not in (None, "track"):
                continue
            out.append(Track(
                position=len(out) + 1, title=tr.get("name", ""), artists=_artists_of(tr),
                album=(tr.get("album") or {}).get("name", ""), durationMs=tr.get("duration_ms"),
                isrc=((tr.get("external_ids") or {}).get("isrc") or "").upper(),
                sourceUrl=(tr.get("external_urls") or {}).get("spotify", ""), sourceId=tr.get("id") or ""))
        if not page.get("next"):
            break
        offset += 100
    return meta.get("name") or pid, out
