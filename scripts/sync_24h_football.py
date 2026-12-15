#!/usr/bin/env python3
"""
Fetches today & tomorrow football fixtures from 24h.com.vn,
keeps ĐT VN / tuyển U VN (all matches), plus V-League 1 / Cúp QG / VN clubs in cups,
Ngoại hạng Anh (NHA), and UEFA Champions League (C1) broadcast on TV360 / FPT / VTV,
drops minor leagues and broken labels, and writes remote/football.json.
"""

from __future__ import annotations

import hashlib
import html as html_lib
import json
import os
import re
import time
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone
from html.parser import HTMLParser
from typing import List, Optional, Tuple

URL_24H = "https://www.24h.com.vn/bong-da/lich-thi-dau-bong-da-hom-nay-moi-nhat-c48a364371.html"
VN_TZ = timezone(timedelta(hours=7))

VN_CLUB_KEYWORDS = (
    "công an hà nội",
    "cahn",
    "thép xanh nam định",
    "nam định",
    "hà nội",
    "thể công",
    "viettel",
    "công an tp",
    "ca tp.hcm",
    "hải phòng",
    "bình dương",
    "thanh hóa",
    "sông lam nghệ an",
    "slna",
    "hoàng anh gia lai",
    "hagl",
    "shb đà nẵng",
    "hồng lĩnh hà tĩnh",
    "quảng nam",
    "bình định",
    "ninh bình",
    "pvf-cand",
)

EXCLUDED_COMPETITION_KEYWORDS = (
    "hạng nhất",
    "v.league 2",
    "v-league 2",
    "hạng nhì",
    "2. bundesliga",
    "bundesliga 2",
    "hạng 2 đức",
    "championship",
    "league one",
    "league two",
    "serie b",
    "la liga 2",
    "segunda",
    "ligue 2",
    "conference league",
    "cúp c3",
    "europa league",
    "nữ",
    "women",
)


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
    backoffs = [2, 5]
    last_err: Optional[Exception] = None
    for attempt in range(len(backoffs) + 1):
        try:
            with urllib.request.urlopen(req, timeout=25) as resp:
                return resp.read().decode("utf-8", errors="replace")
        except (urllib.error.URLError, TimeoutError, OSError) as err:
            last_err = err
            if attempt < len(backoffs):
                time.sleep(backoffs[attempt])
    assert last_err is not None
    raise last_err


def has_priority_channel(channel: str) -> bool:
    ch = channel.lower()
    return ("tv360" in ch) or ("fpt" in ch) or ("vtv" in ch)


def clean_league_title(raw: str) -> str:
    cleaned = re.sub(r"\s+", " ", html_lib.unescape(raw or "")).strip()
    prefixes = (
        r"lịch thi đấu",
        r"lịch phát sóng",
        r"trực tiếp",
        r"kết quả",
        r"bóng đá",
    )
    pattern = re.compile(r"^(?:" + "|".join(prefixes) + r")(?:\s+|$)", re.IGNORECASE)
    while True:
        updated = pattern.sub("", cleaned).strip(" :-•|")
        if updated == cleaned:
            break
        cleaned = updated
    return cleaned


def _contains_vn_club(teams_low: str) -> bool:
    return any(kw in teams_low for kw in VN_CLUB_KEYWORDS)


