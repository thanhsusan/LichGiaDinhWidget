package com.lichgiadinh.widget.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Fetches and prioritizes upcoming matches for Today and Tomorrow (2-day window)
 * from Remote Config's JSON feed (24h.com.vn via GitHub Actions) or bongda24h.vn fallback.
 * Prioritizes Tuyển VN -> V-League/VN Clubs -> Ngoại hạng Anh -> UEFA Champions League (C1)
 * on Vietnamese broadcast channels (TV360, FPT, VTV).
 */
object FootballRepository {

    private const val DEFAULT_BONGDA24H_URL = "https://bongda24h.vn/bong-da/lich-thi-dau.html"
    private val VN_TZ: TimeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val MATCH_DURATION_WINDOW_MS = 125 * 60_000L
    private const val TONIGHT_LATE_CUTOFF_MIN = 330 // 05:30 AM next day VN time

    private val LEAGUE_BLOCK_REGEX = Regex(
        """<div[^>]*class=["']?match-football[^"']*["']?[^>]*id=["']?ltd(\d+)["']?[^>]*>""",
        RegexOption.IGNORE_CASE
    )
    private val LEAGUE_TITLE_REGEX = Regex(
        """<h3[^>]*class=["']?fhead-left["']?[^>]*>.*?<a[^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val MATCH_ROW_REGEX = Regex(
        """<div[^>]*class=["']f-row matchdetail([^"']*)["'][^>]*data-leagueid=["']?(\d+)["']?[^>]*data-date=["']?(\d{1,2}-\d{1,2})["']?[^>]*>""",
        RegexOption.IGNORE_CASE
    )
    private val CHANNEL_PRIMARY_REGEX = Regex(
        """<span[^>]*class=["']?item_kenh["']?[^>]*>(.*?)</span>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val CHANNEL_ALT_REGEX = Regex(
        """<div[^>]*class=["']item-other3 f-tv[^"']*["'][^>]*>\s*<span[^>]*>(.*?)</span>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val TIME_REGEX = Regex(
        """<span[^>]*class=["']?time["']?[^>]*>\s*(\d{1,2}:\d{2})\s*</span>""",
        RegexOption.IGNORE_CASE
    )
    private val DATE_REGEX = Regex(
        """<span[^>]*class=["']?date["']?[^>]*>\s*(\d{1,2}/\d{1,2})\s*</span>""",
        RegexOption.IGNORE_CASE
    )
    private val CLUB1_REGEX = Regex(
        """<a[^>]*class=["']name-club club1[^"']*["'][^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val CLUB2_REGEX = Regex(
        """<a[^>]*class=["']name-club club2[^"']*["'][^>]*>(.*?)</a>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val TITLE_ATTR_REGEX = Regex(
        """title=(?:"([^"]+)"|'([^']+)'|([^\s>]+))""",
        RegexOption.IGNORE_CASE
    )
    private val SCORE_REGEX = Regex(
        """<span[^>]*class=["']?soccer-scores["']?[^>]*>(.*?)</span>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    private val VN_CLUB_KEYWORDS = listOf(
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
        "pvf-cand"
    )

    private val EXCLUDED_COMPETITION_KEYWORDS = listOf(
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
        "women"
    )

    private val YOUTH_TEAM_REGEX = Regex("""\bu(17|18|19|20|21|22|23)\b""", RegexOption.IGNORE_CASE)

    private val TEAM_SHORT_MAP = mapOf(
        "Nottingham Forest" to "Nottm",
        "Manchester United" to "MU",
        "Man United" to "MU",
        "Manchester City" to "MC",
        "Man City" to "MC",
        "Tottenham Hotspur" to "Spurs",
        "Tottenham" to "Spurs",
        "Wolverhampton Wanderers" to "Wolves",
        "Wolverhampton" to "Wolves",
        "Brighton & Hove Albion" to "Brighton",
        "Brighton" to "Brighton",
        "West Ham United" to "West Ham",
        "Newcastle United" to "Newcastle",
        "Newcastle Jets" to "Newcastle Jets",
        "AFC Bournemouth" to "Bournemouth",
        "Leeds United" to "Leeds",
        "Coventry City" to "Coventry",
        "Crystal Palace" to "Palace",
        "Aston Villa" to "Villa",
        "Leicester City" to "Leicester",
        "Ipswich Town" to "Ipswich",
        "Hull City" to "Hull",
        "Paris Saint-Germain" to "PSG",
        "Borussia Dortmund" to "Dortmund",
        "Borussia M'gladbach" to "M'gladbach",
        "Bayern Munich" to "Bayern",
        "Bayer 04 Leverkusen" to "Leverkusen",
        "Bayer Leverkusen" to "Leverkusen",
        "Atlético de Madrid" to "Atletico",
        "Atletico Madrid" to "Atletico",
        "Real Madrid" to "Real",
        "Barcelona" to "Barca",
        "FC Barcelona" to "Barca",
        "Inter Milan" to "Inter",
        "AC Milan" to "Milan",
        "Kashiwa Reysol" to "Kashiwa",
        "Persib Bandung" to "Persib",
        "Pohang Steelers" to "Pohang",
        "Shanghai Port" to "Shanghai",
        "Vissel Kobe" to "Vissel",
        "Công An Hà Nội" to "CAHN",
        "Công An TP Hồ Chí Minh" to "CA HCM",
        "CA TP.HCM" to "CA HCM",
        "Thép Xanh Nam Định" to "Nam Định",
        "Thể Công - Viettel" to "Viettel",
        "Sông Lam Nghệ An" to "SLNA",
        "Hoàng Anh Gia Lai" to "HAGL",
        "Becamex Bình Dương" to "Bình Dương",
        "Đông Á Thanh Hóa" to "Thanh Hóa",
        "Hồng Lĩnh Hà Tĩnh" to "Hà Tĩnh",
        "SHB Đà Nẵng" to "Đà Nẵng",
        "Việt Nam" to "VN",
        "U23 Việt Nam" to "U23 VN",
        "U22 Việt Nam" to "U22 VN"
    )

    fun isNetworkAvailable(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun needsAutoSync(
        lastSyncMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        maxAgeMillis: Long = 3 * 3_600_000L
    ): Boolean {
        if (lastSyncMillis <= 0L) return true
        if (nowMillis - lastSyncMillis >= maxAgeMillis) return true
        val lastCal = Calendar.getInstance(VN_TZ).apply { timeInMillis = lastSyncMillis }
        val nowCal = Calendar.getInstance(VN_TZ).apply { timeInMillis = nowMillis }
        return lastCal.get(Calendar.YEAR) != nowCal.get(Calendar.YEAR) ||
            lastCal.get(Calendar.DAY_OF_YEAR) != nowCal.get(Calendar.DAY_OF_YEAR)
    }

    fun hasPriorityBroadcastChannel(channel: String): Boolean {
        if (channel.isBlank()) return false
        val lower = channel.lowercase(Locale.ROOT)
        return lower.contains("tv360") || lower.contains("fpt") || lower.contains("vtv")
    }

    fun effectiveStatus(match: FootballMatch, nowMillis: Long = System.currentTimeMillis()): String {
        return when {
            match.status == "FINISHED" || nowMillis >= match.kickoffMillis + MATCH_DURATION_WINDOW_MS -> "FINISHED"
            match.status == "LIVE" || nowMillis in match.kickoffMillis until (match.kickoffMillis + MATCH_DURATION_WINDOW_MS) -> "LIVE"
            else -> "SCHEDULED"
        }
    }

    fun classifyTimeBucket(match: FootballMatch, nowMillis: Long = System.currentTimeMillis()): MatchTimeBucket {
        val status = effectiveStatus(match, nowMillis)
        if (status == "LIVE") return MatchTimeBucket.LIVE
        if (status == "FINISHED") return MatchTimeBucket.FINISHED

        val tomorrowStart = Calendar.getInstance(VN_TZ).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis
        val tonightLateEnd = tomorrowStart + TONIGHT_LATE_CUTOFF_MIN * 60_000L

        return when {
            match.kickoffMillis < tomorrowStart -> MatchTimeBucket.TODAY
            match.kickoffMillis <= tonightLateEnd -> MatchTimeBucket.TONIGHT_LATE
            else -> MatchTimeBucket.TOMORROW
        }
    }

    private fun bucketOrder(bucket: MatchTimeBucket): Int = when (bucket) {
        MatchTimeBucket.LIVE -> 0
        MatchTimeBucket.TODAY -> 1
        MatchTimeBucket.TONIGHT_LATE -> 2
        MatchTimeBucket.TOMORROW -> 3
        MatchTimeBucket.FINISHED -> 4
    }

    private fun isFavoriteMatch(match: FootballMatch, favTokens: List<String>): Boolean {
        if (favTokens.isEmpty()) return false
        val text = "${match.homeTeam} ${match.awayTeam}".lowercase(Locale.ROOT)
        return favTokens.any { token -> text.contains(token) }
    }

    private fun matchSortComparator(
        nowMillis: Long = System.currentTimeMillis(),
        favTokens: List<String> = emptyList()
    ): Comparator<FootballMatch> =
        compareBy<FootballMatch> { if (effectiveStatus(it, nowMillis) == "FINISHED") 1 else 0 }
            .thenBy { if (isFavoriteMatch(it, favTokens)) 0 else 1 }
            .thenBy { bucketOrder(classifyTimeBucket(it, nowMillis)) }
            .thenBy { it.priorityRank }
            .thenBy { if (hasPriorityBroadcastChannel(it.channel)) 0 else 1 }
            .thenByDescending { it.isHot }
            .thenBy {
                if (effectiveStatus(it, nowMillis) == "FINISHED") -it.kickoffMillis else it.kickoffMillis
            }

    suspend fun syncMatches(context: Context, prefs: AppPrefs): List<FootballMatch> =
        withContext(Dispatchers.IO) {
            val remoteCfg = RemoteConfigRepository.getCachedConfig(prefs)
            val now = System.currentTimeMillis()
            val (windowStart, windowEnd) = twoDayWindowMillis(now)

            var parsed: List<FootballMatch> = emptyList()
            var fetchedAnySource = false
            var jsonFeedSucceeded = false

            if (remoteCfg.jsonFeedUrl.isNotBlank()) {
                val jsonRaw = RemoteConfigRepository.httpGetText(remoteCfg.jsonFeedUrl)
                if (jsonRaw != null) {
                    val strict = parseRemoteFootballJsonStrict(jsonRaw, now)
                    if (strict != null) {
                        jsonFeedSucceeded = true
                        fetchedAnySource = true
                        parsed = strict
                    }
                }
            }

            if (!jsonFeedSucceeded) {
                val targetUrl = remoteCfg.bongda24hUrl.ifBlank { DEFAULT_BONGDA24H_URL }
                val html = httpGet(targetUrl)
                if (!html.isNullOrBlank()) {
                    fetchedAnySource = true
                    parsed = parseBongda24hHtml(html, now, remoteCfg)
                }
            }

            val merged = linkedMapOf<String, FootballMatch>()
            parsed.forEach { merged[it.id] = it }

            val manualMatches = prefs.getFootballMatches().filter {
                it.isManual && it.kickoffMillis in (windowStart - 86_400_000L)..(windowEnd + 7 * 86_400_000L)
            }
            manualMatches.forEach { merged[it.id] = it }

            val sorted = merged.values.sortedWith(matchSortComparator(now))

            if (parsed.isNotEmpty() || fetchedAnySource) {
                prefs.saveFootballMatches(sorted, updateSyncTime = true)
                return@withContext sorted
            }
            prefs.getFootballMatches()
        }

    fun getDisplayMatches(prefs: AppPrefs, nowMillis: Long = System.currentTimeMillis()): List<FootballMatch> {
        return filterAndSortDisplayMatches(
            matches = prefs.getFootballMatches(),
            enabledGroups = prefs.enabledFootballGroups,
            onlyHot = prefs.onlyHotMatches,
            favoriteTeams = prefs.favoriteTeams,
            nowMillis = nowMillis
        )
    }

    internal fun filterAndSortDisplayMatches(
        matches: List<FootballMatch>,
        enabledGroups: Set<String> = AppPrefs.DEFAULT_FOOTBALL_GROUPS,
        onlyHot: Boolean = true,
        favoriteTeams: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): List<FootballMatch> {
        val favTokens = favoriteTeams
            .split(",", ";")
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }

        val (windowStart, windowEnd) = twoDayWindowMillis(nowMillis)
        val filtered = matches
            .map { m ->
                val eff = effectiveStatus(m, nowMillis)
                if (eff == m.status) m else m.copy(status = eff)
            }
            .filter { it.leagueCode in enabledGroups || it.isManual }
            .filter { !onlyHot || it.isHot || it.leagueCode == "VN_TEAM" || it.isManual }
            .filter { it.kickoffMillis in windowStart..windowEnd }

        return filtered.sortedWith(matchSortComparator(nowMillis, favTokens))
    }

    fun getWidgetMatches(prefs: AppPrefs, nowMillis: Long = System.currentTimeMillis()): List<FootballMatch> {
        return getDisplayMatches(prefs, nowMillis).filter { it.status != "FINISHED" }
    }

    fun getFinishedMatches(prefs: AppPrefs, nowMillis: Long = System.currentTimeMillis()): List<FootballMatch> {
        return getDisplayMatches(prefs, nowMillis).filter { it.status == "FINISHED" }
    }

    internal fun twoDayWindowMillis(nowMillis: Long = System.currentTimeMillis()): Pair<Long, Long> {
        val cal = Calendar.getInstance(VN_TZ).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        cal.add(Calendar.DAY_OF_YEAR, 1)
        cal.set(Calendar.HOUR_OF_DAY, 23)
        cal.set(Calendar.MINUTE, 59)
        cal.set(Calendar.SECOND, 59)
        val end = cal.timeInMillis
        return start to end
    }

    internal fun parseRemoteFootballJson(
        jsonText: String,
        nowMillis: Long = System.currentTimeMillis()
    ): List<FootballMatch> = parseRemoteFootballJsonStrict(jsonText, nowMillis).orEmpty()

    private fun parseRemoteFootballJsonStrict(
        jsonText: String,
        nowMillis: Long = System.currentTimeMillis()
    ): List<FootballMatch>? {
        return try {
            val trimmed = jsonText.trim()
            if (trimmed.isEmpty()) return null
            val arr = if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                JSONObject(trimmed).optJSONArray("matches") ?: return null
            }
            val (windowStart, windowEnd) = twoDayWindowMillis(nowMillis)
            val list = mutableListOf<FootballMatch>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val home = o.optString("homeTeam").trim()
                val away = o.optString("awayTeam").trim()
                val kickoff = o.optLong("kickoffMillis", 0L)
                if (home.isBlank() || away.isBlank() || kickoff !in windowStart..windowEnd) continue
                val rawMatch = FootballMatch(
                    id = o.optString("id").ifBlank { "JSON_${kickoff}_${home.hashCode()}" },
                    leagueCode = o.optString("leagueCode", "HOT"),
                    leagueLabel = o.optString("leagueLabel", "HOT"),
                    homeTeam = home,
                    awayTeam = away,
                    kickoffMillis = kickoff,
                    channel = o.optString("channel", ""),
                    status = o.optString("status", "SCHEDULED"),
                    scoreText = o.optString("scoreText", ""),
                    isManual = false,
                    priorityRank = o.optInt("priorityRank", 4),
                    isHot = o.optBoolean("isHot", true)
                )
                list.add(rawMatch.copy(status = effectiveStatus(rawMatch, nowMillis)))
            }
            list.sortedWith(matchSortComparator(nowMillis))
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseBongda24hHtml(
        html: String,
        nowMillis: Long = System.currentTimeMillis(),
        remoteConfig: RemoteConfig = RemoteConfig()
    ): List<FootballMatch> {
        val (windowStart, windowEnd) = twoDayWindowMillis(nowMillis)
        val leagueMatches = LEAGUE_BLOCK_REGEX.findAll(html).toList()
        val out = linkedMapOf<String, FootballMatch>()

        for (i in leagueMatches.indices) {
            val blockMatch = leagueMatches[i]
            val startIdx = blockMatch.range.first
            val endIdx = if (i + 1 < leagueMatches.size) leagueMatches[i + 1].range.first else html.length
            val blockHtml = html.substring(startIdx, endIdx)

            val blockLeagueId = blockMatch.groupValues[1].toIntOrNull() ?: 0
            val rawLeagueTitle = LEAGUE_TITLE_REGEX.find(blockHtml)?.groupValues?.get(1)
                ?.let { cleanHtmlText(it) }
                ?.let { cleanLeagueTitle(it) }
                .orEmpty()

            val rows = MATCH_ROW_REGEX.findAll(blockHtml).toList()
            for (r in rows.indices) {
                val rowMatch = rows[r]
                val rowStart = rowMatch.range.first
                val rowEnd = if (r + 1 < rows.size) rows[r + 1].range.first else blockHtml.length
                val rowHtml = blockHtml.substring(rowStart, rowEnd)

                val rowClasses = rowMatch.groupValues[1].lowercase(Locale.ROOT)
                val leagueId = rowMatch.groupValues[2].toIntOrNull() ?: blockLeagueId
                val dataDate = rowMatch.groupValues[3]
                val isHot = rowClasses.contains("hot")

                val timeStr = TIME_REGEX.find(rowHtml)?.groupValues?.get(1) ?: continue
                val dateStr = DATE_REGEX.find(rowHtml)?.groupValues?.get(1)
                    ?: dataDate.replace('-', '/')

                val kickoff = resolveKickoffMillis(timeStr, dateStr, nowMillis) ?: continue
                if (kickoff < windowStart || kickoff > windowEnd) continue

                val homeTeam = extractClubName(CLUB1_REGEX.find(rowHtml)) ?: continue
                val awayTeam = extractClubName(CLUB2_REGEX.find(rowHtml)) ?: continue

                val classification = classifyMatch(
                    leagueId = leagueId,
                    leagueTitle = rawLeagueTitle,
                    homeTeam = homeTeam,
                    awayTeam = awayTeam,
                    remoteConfig = remoteConfig
                ) ?: continue

                val rawChannel = CHANNEL_PRIMARY_REGEX.find(rowHtml)?.groupValues?.get(1)
                    ?.let { cleanHtmlText(it) }
                    ?.takeIf { it.isNotBlank() }
                    ?: CHANNEL_ALT_REGEX.find(rowHtml)?.groupValues?.get(1)
                        ?.let { cleanHtmlText(it) }
                        .orEmpty()

                // Keep strictly TV360 / FPT / VTV broadcasts (or Vietnam national/youth teams)
                if (!hasPriorityBroadcastChannel(rawChannel) && classification.code != "VN_TEAM") {
                    continue
                }

                val scoreRaw = SCORE_REGEX.find(rowHtml)?.groupValues?.get(1)
                    ?.let { cleanHtmlText(it) }
                    .orEmpty()
                val hasDigitsScore = Regex("""\d+\s*-\s*\d+""").containsMatchIn(scoreRaw)
                val initialStatus = when {
                    rowClasses.contains("live") -> "LIVE"
                    hasDigitsScore && kickoff < nowMillis - 110 * 60_000L -> "FINISHED"
                    hasDigitsScore -> "LIVE"
                    kickoff < nowMillis - 120 * 60_000L -> "FINISHED"
                    else -> "SCHEDULED"
                }

                val id = "BD24H_${leagueId}_${kickoff}_${homeTeam.hashCode()}"
                val match = FootballMatch(
                    id = id,
                    leagueCode = classification.code,
                    leagueLabel = classification.label,
                    homeTeam = homeTeam.trim(),
                    awayTeam = awayTeam.trim(),
                    kickoffMillis = kickoff,
                    channel = rawChannel,
                    status = initialStatus,
                    scoreText = if (hasDigitsScore) scoreRaw.replace(" ", "") else "",
                    isManual = false,
                    priorityRank = classification.priorityRank,
                    isHot = isHot || classification.priorityRank <= 4
                )
                out[id] = match.copy(status = effectiveStatus(match, nowMillis))
            }
        }

        return out.values.sortedWith(matchSortComparator(nowMillis))
    }

    private fun cleanLeagueTitle(raw: String): String {
        var cleaned = raw.trim()
        val prefixRegex = Regex(
            """^(?:Lịch thi đấu|Lịch phát sóng|Trực tiếp|Kết quả|Bóng đá)(?:\s+|$)""",
            RegexOption.IGNORE_CASE
        )
        while (true) {
            val next = prefixRegex.replaceFirst(cleaned, "").trim(' ', ':', '-', '•', '|')
            if (next == cleaned) break
            cleaned = next
        }
        return cleaned
    }

    private data class MatchClassification(
        val priorityRank: Int,
        val code: String,
        val label: String
    )

    private fun classifyMatch(
        leagueId: Int,
        leagueTitle: String,
        homeTeam: String,
        awayTeam: String,
        remoteConfig: RemoteConfig
    ): MatchClassification? {
        val titleLower = leagueTitle.lowercase(Locale.ROOT)
        val teamsLower = "$homeTeam $awayTeam".lowercase(Locale.ROOT)
        val combinedLower = "$teamsLower $titleLower"

        val isVLeagueOrCup = leagueId in remoteConfig.vleagueLeagueIds ||
            titleLower.contains("v-league") ||
            titleLower.contains("v.league") ||
            titleLower.contains("vđqg việt nam") ||
            titleLower.contains("cúp quốc gia") ||
            titleLower.contains("siêu cúp quốc gia")

        val isHangNhat = titleLower.contains("hạng nhất") ||
            titleLower.contains("v.league 2") ||
            titleLower.contains("v-league 2") ||
            titleLower.contains("hạng nhì")

        val vnKeywords = (listOf(
            "việt nam", "vietnam", "đt việt nam", "tuyển việt nam"
        ) + remoteConfig.vnTeamKeywords.map { it.lowercase(Locale.ROOT) }).distinct()

        // 1. Vietnam national / youth / women's teams
        if (!isVLeagueOrCup && !isHangNhat && leagueId != 63 &&
            (teamsLower.contains("việt nam") || teamsLower.contains("vietnam") ||
                vnKeywords.any { titleLower.contains(it) })
        ) {
            val uMatch = YOUTH_TEAM_REGEX.find(combinedLower)
            val label = when {
                uMatch != null -> "U${uMatch.groupValues[1]} VN"
                combinedLower.contains("nữ") || combinedLower.contains("women") -> "Nữ VN"
                else -> "ĐT VN"
            }
            return MatchClassification(1, "VN_TEAM", label)
        }

        val hasVnClub = VN_CLUB_KEYWORDS.any { teamsLower.contains(it) }

        // 2. V-League 1 / Cúp QG VN / VN clubs in regional & Asian cups
        if (!isHangNhat && (leagueId in remoteConfig.vleagueLeagueIds ||
                titleLower.contains("v-league") || titleLower.contains("v.league") ||
                titleLower.contains("vđqg việt nam"))
        ) {
            return MatchClassification(2, "VLEAGUE", "V-League")
        }

        if (titleLower.contains("cúp quốc gia") && (hasVnClub || titleLower.contains("việt nam"))) {
            return MatchClassification(2, "VLEAGUE", "Cúp QG")
        }

        if ((titleLower.contains("đông nam á") || titleLower.contains("asean") || titleLower.contains("shopee")) && hasVnClub) {
            return MatchClassification(2, "VLEAGUE", "C1 ĐNA")
        }

        if ((titleLower.contains("afc") || titleLower.contains("châu á")) && hasVnClub) {
            return MatchClassification(2, "VLEAGUE", "ACL")
        }

        // Explicitly reject minor/excluded leagues
        if (EXCLUDED_COMPETITION_KEYWORDS.any { titleLower.contains(it) }) return null
        if (titleLower.contains("cúp c2") && !titleLower.contains("châu á") && !titleLower.contains("afc")) return null
        if (YOUTH_TEAM_REGEX.containsMatchIn(combinedLower)) return null

        // 3. Ngoại hạng Anh (English Premier League)
        val isEpl = (leagueId in remoteConfig.eplLeagueIds ||
            titleLower.contains("ngoại hạng anh") ||
            titleLower.contains("premier league")) &&
            listOf("scotland", "nga", "thái", "campuchia", "malaysia", "indonesia", "singapore", "hồng kông", "premier league 2", "hạng 2")
                .none { titleLower.contains(it) }
        if (isEpl) {
            return MatchClassification(3, "EPL", "NHA")
        }

        // 4. UEFA Champions League (C1)
        val isUefaCl = (titleLower.contains("uefa champions league") ||
            titleLower.contains("champions league") ||
            titleLower.contains("cúp c1")) &&
            listOf("afc", "châu á", "đông nam á", "asean", "youth", "concacaf", "caf", "ofc")
                .none { titleLower.contains(it) }
        if (isUefaCl) {
            return MatchClassification(4, "HOT", "C1")
        }

        return null
    }

    private fun extractClubName(match: MatchResult?): String? {
        val fullTag = match?.value ?: return null
        TITLE_ATTR_REGEX.find(fullTag)?.let { t ->
            val titleVal = t.groupValues[1].ifBlank { t.groupValues[2] }.ifBlank { t.groupValues[3] }
            if (titleVal.isNotBlank()) return cleanHtmlText(titleVal)
        }
        val inner = match.groupValues.getOrNull(1) ?: return null
        return cleanHtmlText(inner).takeIf { it.isNotBlank() }
    }

    private fun cleanHtmlText(raw: String): String {
        return raw
            .replace(Regex("""<[^>]+>"""), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&#x2B;", "+", ignoreCase = true)
            .replace("&#43;", "+")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun resolveKickoffMillis(timeStr: String, dateStr: String, nowMillis: Long): Long? {
        val tParts = timeStr.split(":")
        val dParts = dateStr.split("/")
        val hh = tParts.getOrNull(0)?.toIntOrNull() ?: return null
        val mm = tParts.getOrNull(1)?.toIntOrNull() ?: return null
        val day = dParts.getOrNull(0)?.toIntOrNull() ?: return null
        val month = dParts.getOrNull(1)?.toIntOrNull() ?: return null
        if (hh !in 0..23 || mm !in 0..59 || day !in 1..31 || month !in 1..12) return null

        val nowCal = Calendar.getInstance(VN_TZ).apply { timeInMillis = nowMillis }
        val nowMonth = nowCal.get(Calendar.MONTH) + 1
        var year = nowCal.get(Calendar.YEAR)
        if (nowMonth == 12 && month == 1) year += 1
        else if (nowMonth == 1 && month == 12) year -= 1

        val matchCal = Calendar.getInstance(VN_TZ).apply {
            set(year, month - 1, day, hh, mm, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return matchCal.timeInMillis
    }

    fun shortenTeamForWidget(name: String, remoteConfig: RemoteConfig = RemoteConfig()): String {
        val trimmed = name.trim()
        remoteConfig.teamShortNames[trimmed]?.let { return it }
        TEAM_SHORT_MAP[trimmed]?.let { return it }
        return trimmed
            .replace(" FC", "")
            .replace("CF ", "")
            .replace("United", "Utd")
            .trim()
    }

    fun shortenChannelForWidget(channel: String, remoteConfig: RemoteConfig = RemoteConfig()): String {
        if (channel.isBlank()) return ""
        var result = channel.trim()
        remoteConfig.channelShortNames.entries
            .sortedByDescending { it.key.length }
            .forEach { (k, v) ->
                result = result.replace(k, v, ignoreCase = true)
            }
        return result
            .replace("FPT Play, TV360", "FPT/360", ignoreCase = true)
            .replace("TV360, FPT Play", "360/FPT", ignoreCase = true)
            .replace("FPT Play", "FPT", ignoreCase = true)
            .replace("ON Football", "ON", ignoreCase = true)
            .replace("ON Sports+", "ON+", ignoreCase = true)
            .replace("ON Sports", "ON", ignoreCase = true)
            .replace("HTV Thể Thao", "HTV", ignoreCase = true)
            .replace(", ", "/")
            .trim()
    }

    fun shortenLeagueTag(match: FootballMatch): String {
        val label = match.leagueLabel.trim()
        return when (match.leagueCode) {
            "VN_TEAM" -> when {
                label.startsWith("U", ignoreCase = true) -> label.substringBefore(" ").trim()
                label.contains("Nữ", ignoreCase = true) -> "NữVN"
                else -> "VN"
            }
            "VLEAGUE" -> when {
                label.contains("ĐNA", ignoreCase = true) -> "C1ĐNA"
                label.contains("Cúp", ignoreCase = true) -> "CúpQG"
                label.contains("ACL", ignoreCase = true) -> "ACL"
                else -> "VL"
            }
            "EPL" -> "NHA"
            else -> if (label.equals("C1", ignoreCase = true)) "C1" else label.ifBlank { "HOT" }.take(6)
        }
    }

    fun formatCompactMatchLine(
        match: FootballMatch,
        nowMillis: Long = System.currentTimeMillis(),
        showChannel: Boolean = true,
        remoteConfig: RemoteConfig = RemoteConfig()
    ): String {
        val effStatus = effectiveStatus(match, nowMillis)
        val effMatch = if (effStatus == match.status) match else match.copy(status = effStatus)
        val bucket = classifyTimeBucket(effMatch, nowMillis)
        val tag = shortenLeagueTag(effMatch)

        val cal = Calendar.getInstance(VN_TZ).apply { timeInMillis = effMatch.kickoffMillis }
        val hh = cal.get(Calendar.HOUR_OF_DAY)
        val mm = cal.get(Calendar.MINUTE)

        val timePrefix = when (bucket) {
            MatchTimeBucket.LIVE -> if (effMatch.scoreText.isNotBlank()) "🔴 ${effMatch.scoreText}" else "🔴 LIVE"
            MatchTimeBucket.FINISHED -> if (effMatch.scoreText.isNotBlank()) "FT ${effMatch.scoreText}" else "FT"
            MatchTimeBucket.TODAY -> String.format(Locale.US, "%02d:%02d", hh, mm)
            MatchTimeBucket.TONIGHT_LATE -> String.format(Locale.US, "%02d:%02d Đêm nay", hh, mm)
            MatchTimeBucket.TOMORROW -> String.format(Locale.US, "%02d:%02d Mai", hh, mm)
        }

        val home = shortenTeamForWidget(effMatch.homeTeam, remoteConfig)
        val away = shortenTeamForWidget(effMatch.awayTeam, remoteConfig)
        val chShort = shortenChannelForWidget(effMatch.channel, remoteConfig)
        val chPart = if (showChannel && chShort.isNotBlank()) " ($chShort)" else ""

        return if (effStatus == "LIVE") {
            "$timePrefix [$tag] $home-$away$chPart"
        } else {
            "⚽ $timePrefix [$tag] $home-$away$chPart"
        }
    }

    fun formatMatchDateTimeVN(kickoffMillis: Long): String {
        val cal = Calendar.getInstance(VN_TZ).apply { timeInMillis = kickoffMillis }
        val hh = cal.get(Calendar.HOUR_OF_DAY)
        val min = cal.get(Calendar.MINUTE)
        val d = cal.get(Calendar.DAY_OF_MONTH)
        val m = cal.get(Calendar.MONTH) + 1
        return String.format(Locale.US, "%02d:%02d • %02d/%02d", hh, min, d, m)
    }

    private fun httpGet(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0")
                setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
