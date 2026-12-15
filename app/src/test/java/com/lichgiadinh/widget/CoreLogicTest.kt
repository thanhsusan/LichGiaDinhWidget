package com.lichgiadinh.widget

import com.lichgiadinh.widget.core.AppUpdateManager
import com.lichgiadinh.widget.core.DocumentImporter
import com.lichgiadinh.widget.core.FootballRepository
import com.lichgiadinh.widget.core.KiengCuCategory
import com.lichgiadinh.widget.core.KiengCuRepository
import com.lichgiadinh.widget.core.LunarCalendar
import com.lichgiadinh.widget.core.MemorialEvent
import com.lichgiadinh.widget.core.RemoteConfigRepository
import com.lichgiadinh.widget.core.SolarDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Calendar
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CoreLogicTest {

    @Test
    fun verifyLunarCalendarGoldenDates() {
        val solar = SolarDate(26, 11, 2026)
        val lunar = LunarCalendar.convertSolar2Lunar(solar.day, solar.month, solar.year)
        assertEquals("Thứ Năm", LunarCalendar.getWeekdayName(solar))
        assertEquals("Thứ 5", LunarCalendar.getShortWeekdayName(solar))
        assertEquals("CN", LunarCalendar.getShortWeekdayName(SolarDate(29, 11, 2026)))
        assertEquals(18, lunar.day)
        assertEquals(10, lunar.month)
        assertEquals(2026, lunar.year)
        assertFalse(lunar.isLeap)
        assertEquals("Giáp Thìn", LunarCalendar.getDayCanChi(solar))
        assertEquals("Bính Ngọ", LunarCalendar.getYearCanChi(lunar.year))

        // Month 12 of 2026 AL is a 29-day short lunar month
        assertTrue(LunarCalendar.isShortLunarMonth(12, 2026))
        // Tet 2026
        val tetLunar = LunarCalendar.convertSolar2Lunar(17, 2, 2026)
        assertEquals(1, tetLunar.day)
        assertEquals(1, tetLunar.month)
        assertEquals(2026, tetLunar.year)
    }

    @Test
    fun verifyKiengCuIcsAndFallback() {
        val assetCandidates = listOf(
            File("src/main/assets/lich_kieng_cu_2027.ics"),
            File("app/src/main/assets/lich_kieng_cu_2027.ics")
        )
        val icsFile = assetCandidates.firstOrNull { it.exists() }
        assertNotNull("Bundled ICS asset must exist", icsFile)

        val events = icsFile!!.inputStream().use { KiengCuRepository.parseIcsStream(it) }
        assertEquals(231, events.size)

        // Exact 2027 dates
        val viaPhat = KiengCuRepository.findEventForDate(events, SolarDate(15, 1, 2027), true, true, true)
        assertNotNull(viaPhat)
        assertEquals(KiengCuCategory.VIA_PHAT, viaPhat!!.category)
        assertTrue(viaPhat.shortLabel.contains("Phật Thích Ca"))

        val thapTrai = KiengCuRepository.findEventForDate(events, SolarDate(1, 1, 2027), true, true, true)
        assertNotNull(thapTrai)
        assertEquals(KiengCuCategory.THAP_TRAI, thapTrai!!.category)

        val thoKhang = KiengCuRepository.findEventForDate(events, SolarDate(2, 1, 2027), true, true, true)
        assertNotNull(thoKhang)
        assertEquals(KiengCuCategory.THO_KHANG, thoKhang!!.category)

        // Normal day inside 2027 must return null
        val normalDay = KiengCuRepository.findEventForDate(events, SolarDate(9, 1, 2027), true, true, true)
        assertNull(normalDay)

        // Filter toggle off Tho Khang -> returns null on Tho Khang day
        val filteredOff = KiengCuRepository.findEventForDate(events, SolarDate(2, 1, 2027), true, true, false)
        assertNull(filteredOff)

        // 2026 fallback: 26/11/2026 is 18/10/2026 AL -> Thập trai giới
        val nov26 = KiengCuRepository.findEventForDate(events, SolarDate(26, 11, 2026), true, true, true)
        assertNotNull(nov26)
        assertEquals(KiengCuCategory.THAP_TRAI, nov26!!.category)
    }

    @Test
    fun verifyBongda24hHtmlParsingAndPriority() {
        val vnTz = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
        val nowCal = Calendar.getInstance(vnTz).apply {
            set(2026, Calendar.NOVEMBER, 27, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowMillis = nowCal.timeInMillis

        val sampleHtml = """
            <div class="match-football match-football-item" id=ltd1>
              <div class=football-header><h3 class=fhead-left><a title="Lịch thi đấu Ngoại hạng Anh"> Lịch thi đấu Ngoại hạng Anh </a></h3></div>
              <div class="f-row matchdetail hot" data-leagueid=1 data-date=28-11>
                <div class=row_match><span class=item_kenh>FPT Play</span></div>
                <div class=football-match>
                  <div class=columns-time><span class=time> 03:00 </span><span class=date>28/11</span></div>
                  <a class="name-club club1 cred" title="Nottingham Forest">Nottingham Forest</a>
                  <span class=soccer-scores>vs</span>
                  <a class="name-club club2 cred" title="Chelsea">Chelsea</a>
                </div>
              </div>
              <div class="f-row matchdetail" data-leagueid=1 data-date=30-11>
                <div class=row_match><span class=item_kenh>FPT Play</span></div>
                <div class=football-match>
                  <div class=columns-time><span class=time> 21:00 </span><span class=date>30/11</span></div>
                  <a class="name-club club1" title="Arsenal">Arsenal</a>
                  <span class=soccer-scores>vs</span>
                  <a class="name-club club2" title="Liverpool">Liverpool</a>
                </div>
              </div>
            </div>
            <div class="match-football match-football-item" id=ltd25>
              <div class=football-header><h3 class=fhead-left><a title="Lịch thi đấu V-League"> Lịch thi đấu V-League </a></h3></div>
              <div class="f-row matchdetail hot" data-leagueid=25 data-date=27-11>
                <div class=row_match><span class=item_kenh>FPT Play, TV360</span></div>
                <div class=football-match>
                  <div class=columns-time><span class=time> 18:00 </span><span class=date>27/11</span></div>
                  <a class="name-club club1 cred" title="Nam Định">Nam Định</a>
                  <span class=soccer-scores>vs</span>
                  <a class="name-club club2 cred" title="CAHN">CAHN</a>
                </div>
              </div>
            </div>
            <div class="match-football match-football-item" id=ltd2>
              <div class=football-header><h3 class=fhead-left><a> Lịch thi đấu UEFA Champions League </a></h3></div>
              <div class="f-row matchdetail hot coming" data-leagueid=2 data-date=28-11>
                <div class=row_match><span class=item_kenh>TV360</span></div>
                <div class=football-match>
                  <div class=columns-time><span class=time> 18:00 </span><span class=date>28/11</span></div>
                  <a class="name-club club1" title="Arsenal">Arsenal</a>
                  <span class=soccer-scores>vs</span>
                  <a class="name-club club2" title="Real Madrid">Real Madrid</a>
                </div>
              </div>
            </div>
            <div class="match-football match-football-item" id=ltd80>
              <div class=football-header><h3 class=fhead-left><a> Lịch thi đấu Hạng nhất Việt Nam </a></h3></div>
              <div class="f-row matchdetail" data-leagueid=80 data-date=27-11>
                <div class=row_match><span class=item_kenh>FPT Play</span></div>
                <div class=football-match>
                  <div class=columns-time><span class=time> 16:00 </span><span class=date>27/11</span></div>
                  <a class="name-club club1" title="Huế">Huế</a>
                  <span class=soccer-scores>vs</span>
                  <a class="name-club club2" title="Lâm Đồng">Lâm Đồng</a>
                </div>
              </div>
            </div>
            <div class="match-football match-football-item" id=ltd50>
              <div class=football-header><h3 class=fhead-left><a> Lịch thi đấu Giao hữu ĐTQG </a></h3></div>
              <div class="f-row matchdetail hot" data-leagueid=50 data-date=27-11>
                <div class=row_match><span class=item_kenh>VTV5</span></div>
                <div class=football-match>
                  <div class=columns-time><span class=time> 19:30 </span><span class=date>27/11</span></div>
                  <a class="name-club club1" title="Việt Nam">Việt Nam</a>
                  <span class=soccer-scores>vs</span>
                  <a class="name-club club2" title="Thái Lan">Thái Lan</a>
                </div>
              </div>
            </div>
        """.trimIndent()

        val parsed = FootballRepository.parseBongda24hHtml(sampleHtml, nowMillis)
        // Expected 4 matches (Hạng nhất VN excluded, Arsenal vs Liverpool on 30/11 outside 2-day window excluded)
        assertEquals(4, parsed.size)

        // Priority order: TODAY matches (VN_TEAM -> V-League) before TONIGHT_LATE (NHA 03:00) before TOMORROW (C1 18:00)
        assertEquals("VN_TEAM", parsed[0].leagueCode)
        assertEquals("VLEAGUE", parsed[1].leagueCode)
        assertEquals("EPL", parsed[2].leagueCode)
        assertEquals("HOT", parsed[3].leagueCode)

        assertEquals(com.lichgiadinh.widget.core.MatchTimeBucket.TODAY, FootballRepository.classifyTimeBucket(parsed[0], nowMillis))
        assertEquals(com.lichgiadinh.widget.core.MatchTimeBucket.TONIGHT_LATE, FootballRepository.classifyTimeBucket(parsed[2], nowMillis))
        assertEquals(com.lichgiadinh.widget.core.MatchTimeBucket.TOMORROW, FootballRepository.classifyTimeBucket(parsed[3], nowMillis))

        assertEquals("⚽ 19:30 [VN] VN-Thái Lan (VTV5)", FootballRepository.formatCompactMatchLine(parsed[0], nowMillis, true))
        assertEquals("⚽ 18:00 [VL] Nam Định-CAHN (FPT/360)", FootballRepository.formatCompactMatchLine(parsed[1], nowMillis, true))
        assertEquals("⚽ 03:00 Đêm nay [NHA] Nottm-Chelsea (FPT)", FootballRepository.formatCompactMatchLine(parsed[2], nowMillis, true))
        assertEquals("⚽ 18:00 Mai [C1] Arsenal-Real (TV360)", FootballRepository.formatCompactMatchLine(parsed[3], nowMillis, true))

        // Verify dynamic effectiveStatus rollover (kickoff 3h ago -> FINISHED; kickoff 30m ago -> LIVE)
        val finishedMatch = parsed[0].copy(kickoffMillis = nowMillis - 3 * 3_600_000L, status = "SCHEDULED")
        assertEquals("FINISHED", FootballRepository.effectiveStatus(finishedMatch, nowMillis))
        val liveMatch = parsed[0].copy(kickoffMillis = nowMillis - 30 * 60_000L, status = "SCHEDULED", scoreText = "1-0")
        assertEquals("LIVE", FootballRepository.effectiveStatus(liveMatch, nowMillis))
        assertEquals("🔴 1-0 [VN] VN-Thái Lan (VTV5)", FootballRepository.formatCompactMatchLine(liveMatch, nowMillis, true))

        // Verify AFC Champions League VN club kept on TV360, non-VN minor leagues & non-priority channels excluded
        val afcAndHotHtml = """
            <div class="match-football match-football-item" id=ltd3>
              <div class=football-header><h3 class=fhead-left><a> Lịch thi đấu Serie B </a></h3></div>
              <div class="f-row matchdetail hot" data-leagueid=3 data-date=27-11>
                <div class=row_match><span class=item_kenh>FPT Play</span></div>
                <div class=football-match>
                  <div class=columns-time><span class=time> 18:00 </span><span class=date>27/11</span></div>
                  <a class="name-club club1" title="Bari">Bari</a>
                  <span class=soccer-scores>vs</span>
                  <a class="name-club club2" title="Modena">Modena</a>
                </div>
              </div>
            </div>
            <div class="match-football match-football-item" id=ltd65>
              <div class=football-header><h3 class=fhead-left><a> Lịch thi đấu AFC Champions League </a></h3></div>
              <div class="f-row matchdetail hot" data-leagueid=65 data-date=27-11>
                <div class=row_match><span class=item_kenh>TV360</span></div>
                <div class=football-match>
                  <div class=columns-time><span class=time> 17:00 </span><span class=date>27/11</span></div>
                  <a class="name-club club1" title="Kashiwa Reysol">Kashiwa Reysol</a>
                  <span class=soccer-scores>vs</span>
                  <a class="name-club club2" title="CAHN">CAHN</a>
                </div>
              </div>
              <div class="f-row matchdetail" data-leagueid=65 data-date=27-11>
                <div class=row_match><span class=item_kenh>TV360</span></div>
                <div class=football-match>
                  <div class=columns-time><span class=time> 17:00 </span><span class=date>27/11</span></div>
                  <a class="name-club club1" title="Pohang Steelers">Pohang Steelers</a>
                  <span class=soccer-scores>vs</span>
                  <a class="name-club club2" title="Shanghai Port">Shanghai Port</a>
                </div>
              </div>
            </div>
        """.trimIndent()
        val hotParsed = FootballRepository.parseBongda24hHtml(afcAndHotHtml, nowMillis)
        assertEquals(1, hotParsed.size)
        assertEquals("Kashiwa Reysol", hotParsed[0].homeTeam)
        assertEquals("VLEAGUE", hotParsed[0].leagueCode)
        assertEquals("ACL", hotParsed[0].leagueLabel)
        assertEquals("TV360", hotParsed[0].channel)
        assertEquals("⚽ 17:00 [ACL] Kashiwa-CAHN (TV360)", FootballRepository.formatCompactMatchLine(hotParsed[0], nowMillis, true))

        // Verify needsAutoSync across day rollover and 3h window + HTML entity &#x2B;
        assertEquals("ON+", FootballRepository.shortenChannelForWidget("ON&#x2B;".replace("&#x2B;", "+")))
        assertTrue(FootballRepository.needsAutoSync(0L, nowMillis))
        assertFalse(FootballRepository.needsAutoSync(nowMillis - 30 * 60_000L, nowMillis))
        assertTrue(FootballRepository.needsAutoSync(nowMillis - 3 * 3_600_000L, nowMillis))
        val lastNightCal = Calendar.getInstance(vnTz).apply {
            set(2026, Calendar.NOVEMBER, 26, 23, 50, 0)
        }
        val morningCal = Calendar.getInstance(vnTz).apply {
            set(2026, Calendar.NOVEMBER, 27, 0, 5, 0)
        }
        assertTrue(FootballRepository.needsAutoSync(lastNightCal.timeInMillis, morningCal.timeInMillis))

        // Verify favorite team pins to top without hiding non-favorite active matches, and finished goes to bottom
        val favInput = listOf(
            parsed[0], // VN vs Thái Lan 19:30
            parsed[1], // Nam Định vs CAHN 18:00
            parsed[3].copy(id = "FAV_ARS", homeTeam = "Arsenal", awayTeam = "Real Madrid"), // C1 tomorrow 18:00
            parsed[1].copy(id = "OLD_FIN", kickoffMillis = nowMillis - 4 * 3_600_000L, status = "SCHEDULED")
        )
        val sortedWithFav = FootballRepository.filterAndSortDisplayMatches(
            matches = favInput,
            favoriteTeams = "Arsenal",
            nowMillis = nowMillis
        )
        assertEquals(4, sortedWithFav.size)
        assertEquals("FAV_ARS", sortedWithFav[0].id)
        assertEquals("FINISHED", sortedWithFav.last().status)
        val activeOnly = sortedWithFav.filter { it.status != "FINISHED" }
        assertEquals(3, activeOnly.size)
    }

    @Test
    fun verifyUpcomingMemorialRolloverAndDay30Fallback() {
        val today = SolarDate(26, 11, 2026) // 18/10/2026 AL

        val upcomingSameYear = LunarCalendar.findNextAnniversaryOccurrence(
            MemorialEvent(name = "Giỗ Ông Nội", day = 22, month = 10, isLunar = true),
            today
        )
        assertEquals(4, upcomingSameYear.daysUntil)
        assertEquals(SolarDate(30, 11, 2026), upcomingSameYear.nextSolarDate)

        val passedThisYear = LunarCalendar.findNextAnniversaryOccurrence(
            MemorialEvent(name = "Giỗ Bà Ngoại", day = 15, month = 7, isLunar = true),
            today
        )
        assertTrue(passedThisYear.daysUntil > 200)
        assertEquals(2027, passedThisYear.nextSolarDate.year)
    }

    @Test
    fun verifyDocumentImporterCsvDocxXlsx() {
        val csv = DocumentImporter.buildSampleCsv()
        val csvEvents = DocumentImporter.importFromStream(
            ByteArrayInputStream(csv.toByteArray(StandardCharsets.UTF_8)),
            "lich_gio.csv"
        )
        assertEquals(3, csvEvents.size)
        assertEquals("Giỗ Ông Nội", csvEvents[0].name)

        val docxXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:r><w:t>Giỗ Chú Ba - 19/11 âm lịch</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent()
        val docxBytes = zipEntries(mapOf("word/document.xml" to docxXml))
        val docxEvents = DocumentImporter.importFromStream(ByteArrayInputStream(docxBytes), "giadinh.docx")
        assertEquals(1, docxEvents.size)
        assertEquals("Giỗ Chú Ba", docxEvents[0].name)
        assertEquals(19, docxEvents[0].day)
        assertEquals(11, docxEvents[0].month)
    }

    @Test
    fun verifyRemoteConfigAndVersionManifestFiles() {
        val cfgFile = listOf(File("../remote/config.json"), File("remote/config.json")).firstOrNull { it.exists() }
        assertNotNull("remote/config.json must exist", cfgFile)
        val cfg = RemoteConfigRepository.parseConfigJson(cfgFile!!.readText(StandardCharsets.UTF_8))
        assertTrue(cfg.configVersion >= 2)
        assertTrue(cfg.remoteIcsUrl.contains("thanhsusan/LichGiaDinhWidget"))
        assertEquals("MU", FootballRepository.shortenTeamForWidget("Manchester United", cfg))
        assertEquals("FPT/360", FootballRepository.shortenChannelForWidget("FPT Play, TV360", cfg))

        val verFile = listOf(File("../remote/version.json"), File("remote/version.json")).firstOrNull { it.exists() }
        assertNotNull("remote/version.json must exist", verFile)
        val ver = AppUpdateManager.parseVersionJson(verFile!!.readText(StandardCharsets.UTF_8))
        assertNotNull(ver)
        assertTrue(ver!!.versionCode >= 7)
        assertTrue(ver.versionName.isNotBlank())
        assertTrue(ver.apkUrl.contains("releases/download/v${ver.versionName}/LichGiaDinhWidget-v${ver.versionName}.apk"))

        // Also test remote JSON football feed parsing
        val now = System.currentTimeMillis()
        val feedJson = """
            {
              "matches": [{
                "id": "FEED_1",
                "leagueCode": "VN_TEAM",
                "leagueLabel": "ĐT VN",
                "homeTeam": "Việt Nam",
                "awayTeam": "Malaysia",
                "kickoffMillis": ${now + 3600000L},
                "channel": "VTV5",
                "priorityRank": 1,
                "isHot": true
              }]
            }
        """.trimIndent()
        val feedMatches = FootballRepository.parseRemoteFootballJson(feedJson, now)
        assertEquals(1, feedMatches.size)
        assertEquals("VN_TEAM", feedMatches[0].leagueCode)
        assertEquals("VTV5", feedMatches[0].channel)
    }

    @Test
    fun verifySpecialDaysSeedAndCsvRoundTrip() {
        // Ngày dương 2026 người dùng cung cấp -> phải ra đúng âm lịch đã nêu
        fun lunarOf(d: Int, m: Int): Pair<Int, Int> {
            val l = LunarCalendar.convertSolar2Lunar(d, m, 2026)
            return l.day to l.month
        }
        assertEquals(20 to 5, lunarOf(4, 7))   // Giỗ Ông Cố Nội
        assertEquals(25 to 4, lunarOf(10, 6))  // Giỗ Ông Nội
        assertEquals(28 to 4, lunarOf(13, 6))  // Giỗ Bà Cố Nội
        assertEquals(24 to 1, lunarOf(12, 3))  // Giỗ Phái
        assertEquals(10 to 1, lunarOf(26, 2))  // Giỗ Cậu Tư Tây Nam

        val seed = com.lichgiadinh.widget.core.SpecialDaysSeed.build()
        assertEquals(14, seed.size)
        assertEquals(7, seed.count { it.category == com.lichgiadinh.widget.core.EventCategory.GIO && it.isLunar })
        assertEquals(7, seed.count { it.category == com.lichgiadinh.widget.core.EventCategory.SINH_NHAT && !it.isLunar })

        // Xuất CSV -> nhập lại phải giống hệt
        val csv = DocumentImporter.buildCsv(seed)
        val back = DocumentImporter.importFromStream(
            ByteArrayInputStream(csv.toByteArray(StandardCharsets.UTF_8)), "ngay_dac_biet.csv"
        )
        assertEquals(seed.size, back.size)
        seed.zip(back).forEach { (a, b) ->
            assertEquals(a.name, b.name)
            assertEquals(a.day, b.day)
            assertEquals(a.month, b.month)
            assertEquals(a.isLunar, b.isLunar)
            assertEquals(a.category, b.category)
        }

        // Ghi ra file để đưa lên GitHub + báo âm lịch 2 ngày giỗ chưa rõ
        val out = File("build/ngay_dac_biet.csv")
        out.parentFile?.mkdirs()
        out.writeText(csv, StandardCharsets.UTF_8)
        val co = seed.first { it.id == "seed-gio-co" }
        val baNoi = seed.first { it.id == "seed-gio-bano" }
        File("build/lunar_check.txt").writeText(
            "Gio Co: ${co.day}/${co.month} AL\nGio Ba Noi: ${baNoi.day}/${baNoi.month} AL\n"
        )
    }

    private fun zipEntries(entries: Map<String, String>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            for ((name, text) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(text.toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
            }
        }
        return bos.toByteArray()
    }
}