def classify_match(
    league: str,
    home: str,
    away: str,
    href_hint: str = "",
) -> Optional[Tuple[int, str, str, bool]]:
    """
    Returns (priorityRank, leagueCode, leagueLabel, isHot) or None to drop minor/irrelevant leagues.
    """
    cleaned_lg = clean_league_title(league)
    lg_low = cleaned_lg.lower()
    raw_lg_low = (league or "").lower()
    href_low = (href_hint or "").lower()
    combined_lg = f"{lg_low} {raw_lg_low} {href_low}".strip()
    teams_low = f"{home} {away}".lower()
    combined = f"{combined_lg} {teams_low}"

    is_vleague_or_cup = (
        "v-league" in combined_lg
        or "v.league" in combined_lg
        or "vđqg việt nam" in combined_lg
        or "cúp quốc gia" in combined_lg
        or "siêu cúp quốc gia" in combined_lg
    )
    is_hang_nhat = (
        "hạng nhất" in combined_lg
        or "v.league 2" in combined_lg
        or "v-league 2" in combined_lg
        or "hạng nhì" in combined_lg
    )

    # 1. Vietnam national / youth / women's teams (always kept, regardless of channel)
    is_vn_team = (
        not is_vleague_or_cup
        and not is_hang_nhat
        and (
            "việt nam" in teams_low
            or "vietnam" in teams_low
            or "đt việt nam" in combined_lg
            or "tuyển việt nam" in combined_lg
        )
    )
    if is_vn_team:
        u_match = re.search(r"\bu(17|19|20|22|23)\b", combined)
        if u_match:
            label = f"U{u_match.group(1)} VN"
        elif "nữ" in combined or "women" in combined:
            label = "Nữ VN"
        else:
            label = "ĐT VN"
        return 1, "VN_TEAM", label, True

    has_vn_club = _contains_vn_club(teams_low)

    # 2. Rank 2: V-League 1 / Cúp QG / VN clubs in ASEAN & AFC cups (check before generic C2 rejection)
    if (
        (
            "v-league" in combined_lg
            or "v.league" in combined_lg
            or "vđqg việt nam" in combined_lg
            or "v-league-1" in href_low
            or "vleague" in href_low
        )
        and not is_hang_nhat
    ):
        return 2, "VLEAGUE", "V-League", True

    if "cúp quốc gia" in combined_lg and (has_vn_club or "việt nam" in combined_lg):
        return 2, "VLEAGUE", "Cúp QG", True

    if ("đông nam á" in combined_lg or "asean club" in combined_lg or "shopee" in combined_lg) and has_vn_club:
        return 2, "VLEAGUE", "C1 ĐNA", True

    if ("afc" in combined_lg or "châu á" in combined_lg) and has_vn_club:
        return 2, "VLEAGUE", "ACL", True

    # 3. Explicitly reject minor & excluded competitions
    if any(kw in combined_lg for kw in EXCLUDED_COMPETITION_KEYWORDS):
        return None
    if "cúp c2" in combined_lg and "châu á" not in combined_lg and "afc" not in combined_lg:
        return None
    if re.search(r"\bu(17|18|19|20|21|22|23)\b", combined):
        return None

    # 4. Rank 3: Ngoại hạng Anh (English Premier League)
    if (
        "ngoại hạng anh" in combined_lg
        or "premier league" in combined_lg
        or "ngoai-hang-anh" in href_low
    ) and not any(
        bad in combined_lg
        for bad in (
            "scotland",
            "nga",
            "thái",
            "campuchia",
            "malaysia",
            "indonesia",
            "singapore",
            "hồng kông",
            "premier league 2",
            "hạng 2",
        )
    ):
        return 3, "EPL", "NHA", True

    # 5. Rank 4: UEFA Champions League (C1)
    if (
        "uefa champions league" in combined_lg
        or "champions league" in combined_lg
        or "cúp c1" in combined_lg
        or "cup-c1" in href_low
        or "champions-league" in href_low
    ) and not any(
        bad in combined_lg
        for bad in ("afc", "châu á", "đông nam á", "asean", "youth", "concacaf", "caf", "ofc")
    ):
        return 4, "HOT", "C1", True

    return None


def compact_priority_channel(channel: str) -> str:
    clean = re.sub(r"\s+", " ", channel).strip()
    if not clean:
        return ""
    parts = [p.strip() for p in re.split(r"[,;/]+", clean) if p.strip()]
    if len(parts) <= 1:
        return clean
    matched = [p for p in parts if has_priority_channel(p)]
    if matched:
        return ", ".join(dict.fromkeys(matched))
    return clean


def strip_html_text(fragment: str) -> str:
    text = re.sub(r"<[^>]+>", " ", fragment)
    return re.sub(r"\s+", " ", html_lib.unescape(text)).strip()


