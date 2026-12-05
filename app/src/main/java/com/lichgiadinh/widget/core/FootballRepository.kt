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
 * from Remote Config's JSON feed (if configured) or https://bongda24h.vn/
 * Prioritizes HOT matches and Vietnamese broadcast channels (TV360, FPT, VTV).
 */
object FootballRepository {

    private const val DEFAULT_BONGDA24H_URL = "https://bongda24h.vn/bong-da/lich-thi-dau.html"
    private val VN_TZ: TimeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 10_000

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
        "Paris Saint-Germain" to "PSG",
        "Borussia Dortmund" to "Dortmund",
        "Bayern Munich" to "Bayern",
        "Bayer Leverkusen" to "Leverkusen",
        "Atletico Madrid" to "Atletico",
        "Real Madrid" to "Real",
        "Barcelona" to "Barca",
        "FC Barcelona" to "Barca",
        "Kashiwa Reysol" to "Kashiwa",
        "Persib Bandung" to "Persib",
        "Pohang Steelers" to "Pohang",
        "Shanghai Port" to "Shanghai",
        "Vissel Kobe" to "Vissel",
        "CA TP.HCM" to "CA HCM",
        "Thép Xanh Nam Định" to "Nam Định",
        "Việt Nam" to "VN"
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

    private fun matchSortComparator(): Comparator<FootballMatch> =
        compareBy<FootballMatch> {
            when (it.status) {
                "LIVE" -> 0
                "FINISHED" -> 2
                else -> 1
            }
        }
            .thenBy { if (hasPriorityBroadcastChannel(it.channel)) 0 else 1 }
            .thenBy { it.priorityRank }
            .thenByDescending { it.isHot }
            .thenBy { it.kickoffMillis }

    suspend fun syncMatches(context: Context, prefs: AppPrefs): List<FootballMatch> =
        withContext(Dispatchers.IO) {
            val remoteCfg = RemoteConfigRepository.getCachedConfig(prefs)
            val now = System.currentTimeMillis()
            val (windowStart, windowEnd) = twoDayWindowMillis(now)

            var parsed: List<FootballMatch> = emptyList()
            var fetchedAnySource = false
            if (remoteCfg.jsonFeedUrl.isNotBlank()) {
                val jsonRaw = RemoteConfigRepository.httpGetText(remoteCfg.jsonFeedUrl)
                if (!jsonRaw.isNullOrBlank()) {
                    fetchedAnySource = true
                    parsed = parseRemoteFootballJson(jsonRaw, now)
                }
            }

            if (parsed.isEmpty()) {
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

            val sorted = merged.values.sortedWith(matchSortComparator())

            if (parsed.isNotEmpty() || fetchedAnySource) {
                prefs.saveFootballMatches(sorted, updateSyncTime = true)
                return@withContext sorted
            }
            prefs.getFootballMatches()
        }

    fun getDisplayMatches(prefs: AppPrefs, nowMillis: Long = System.currentTimeMillis()): List<FootballMatch> {
        val enabled = prefs.enabledFootballGroups
        val onlyHot = prefs.onlyHotMatches
        val favTokens = prefs.favoriteTeams
            .split(",", ";")
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }

        val (windowStart, windowEnd) = twoDayWindowMillis(nowMillis)
        val all = prefs.getFootballMatches()
            .filter { it.leagueCode in enabled || it.isManual }
            .filter { !onlyHot || it.isHot || it.leagueCode == "VN_TEAM" || it.isManual }
            .filter { it.kickoffMillis in windowStart..windowEnd }

        val favFiltered = if (favTokens.isNotEmpty()) {
            val matched = all.filter { m ->
                val text = "${m.homeTeam} ${m.awayTeam}".lowercase(Locale.ROOT)
                favTokens.any { token -> text.contains(token) }
            }
            matched.ifEmpty { all }
        } else {
            all
        }

        val upcomingOrLive = favFiltered.filter {
            it.status == "LIVE" || (it.status != "FINISHED" && it.kickoffMillis >= nowMillis - 2 * 3_600_000L)
        }
        val rest = favFiltered.filter { it !in upcomingOrLive }

        val comp = matchSortComparator()
        return upcomingOrLive.sortedWith(comp) + rest.sortedWith(comp)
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
    ): List<FootballMatch> {
        return try {
            val trimmed = jsonText.trim()
            val arr = if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                JSONObject(trimmed).optJSONArray("matches") ?: return emptyList()
            }
            val (windowStart, windowEnd) = twoDayWindowMillis(nowMillis)
            val list = mutableListOf<FootballMatch>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val home = o.optString("homeTeam").trim()
                val away = o.optString("awayTeam").trim()
                val kickoff = o.optLong("kickoffMillis", 0L)
                if (home.isBlank() || away.isBlank() || kickoff !in windowStart..windowEnd) continue
                list.add(
                    FootballMatch(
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
                )
            }
            list.sortedWith(matchSortComparator())
        } catch (_: Exception) {
            emptyList()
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
                ?.replace(Regex("""^Lịch thi đấu\s+""", RegexOption.IGNORE_CASE), "")
                ?.trim()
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
                    isHot = isHot,
                    remoteConfig = remoteConfig
                ) ?: continue

                val rawChannel = CHANNEL_PRIMARY_REGEX.find(rowHtml)?.groupValues?.get(1)
                    ?.let { cleanHtmlText(it) }
                    ?.takeIf { it.isNotBlank() }
                    ?: CHANNEL_ALT_REGEX.find(rowHtml)?.groupValues?.get(1)
                        ?.let { cleanHtmlText(it) }
                        .orEmpty()

