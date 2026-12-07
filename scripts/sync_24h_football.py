#!/usr/bin/env python3
"""
Fetches today & tomorrow football fixtures from 24h.com.vn,
keeps matches broadcast on TV360 / FPT / VTV (plus Vietnam national/youth teams),
prioritizes Tuyển VN -> V-League -> Ngoại hạng Anh -> HOT,
and writes remote/football.json for LichGiaDinhWidget.
"""

from __future__ import annotations

import hashlib
import html as html_lib
import json
import os
import re
import urllib.request
from datetime import datetime, timedelta, timezone
from html.parser import HTMLParser
from typing import List, Optional, Tuple

URL_24H = "https://www.24h.com.vn/bong-da/lich-thi-dau-bong-da-hom-nay-moi-nhat-c48a364371.html"
VN_TZ = timezone(timedelta(hours=7))


class ScheduleTableParser(HTMLParser):
    def __init__(self) -> None:
        super().__init__()
        self.in_target_table = False
        self.table_depth = 0
        self.in_tr = False
        self.in_td = False
        self.current_row: List[str] = []
        self.current_cell: List[str] = []
        self.rows: List[List[str]] = []

    def handle_starttag(self, tag: str, attrs: List[Tuple[str, Optional[str]]]) -> None:
        attr_dict = dict(attrs)
        if tag == "table":
            cls = attr_dict.get("class") or ""
            if "tablenewsscroll" in cls:
                self.in_target_table = True
                self.table_depth = 1
                return
            if self.in_target_table:
                self.table_depth += 1
        elif self.in_target_table:
            if tag == "tr":
                self.in_tr = True
                self.current_row = []
            elif tag == "td" and self.in_tr:
                self.in_td = True
                self.current_cell = []
            elif tag in ("p", "br") and self.in_td:
                self.current_cell.append(" ")

    def handle_endtag(self, tag: str) -> None:
        if tag == "table" and self.in_target_table:
            self.table_depth -= 1
            if self.table_depth <= 0:
                self.in_target_table = False
                self.table_depth = 0
        elif self.in_target_table:
            if tag == "td" and self.in_td:
                text = re.sub(r"\s+", " ", html_lib.unescape("".join(self.current_cell))).strip()
                self.current_row.append(text)
                self.in_td = False
            elif tag == "tr" and self.in_tr:
                if self.current_row:
                    self.rows.append(self.current_row)
                self.in_tr = False

    def handle_data(self, data: str) -> None:
        if self.in_td:
            self.current_cell.append(data)


def fetch_html(url: str) -> str:
    req = urllib.request.Request(
        url,
        headers={
            "User-Agent": (
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
            ),
            "Accept": "text/html,application/xhtml+xml,*/*",
            "Accept-Language": "vi-VN,vi;q=0.9,en;q=0.8",
        },
    )
    with urllib.request.urlopen(req, timeout=25) as resp:
        return resp.read().decode("utf-8", errors="replace")


def has_priority_channel(channel: str) -> bool:
    ch = channel.lower()
    return ("tv360" in ch) or ("fpt" in ch) or ("vtv" in ch)


def classify_match(league: str, home: str, away: str) -> Tuple[int, str, str]:
    lg_low = league.lower()
    teams_low = f"{home} {away}".lower()
    combined = f"{lg_low} {teams_low}"

    is_vleague = (
        "v-league" in lg_low
        or "v.league" in lg_low
        or "vđqg việt nam" in lg_low
        or "cúp quốc gia" in lg_low
    )
    is_vn_team = (
        not is_vleague
        and "hạng nhất" not in lg_low
        and (
            "việt nam" in teams_low
            or "vietnam" in teams_low
            or "đt việt nam" in lg_low
            or "tuyển việt nam" in lg_low
        )
    )
    if is_vn_team:
        return 1, "VN_TEAM", "ĐT VN"

    if is_vleague:
        return 2, "VLEAGUE", "V-League"

    if "ngoại hạng anh" in lg_low or "premier league" in lg_low:
        return 3, "EPL", "NHA"

    # 4. Các tuyển U (U23/U22/U21/U20/U19/U17, SEA Games)
    u_match = re.search(r"\bu(17|19|20|21|22|23)\b", combined)
    if u_match or "sea games" in lg_low:
        if "u17 world cup" in lg_low:
            label = "U17 WC"
        elif "sea games" in lg_low:
            label = "SEA Games"
        elif u_match:
            label = f"U{u_match.group(1)}"
        else:
            label = "Tuyển U"
        return 4, "HOT", label

    # 5. Cúp C1 châu Âu (UEFA Champions League)
    if "uefa champions league" in lg_low or (
        "cúp c1" in lg_low and "châu á" not in lg_low and "afc" not in lg_low
    ):
        return 5, "HOT", "C1"

    # 6. Trận HOT khác
    if "afc champions league" in lg_low or "cúp c1 châu á" in lg_low:
        label = "ACL"
    elif "europa league" in lg_low:
        label = "C2"
    elif "la liga" in lg_low or "tây ban nha" in lg_low:
        label = "LaLiga"
    elif "serie a" in lg_low or "italia" in lg_low:
        label = "Serie A"
    elif "bundesliga" in lg_low or "đức" in lg_low:
        label = "Bundesliga"
    elif "ligue 1" in lg_low or "pháp" in lg_low:
        label = "Ligue 1"
    else:
        short = re.split(r"\s*-\s*", league)[0].strip()
        label = short[:12] if short else "HOT"

    return 6, "HOT", label