def extract_widget_entries(html: str) -> List[Tuple[str, str, str, str, str, str, str, str]]:
    """
    Parses <article class="cate-24h-foot-box-sche-table"> livescore blocks.
    Returns tuples: (league, dt_str, home, score_raw, away, channel, status_hint, href_hint)
    """
    entries: List[Tuple[str, str, str, str, str, str, str, str]] = []
    article_re = re.compile(
        r'<article\b[^>]*class="[^"]*\bcate-24h-foot-box-sche-table\b[^"]*"[^>]*>([\s\S]*?)</article>',
        re.IGNORECASE,
    )
    li_re = re.compile(r"<li\b([^>]*)>([\s\S]*?)</li>", re.IGNORECASE)

    for art_m in article_re.finditer(html):
        art_html = art_m.group(1)
        header_section = art_html.split("<ul", 1)[0]
        h2_m = re.search(r"<h2\b[^>]*>([\s\S]*?)</h2>", header_section, re.IGNORECASE)
        league_h2 = strip_html_text(h2_m.group(1)) if h2_m else ""

        href_parts: List[str] = []
        title_parts: List[str] = []
        for a_m in re.finditer(r"<a\b([^>]*)>([\s\S]*?)</a>", header_section, re.IGNORECASE):
            attrs_str = a_m.group(1)
            href_m = re.search(r'href\s*=\s*["\']([^"\']+)["\']', attrs_str, re.IGNORECASE)
            title_m = re.search(r'title\s*=\s*["\']([^"\']+)["\']', attrs_str, re.IGNORECASE)
            if href_m:
                href_parts.append(href_m.group(1))
            if title_m:
                title_parts.append(html_lib.unescape(title_m.group(1)).strip())
            inner_a = strip_html_text(a_m.group(2))
            if inner_a:
                title_parts.append(inner_a)

        league_candidates = [league_h2] + title_parts
        league = next(
            (cand for cand in league_candidates if clean_league_title(cand)),
            league_h2 or (title_parts[0] if title_parts else ""),
        )
        href_hint = " ".join(href_parts + title_parts)

        for li_m in li_re.finditer(art_html):
            li_attrs = li_m.group(1)
            li_html = li_m.group(2)

            cls_m = re.search(r'class="([^"]*)"', li_attrs, re.IGNORECASE)
            li_cls = (cls_m.group(1) if cls_m else "").lower()
            if "match-status-played" in li_cls or "end-match" in li_cls:
                status_hint = "FINISHED"
            elif "match-status-playing" in li_cls or "match-status-live" in li_cls:
                status_hint = "LIVE"
            elif "match-status-fixture" in li_cls:
                status_hint = "SCHEDULED"
            else:
                status_hint = ""

            time_m = re.search(
                r'<time\b[^>]*class="[^"]*cate-24h-foot-home-sche-content__time[^"]*"[^>]*>([\s\S]*?)</time>',
                li_html,
                re.IGNORECASE,
            )
            dt_str = strip_html_text(time_m.group(1)) if time_m else ""

            chan_m = re.search(
                r'<span\b[^>]*class="[^"]*cate-24h-foot-home-sche-content__chanel[^"]*"[^>]*>([\s\S]*?)</span>',
                li_html,
                re.IGNORECASE,
            )
            channel = strip_html_text(chan_m.group(1)) if chan_m else ""

            left_m = re.search(
                r"cate-24h-foot-home-sche-content__match--left[\s\S]*?<figcaption\b[^>]*>([\s\S]*?)</figcaption>",
                li_html,
                re.IGNORECASE,
            )
            home = strip_html_text(left_m.group(1)) if left_m else ""

            right_m = re.search(
                r"cate-24h-foot-home-sche-content__match--right[\s\S]*?<figcaption\b[^>]*>([\s\S]*?)</figcaption>",
                li_html,
                re.IGNORECASE,
            )
            away = strip_html_text(right_m.group(1)) if right_m else ""

            score_a_m = re.search(r"match-fs_a\b[^>]*>([\s\S]*?)</span>", li_html, re.IGNORECASE)
            score_b_m = re.search(r"match-fs_b\b[^>]*>([\s\S]*?)</span>", li_html, re.IGNORECASE)
            score_a = strip_html_text(score_a_m.group(1)) if score_a_m else ""
            score_b = strip_html_text(score_b_m.group(1)) if score_b_m else ""
            score_raw = f"{score_a}-{score_b}" if score_a.isdigit() and score_b.isdigit() else ""

            if dt_str and home and away:
                entries.append((league, dt_str, home, score_raw, away, channel, status_hint, href_hint))

    return entries