                val scoreRaw = SCORE_REGEX.find(rowHtml)?.groupValues?.get(1)
                    ?.let { cleanHtmlText(it) }
                    .orEmpty()
                val hasDigitsScore = Regex("""\d+\s*-\s*\d+""").containsMatchIn(scoreRaw)
                val status = when {
                    rowClasses.contains("live") -> "LIVE"
                    hasDigitsScore && kickoff < nowMillis - 110 * 60_000L -> "FINISHED"
                    hasDigitsScore -> "LIVE"
                    kickoff < nowMillis - 120 * 60_000L -> "FINISHED"
                    else -> "SCHEDULED"
                }

                val id = "BD24H_${leagueId}_${kickoff}_${homeTeam.hashCode()}"
                out[id] = FootballMatch(
                    id = id,
                    leagueCode = classification.code,
                    leagueLabel = classification.label,
                    homeTeam = homeTeam.trim(),
                    awayTeam = awayTeam.trim(),
                    kickoffMillis = kickoff,
                    channel = rawChannel,
                    status = status,
                    scoreText = if (hasDigitsScore) scoreRaw.replace(" ", "") else "",
                    isManual = false,
                    priorityRank = classification.priorityRank,
                    isHot = isHot
                )
            }
        }

        return out.values.sortedWith(matchSortComparator())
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
        isHot: Boolean,
        remoteConfig: RemoteConfig
    ): MatchClassification? {
        val titleLower = leagueTitle.lowercase(Locale.ROOT)
        val teamsLower = "$homeTeam $awayTeam".lowercase(Locale.ROOT)
        val combinedLower = "$teamsLower $titleLower"

        val vnKeywords = (listOf(
            "việt nam", "vietnam", "đt việt nam", "tuyển việt nam", "asean", "sea games", "aff"
        ) + remoteConfig.vnTeamKeywords.map { it.lowercase(Locale.ROOT) }).distinct()

        val isVLeague = leagueId in remoteConfig.vleagueLeagueIds ||
            titleLower.contains("v-league") || titleLower.contains("v.league") ||
            titleLower.contains("cúp quốc gia việt nam")

        // Priority 1: Đội tuyển Việt Nam (luôn giữ dù có tag hot hay không)
        if (!isVLeague && leagueId != 63 && vnKeywords.any { combinedLower.contains(it) }) {
            return MatchClassification(1, "VN_TEAM", "ĐT VN")
        }

        // Priority 2: V-League (giữ toàn bộ hoặc lọc ở getDisplayMatches theo onlyHot)
        if (isVLeague) {
            return MatchClassification(2, "VLEAGUE", "V-League")
        }

        // Priority 3: Ngoại hạng Anh
        if (leagueId in remoteConfig.eplLeagueIds || titleLower.contains("ngoại hạng anh")) {
            return MatchClassification(3, "EPL", "NHA")
        }

        // Priority 4: Các trận HOT của mọi giải đấu (hoặc Cúp C1 châu Âu)
        val isUefaCl = titleLower.contains("uefa champions league") ||
            titleLower.contains("cúp c1") ||
            (titleLower.contains("champions league") && !titleLower.contains("afc"))

        val hotMatch = isHot || isUefaCl ||
            remoteConfig.hotLeagueKeywords.any { kw ->
                val kl = kw.lowercase(Locale.ROOT)
                kl != "champions league" && titleLower.contains(kl)
            }

        if (hotMatch) {
            val shortLabel = when {
                isUefaCl -> "C1"
                titleLower.contains("afc champions league") -> "ACL"
                titleLower.contains("europa league") -> "C2"
                titleLower.contains("la liga") -> "LaLiga"
                titleLower.contains("serie a") -> "Serie A"
                titleLower.contains("bundesliga") -> "Bundesliga"
                titleLower.contains("ligue 1") -> "Ligue 1"
                titleLower.contains("dfb") -> "Cúp Đức"
                leagueTitle.isNotBlank() -> leagueTitle.take(12)
                else -> "HOT"
            }
            return MatchClassification(4, "HOT", shortLabel)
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

    fun formatCompactMatchLine(
        match: FootballMatch,
        todaySolar: SolarDate = LunarCalendar.todaySolarVN(),
        showChannel: Boolean = true,
        remoteConfig: RemoteConfig = RemoteConfig()
    ): String {
        val cal = Calendar.getInstance(VN_TZ).apply { timeInMillis = match.kickoffMillis }
        val matchDay = cal.get(Calendar.DAY_OF_MONTH)
        val matchMonth = cal.get(Calendar.MONTH) + 1
        val hh = cal.get(Calendar.HOUR_OF_DAY)
        val mm = cal.get(Calendar.MINUTE)
        val isToday = matchDay == todaySolar.day && matchMonth == todaySolar.month

        val timePrefix = when {
            match.status == "LIVE" && match.scoreText.isNotBlank() -> "🔴 ${match.scoreText}"
            match.status == "FINISHED" && match.scoreText.isNotBlank() -> "FT ${match.scoreText}"
            isToday -> String.format(Locale.US, "%02d:%02d", hh, mm)
            else -> String.format(Locale.US, "%02d:%02d Mai", hh, mm)
        }

        val home = shortenTeamForWidget(match.homeTeam, remoteConfig)
        val away = shortenTeamForWidget(match.awayTeam, remoteConfig)
        val chShort = shortenChannelForWidget(match.channel, remoteConfig)
        val chPart = if (showChannel && chShort.isNotBlank()) " ($chShort)" else ""

        return if (match.status == "LIVE") {
            "$timePrefix $home-$away$chPart"
        } else {
            "⚽ $timePrefix $home-$away$chPart"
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
