"""Free-licence sector photos from Wikimedia Commons (refreshed weekly, linked — not stored).

For each job sector we ask Commons for a few landscape photos matching the queries below and keep
only files with a free licence (CC BY / CC BY-SA / CC0 / public domain / GODL-India). Logos, emblems,
seals, flags, maps and stamps are skipped so the app never looks like an official government app.
The phone loads the photo directly from Wikimedia and shows the credit; nothing is stored on our server.
"""
from __future__ import annotations

import html
import re

import requests

API = "https://commons.wikimedia.org/w/api.php"
UA = "GovJobRadar/1.0 (https://github.com/raviiist/govjob-radar; sector photos with credit)"

QUERIES = {
    "civil_services": ["North Block New Delhi", "Vidhana Soudha Bengaluru", "government office India"],
    "defence": ["Indian Army Republic Day parade", "Indian Navy ship", "Indian Air Force aircraft"],
    "police": ["Indian police parade", "Central Reserve Police Force parade"],
    "space_research": ["PSLV launch Sriharikota", "GSLV launch", "laboratory India scientist"],
    "railways": ["Vande Bharat Express", "Indian Railways locomotive", "Indian railway station"],
    "banking": ["Reserve Bank of India building", "bank branch India"],
    "ssc": ["examination hall India", "students writing exam India"],
    "psu": ["thermal power station India", "steel plant India", "oil refinery India"],
    "teaching": ["classroom India school", "school children India classroom"],
    "health": ["hospital India", "AIIMS New Delhi", "doctors India hospital"],
    "postal": ["India Post post office", "General Post Office Kolkata"],
    "judiciary": ["Supreme Court of India building", "High Court building India"],
    "engineering": ["bridge construction India", "dam India", "highway India"],
    "other": ["India Gate New Delhi", "Indian government building"],
}
FREE = re.compile(r"^(cc[- ]?by(-sa)?([- ][\d.]+)?|cc0|public domain|pd|godl|gfdl)", re.I)
SKIP = re.compile(r"minister|shri |prime minister|president|governor|chief justice|portrait|meets|inaugurat|logo|emblem|seal|flag|map|stamp|coat of arms|insignia|badge|symbol|icon|svg|diagram|chart",
                  re.I)
PER_SECTOR = 3


def _strip(s: str | None) -> str:
    return html.unescape(re.sub(r"<[^>]+>", "", s or "")).strip()


def search(session: requests.Session, query: str, limit: int = 12) -> list[dict]:
    r = session.get(API, params={
        "action": "query", "format": "json", "generator": "search", "gsrnamespace": 6,
        "gsrsearch": f"filetype:bitmap {query}", "gsrlimit": limit,
        "prop": "imageinfo", "iiprop": "url|size|extmetadata", "iiurlwidth": 900,
    }, timeout=30)
    r.raise_for_status()
    out = []
    for p in (r.json().get("query", {}).get("pages") or {}).values():
        info = (p.get("imageinfo") or [{}])[0]
        meta = info.get("extmetadata") or {}
        lic = _strip((meta.get("LicenseShortName") or {}).get("value"))
        title = p.get("title", "")
        w, h = info.get("width", 0), info.get("height", 0)
        if not info.get("thumburl") or not FREE.search(lic) or SKIP.search(title):
            continue
        if w < 900 or h == 0 or w / h < 1.2:            # landscape, reasonable size
            continue
        artist = _strip((meta.get("Artist") or {}).get("value"))[:60] or "Wikimedia Commons"
        out.append({"url": info["thumburl"], "credit": f"{artist} · {lic} · Wikimedia Commons",
                    "page": info.get("descriptionurl", ""), "title": title})
    return out


def collect(queries: dict[str, list[str]] = QUERIES) -> tuple[dict, list[str]]:
    """Returns ({sector: [photo,...]}, problems)."""
    s = requests.Session()
    s.headers["User-Agent"] = UA
    result, problems = {}, []
    for sector, qs in queries.items():
        picked, seen = [], set()
        for q in qs:
            if len(picked) >= PER_SECTOR:
                break
            try:
                for ph in search(s, q):
                    if ph["url"] not in seen:
                        seen.add(ph["url"])
                        picked.append(ph)
                        if len(picked) >= PER_SECTOR:
                            break
            except Exception as e:
                problems.append(f"{sector} / {q}: {type(e).__name__}: {str(e)[:120]}")
        if picked:
            result[sector] = picked
        else:
            problems.append(f"{sector}: no free-licence photo found")
    return result, problems