def normalize_team_key(name: str) -> str:
    return re.sub(r"\W+", "", name.lower())


def resolve_kickoff_ms(date_time_str: str, now_vn: datetime) -> Optional[int]:
    m_dmy_hm = re.search(r"(\d{1,2})/(\d{1,2})\s+(\d{1,2}):(\d{2})", date_time_str)
    m_hm_dmy = re.search(r"(\d{1,2}):(\d{2})\s+(\d{1,2})/(\d{1,2})", date_time_str)
    if m_dmy_hm:
        day, month, hour, minute = map(int, m_dmy_hm.groups())
    elif m_hm_dmy:
        hour, minute, day, month = map(int, m_hm_dmy.groups())
    else:
        return None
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

    raw_entries: List[Tuple[str, str, str, str, str, str, str, str]] = []
    # 1. Modern livescore widget (<article class="cate-24h-foot-box-sche-table">) first
    raw_entries.extend(extract_widget_entries(html))

    # 2. Article table (<table class="tablenewsscroll">)
    parser = ScheduleTableParser()
    parser.feed(html)
    current_league = ""
    for row in parser.rows:
        if len(row) == 1:
            header = row[0].strip()
            if header:
                current_league = header
            continue
        if len(row) != 5:
            continue
        dt_str, home, score_raw, away, channel = row
        raw_entries.append((current_league, dt_str, home, score_raw, away, channel, "", ""))

    matches: List[dict] = []
    seen_ids = set()
    seen_norm_keys = set()

    for league, dt_str, home, score_raw, away, channel, status_hint, href_hint in raw_entries:
        if not home or not away or dt_str.lower().startswith("thời gian"):
            continue

        kickoff_ms = resolve_kickoff_ms(dt_str, now_vn)
        if kickoff_ms is None or not (win_start_ms <= kickoff_ms <= win_end_ms):
            continue

        classified = classify_match(league, home, away, href_hint=href_hint)
        if classified is None:
            continue
        rank, code, label, is_hot = classified

        # Keep strictly TV360 / FPT / VTV broadcasts (or Vietnam national/youth teams)
        if not has_priority_channel(channel) and code != "VN_TEAM":
            continue

        clean_channel = compact_priority_channel(channel)
        score_clean = re.sub(r"\s+", "", score_raw)
        has_score = bool(re.match(r"^\d+-\d+$", score_clean))
        if status_hint in ("LIVE", "FINISHED", "SCHEDULED"):
            status = status_hint
        elif has_score and kickoff_ms < now_ms - 115 * 60 * 1000:
            status = "FINISHED"
        elif has_score:
            status = "LIVE"
        elif kickoff_ms < now_ms - 125 * 60 * 1000:
            status = "FINISHED"
        else:
            status = "SCHEDULED"

        norm_key = (kickoff_ms, normalize_team_key(home), normalize_team_key(away))
        uid_seed = f"{kickoff_ms}_{home}_{away}"
        match_id = "24H_" + hashlib.md5(uid_seed.encode("utf-8")).hexdigest()[:10]
        if match_id in seen_ids or norm_key in seen_norm_keys:
            continue
        seen_ids.add(match_id)
        seen_norm_keys.add(norm_key)

        matches.append(
            {
                "id": match_id,
                "leagueCode": code,
                "leagueLabel": label,
                "homeTeam": home,
                "awayTeam": away,
                "kickoffMillis": kickoff_ms,
                "channel": clean_channel,
                "status": status,
                "scoreText": score_clean if has_score else "",
                "priorityRank": rank,
                "isHot": is_hot,
            }
        )

    matches.sort(
        key=lambda m: (
            0 if m["status"] == "LIVE" else (2 if m["status"] == "FINISHED" else 1),
            m["priorityRank"],
            0 if has_priority_channel(m["channel"]) else 1,
            -m["kickoffMillis"] if m["status"] == "FINISHED" else m["kickoffMillis"],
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