def resolve_kickoff_ms(date_time_str: str, now_vn: datetime) -> Optional[int]:
    m = re.search(r"(\d{1,2})/(\d{1,2})\s+(\d{1,2}):(\d{2})", date_time_str)
    if not m:
        return None
    day, month, hour, minute = map(int, m.groups())
    year = now_vn.year
    if now_vn.month == 12 and month == 1:
        year += 1
    elif now_vn.month == 1 and month == 12:
        year -= 1
    try:
        dt = datetime(year, month, day, hour, minute, tzinfo=VN_TZ)
    except ValueError:
        return None
    return int(dt.timestamp() * 1000)


def parse_matches(html: str, now_vn: Optional[datetime] = None) -> List[dict]:
    if now_vn is None:
        now_vn = datetime.now(VN_TZ)

    today_start = now_vn.replace(hour=0, minute=0, second=0, microsecond=0)
    tomorrow_end = today_start + timedelta(days=2) - timedelta(seconds=1)
    win_start_ms = int(today_start.timestamp() * 1000)
    win_end_ms = int(tomorrow_end.timestamp() * 1000)
    now_ms = int(now_vn.timestamp() * 1000)

    parser = ScheduleTableParser()
    parser.feed(html)

    current_league = ""
    matches: List[dict] = []
    seen_ids = set()

    for row in parser.rows:
        if len(row) == 1:
            header = row[0].strip()
            if header:
                current_league = header
            continue

        if len(row) != 5:
            continue

        dt_str, home, score_raw, away, channel = row
        if not home or not away or dt_str.lower().startswith("thời gian"):
            continue

        kickoff_ms = resolve_kickoff_ms(dt_str, now_vn)
        if kickoff_ms is None or not (win_start_ms <= kickoff_ms <= win_end_ms):
            continue

        rank, code, label = classify_match(current_league, home, away)

        # Keep strictly TV360 / FPT / VTV broadcasts (or Vietnam national/youth teams)
        if not has_priority_channel(channel) and code != "VN_TEAM":
            continue

        score_clean = re.sub(r"\s+", "", score_raw)
        has_score = bool(re.match(r"^\d+-\d+$", score_clean))
        if has_score and kickoff_ms < now_ms - 115 * 60 * 1000:
            status = "FINISHED"
        elif has_score:
            status = "LIVE"
        elif kickoff_ms < now_ms - 125 * 60 * 1000:
            status = "FINISHED"
        else:
            status = "SCHEDULED"

        uid_seed = f"{kickoff_ms}_{home}_{away}"
        match_id = "24H_" + hashlib.md5(uid_seed.encode("utf-8")).hexdigest()[:10]
        if match_id in seen_ids:
            continue
        seen_ids.add(match_id)

        matches.append(
            {
                "id": match_id,
                "leagueCode": code,
                "leagueLabel": label,
                "homeTeam": home,
                "awayTeam": away,
                "kickoffMillis": kickoff_ms,
                "channel": channel,
                "status": status,
                "scoreText": score_clean if has_score else "",
                "priorityRank": rank,
                "isHot": True,
            }
        )

    matches.sort(
        key=lambda m: (
            0 if m["status"] == "LIVE" else (2 if m["status"] == "FINISHED" else 1),
            0 if has_priority_channel(m["channel"]) else 1,
            m["priorityRank"],
            m["kickoffMillis"],
        )
    )
    return matches


def main() -> None:
    now_vn = datetime.now(VN_TZ)
    raw_html = fetch_html(URL_24H)
    matches = parse_matches(raw_html, now_vn)

    repo_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    out_path = os.path.join(repo_root, "remote", "football.json")
    os.makedirs(os.path.dirname(out_path), exist_ok=True)

    payload = {
        "updatedAt": now_vn.strftime("%Y-%m-%d %H:%M:%S %z"),
        "source": URL_24H,
        "matches": matches,
    }
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(payload, f, ensure_ascii=False, indent=2)
        f.write("\n")

    print(f"Synced {len(matches)} matches from 24h.com.vn -> {out_path}")


if __name__ == "__main__":
    main()
