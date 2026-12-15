import os
import sys
import unittest
from datetime import datetime, timedelta, timezone

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
if SCRIPT_DIR not in sys.path:
    sys.path.insert(0, SCRIPT_DIR)

import sync_24h_football as sync_mod

VN_TZ = timezone(timedelta(hours=7))


class Sync24hFootballTest(unittest.TestCase):
    def test_parse_matches_filters_and_labels_correctly(self):
        now_vn = datetime(2026, 12, 15, 10, 0, tzinfo=VN_TZ)
        sample_html = """
        <article class="cate-24h-foot-box-sche-table">
          <div class="cate-24h-foot-home-sche-header">
            <h2>Lịch thi đấu</h2>
            <a href="/bong-da/lich-thi-dau-cup-c1-champions-league-c48a123.html" title="Lịch thi đấu Champions League">Xem thêm</a>
          </div>
          <ul>
            <li class="match-status-fixture">
              <time class="cate-24h-foot-home-sche-content__time">16/12 03:00</time>
              <span class="cate-24h-foot-home-sche-content__chanel">TV360</span>
              <div class="cate-24h-foot-home-sche-content__match--left"><figcaption>Arsenal</figcaption></div>
              <div class="cate-24h-foot-home-sche-content__match--right"><figcaption>Real Madrid</figcaption></div>
            </li>
          </ul>
        </article>

        <article class="cate-24h-foot-box-sche-table">
          <h2>Lịch thi đấu Cúp C1 Đông Nam Á</h2>
          <ul>
            <li class="match-status-fixture">
              <time class="cate-24h-foot-home-sche-content__time">15/12 19:30</time>
              <span class="cate-24h-foot-home-sche-content__chanel">TV360</span>
              <div class="cate-24h-foot-home-sche-content__match--left"><figcaption>Công An Hà Nội</figcaption></div>
              <div class="cate-24h-foot-home-sche-content__match--right"><figcaption>Svay Rieng</figcaption></div>
            </li>
          </ul>
        </article>

        <article class="cate-24h-foot-box-sche-table">
          <h2>Lịch thi đấu Hạng nhất Việt Nam</h2>
          <ul>
            <li class="match-status-played">
              <time class="cate-24h-foot-home-sche-content__time">15/12 16:00</time>
              <span class="cate-24h-foot-home-sche-content__chanel">FPT Play</span>
              <div class="cate-24h-foot-home-sche-content__match--left"><figcaption>Huế</figcaption></div>
              <div class="cate-24h-foot-home-sche-content__match--right"><figcaption>Lâm Đồng</figcaption></div>
              <span class="match-fs_a">1</span><span class="match-fs_b">0</span>
            </li>
          </ul>
        </article>

        <article class="cate-24h-foot-box-sche-table">
          <h2>U17 World Cup</h2>
          <ul>
            <li class="match-status-fixture">
              <time class="cate-24h-foot-home-sche-content__time">15/12 20:00</time>
              <span class="cate-24h-foot-home-sche-content__chanel">FPT Play</span>
              <div class="cate-24h-foot-home-sche-content__match--left"><figcaption>U17 Mali</figcaption></div>
              <div class="cate-24h-foot-home-sche-content__match--right"><figcaption>U17 Senegal</figcaption></div>
            </li>
          </ul>
        </article>

        <article class="cate-24h-foot-box-sche-table">
          <h2>Vòng loại U23 châu Á</h2>
          <ul>
            <li class="match-status-fixture">
              <time class="cate-24h-foot-home-sche-content__time">15/12 19:00</time>
              <span class="cate-24h-foot-home-sche-content__chanel"></span>
              <div class="cate-24h-foot-home-sche-content__match--left"><figcaption>U23 Việt Nam</figcaption></div>
              <div class="cate-24h-foot-home-sche-content__match--right"><figcaption>U23 Thái Lan</figcaption></div>
            </li>
          </ul>
        </article>

        <article class="cate-24h-foot-box-sche-table">
          <h2>Lịch thi đấu V-League</h2>
          <ul>
            <li class="match-status-playing">
              <time class="cate-24h-foot-home-sche-content__time">15/12 18:00</time>
              <span class="cate-24h-foot-home-sche-content__chanel">FPT Play, VTV5</span>
              <div class="cate-24h-foot-home-sche-content__match--left"><figcaption>Thép Xanh Nam Định</figcaption></div>
              <div class="cate-24h-foot-home-sche-content__match--right"><figcaption>Hà Nội</figcaption></div>
              <span class="match-fs_a">2</span><span class="match-fs_b">1</span>
            </li>
          </ul>
        </article>

        <article class="cate-24h-foot-box-sche-table">
          <h2>Ngoại hạng Anh</h2>
          <ul>
            <li class="match-status-fixture">
              <time class="cate-24h-foot-home-sche-content__time">16/12 02:30</time>
              <span class="cate-24h-foot-home-sche-content__chanel">FPT Play</span>
              <div class="cate-24h-foot-home-sche-content__match--left"><figcaption>Manchester United</figcaption></div>
              <div class="cate-24h-foot-home-sche-content__match--right"><figcaption>Chelsea</figcaption></div>
            </li>
            <li class="match-status-fixture">
              <time class="cate-24h-foot-home-sche-content__time">16/12 03:00</time>
              <span class="cate-24h-foot-home-sche-content__chanel">K+</span>
              <div class="cate-24h-foot-home-sche-content__match--left"><figcaption>Everton</figcaption></div>
              <div class="cate-24h-foot-home-sche-content__match--right"><figcaption>Brentford</figcaption></div>
            </li>
          </ul>
        </article>

        <table class="tablenewsscroll">
          <tr><td>Bundesliga 2</td></tr>
          <tr><td>15/12 19:00</td><td>Hamburger SV</td><td>vs</td><td>Schalke 04</td><td>TV360</td></tr>
          <tr><td>Europa League</td></tr>
          <tr><td>16/12 03:00</td><td>Anderlecht</td><td>vs</td><td>Hoffenheim</td><td>TV360</td></tr>
        </table>
        """

        matches = sync_mod.parse_matches(sample_html, now_vn=now_vn)
        by_pair = {(m["homeTeam"], m["awayTeam"]): m for m in matches}

        self.assertIn(("Arsenal", "Real Madrid"), by_pair)
        self.assertEqual(by_pair[("Arsenal", "Real Madrid")]["priorityRank"], 4)
        self.assertEqual(by_pair[("Arsenal", "Real Madrid")]["leagueCode"], "HOT")
        self.assertEqual(by_pair[("Arsenal", "Real Madrid")]["leagueLabel"], "C1")

        self.assertIn(("Công An Hà Nội", "Svay Rieng"), by_pair)
        self.assertEqual(by_pair[("Công An Hà Nội", "Svay Rieng")]["priorityRank"], 2)
        self.assertEqual(by_pair[("Công An Hà Nội", "Svay Rieng")]["leagueCode"], "VLEAGUE")
        self.assertEqual(by_pair[("Công An Hà Nội", "Svay Rieng")]["leagueLabel"], "C1 ĐNA")

        self.assertIn(("U23 Việt Nam", "U23 Thái Lan"), by_pair)
        self.assertEqual(by_pair[("U23 Việt Nam", "U23 Thái Lan")]["priorityRank"], 1)
        self.assertEqual(by_pair[("U23 Việt Nam", "U23 Thái Lan")]["leagueCode"], "VN_TEAM")
        self.assertEqual(by_pair[("U23 Việt Nam", "U23 Thái Lan")]["leagueLabel"], "U23 VN")

        self.assertIn(("Thép Xanh Nam Định", "Hà Nội"), by_pair)
        self.assertEqual(by_pair[("Thép Xanh Nam Định", "Hà Nội")]["status"], "LIVE")
        self.assertEqual(by_pair[("Thép Xanh Nam Định", "Hà Nội")]["scoreText"], "2-1")

        self.assertIn(("Manchester United", "Chelsea"), by_pair)
        self.assertEqual(by_pair[("Manchester United", "Chelsea")]["priorityRank"], 3)
        self.assertEqual(by_pair[("Manchester United", "Chelsea")]["leagueCode"], "EPL")
        self.assertEqual(by_pair[("Manchester United", "Chelsea")]["leagueLabel"], "NHA")

        # Dropped items
        self.assertNotIn(("Huế", "Lâm Đồng"), by_pair)
        self.assertNotIn(("U17 Mali", "U17 Senegal"), by_pair)
        self.assertNotIn(("Hamburger SV", "Schalke 04"), by_pair)
        self.assertNotIn(("Anderlecht", "Hoffenheim"), by_pair)
        self.assertNotIn(("Everton", "Brentford"), by_pair)

        # LIVE match first, then rank 1 -> 2 -> 3 -> 4
        self.assertEqual(matches[0]["homeTeam"], "Thép Xanh Nam Định")
        self.assertEqual(matches[1]["leagueCode"], "VN_TEAM")
        self.assertEqual(matches[2]["leagueCode"], "VLEAGUE")
        self.assertEqual(matches[3]["leagueCode"], "EPL")
        self.assertEqual(matches[4]["leagueCode"], "HOT")


if __name__ == "__main__":
    unittest.main()
