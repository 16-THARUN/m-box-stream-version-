"""The HTML report: duplicate groups, why they matched, which copy is kept, and songs to check."""

from __future__ import annotations

import html
from pathlib import Path

from .dedup import Group
from .model import Track

LAYER_TEXT = {"L1": "same song id", "L2": "same cleaned title and length", "L3": "AI text match", "L4": "same audio"}

CSS = """
:root{--bg:#0E0F10;--card:#141618;--line:#2A2D30;--text:#ECEAE4;--muted:#9A9C9F;--accent:#FFB000;--ok:#7FD3A8;--warn:#F2B35B}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--text);font:14px/1.5 system-ui,sans-serif}
.wrap{max-width:960px;margin:0 auto;padding:28px 16px 64px;display:grid;gap:20px}
h1{margin:0;font-size:32px;text-transform:uppercase;letter-spacing:-.01em}h1 span{color:var(--accent)}
.lbl{font:500 11px/1.3 ui-monospace,Menlo,monospace;letter-spacing:.12em;text-transform:uppercase;color:var(--muted)}
.stats{display:grid;grid-template-columns:repeat(auto-fit,minmax(140px,1fr));gap:1px;background:var(--line);border:1px solid var(--line);border-radius:6px;overflow:hidden}
.stat{background:var(--card);padding:12px 14px}.stat b{display:block;font-size:28px}
section{border:1px solid var(--line);border-radius:6px;background:var(--card);overflow:hidden}
section h2{margin:0;padding:10px 14px;font-size:14px;border-bottom:1px solid var(--line);display:flex;justify-content:space-between}
table{width:100%;border-collapse:collapse}td{padding:8px 14px;border-top:1px solid var(--line);vertical-align:top}
tr:first-child td{border-top:0}.keep td:first-child{color:var(--ok)}.drop{color:var(--muted)}.drop .t{text-decoration:line-through}
.mono{font:12px/1.4 ui-monospace,Menlo,monospace;color:var(--muted)}a{color:var(--accent)}
.tag{font:500 10px/1 ui-monospace,monospace;border:1px solid var(--warn);color:var(--warn);border-radius:99px;padding:3px 6px;margin-left:6px}
"""


def _row(t: Track, kept: bool) -> str:
    e = html.escape
    link = f'<a href="https://music.youtube.com/watch?v={e(t.videoId)}">{e(t.videoId)}</a>' if t.videoId else "—"
    dur = f"{int(t.durationMs // 60000)}:{int(t.durationMs // 1000 % 60):02d}" if t.durationMs else "—"
    why = LAYER_TEXT.get(t.dupLayer, "")
    sc = f" {t.dupScore:.2f}" if t.dupScore is not None else ""
    tag = f'<span class="tag">{e(t.versionTag)}</span>' if t.versionTag else ""
    return (f'<tr class="{"keep" if kept else "drop"}"><td>{"KEEP" if kept else "remove"}</td>'
            f'<td><span class="t">{e(t.title)}</span>{tag}<div class="mono">{e(t.artists)} · #{t.position} · {dur}</div></td>'
            f'<td class="mono">{link}</td><td class="mono">{e(t.dupLayer)} {e(why)}{sc}</td></tr>')


def write_report(path: str | Path, name: str, tracks: list[Track], groups: list[Group]) -> Path:
    e = html.escape
    removed = sum(1 for t in tracks if t.keep == "no")
    check = [t for t in tracks if t.matchStatus == "check"]
    notfound = [t for t in tracks if t.matchStatus == "notfound" or (not t.videoId)]
    versions = [t for t in tracks if t.versionTag]
    parts = [f"<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
             f"<title>{e(name)} · m-Box playlist report</title><style>{CSS}</style><div class=wrap>",
             f"<div class=lbl>m-Box playlist report</div><h1>{e(name)} <span>clean-up</span></h1>",
             "<div class=stats>"]
    for lab, val in (("Songs", len(tracks)), ("Duplicate groups", len(groups)), ("Removed in clean", removed),
                     ("Clean playlist", len(tracks) - removed), ("Check these", len(check)),
                     ("Not found", len(notfound)), ("Other versions", len(versions))):
        parts.append(f"<div class=stat><span class=lbl>{lab}</span><b>{val}</b></div>")
    parts.append("</div>")
    for g in groups:
        parts.append(f"<section><h2><span>{g.id} · {len(g.members)} songs</span><span class=lbl>"
                     f"{e(', '.join(sorted({g.layer.get(k, '') for k in g.members} - {''})))}</span></h2><table>")
        for k in g.members:
            parts.append(_row(tracks[k], k == g.keep))
        parts.append("</table></section>")
    if check:
        parts.append("<section><h2><span>Check these matches (score 0.55–0.80)</span></h2><table>")
        for t in check:
            parts.append(f"<tr><td>#{t.position}</td><td>{e(t.title)}<div class=mono>{e(t.artists)}</div></td>"
                         f"<td class=mono><a href='https://music.youtube.com/watch?v={e(t.videoId)}'>{e(t.videoId)}</a></td>"
                         f"<td class=mono>{t.matchScore:.2f}</td></tr>")
        parts.append("</table></section>")
    if notfound:
        parts.append("<section><h2><span>Not found on YouTube</span></h2><table>")
        for t in notfound:
            parts.append(f"<tr><td>#{t.position}</td><td>{e(t.title)}<div class=mono>{e(t.artists)}</div></td></tr>")
        parts.append("</table></section>")
    parts.append("</div>")
    path = Path(path)
    path.write_text("".join(parts), encoding="utf-8")
    return path
