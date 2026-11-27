package com.lichgiadinh.widget.core

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Parses and queries Vietnamese Kiêng Cữ calendar (.ics) covering:
 * - Vía Phật / Bồ Tát
 * - Ngày Thập trai giới
 * - Ngày kiêng theo Thọ Khang Bảo Giám
 * Returns null on ordinary days.
 */
object KiengCuRepository {

    private const val BUNDLED_ASSET = "lich_kieng_cu_2027.ics"
    private const val CUSTOM_DIR = "kiengcu"
    private const val CUSTOM_FILENAME = "custom.ics"
    private const val REMOTE_FILENAME = "remote.ics"

    private val THAP_TRAI_DAYS = setOf(1, 8, 14, 15, 18, 23, 24, 28, 29)
    private val LUNAR_DATE_REGEX = Regex("""Âm lịch:\s*(\d{1,2})/(\d{1,2})/""")

    @Volatile
    private var cachedEvents: List<KiengCuEvent>? = null

    @Volatile
    private var cachedSourceTag: String = ""

    fun hasCustomIcs(context: Context): Boolean {
        val f = customIcsFile(context)
        return f.exists() && f.length() > 0
    }

    fun hasRemoteIcs(context: Context): Boolean {
        val f = remoteIcsFile(context)
        return f.exists() && f.length() > 0
    }

    fun customIcsFile(context: Context): File =
        File(File(context.filesDir, CUSTOM_DIR).apply { mkdirs() }, CUSTOM_FILENAME)

    fun remoteIcsFile(context: Context): File =
        File(File(context.filesDir, CUSTOM_DIR).apply { mkdirs() }, REMOTE_FILENAME)

    fun saveCustomIcs(context: Context, inputStream: InputStream): Int {
        val bytes = inputStream.readBytes()
        val parsed = parseIcsText(String(bytes, StandardCharsets.UTF_8))
        if (parsed.isEmpty()) return 0
        customIcsFile(context).writeBytes(bytes)
        cachedEvents = parsed
        cachedSourceTag = "custom"
        return parsed.size
    }

    fun saveRemoteIcs(context: Context, bytes: ByteArray): Int {
        val parsed = parseIcsText(String(bytes, StandardCharsets.UTF_8))
        if (parsed.isEmpty()) return 0
        remoteIcsFile(context).writeBytes(bytes)
        if (!hasCustomIcs(context)) {
            cachedEvents = parsed
            cachedSourceTag = "remote"
        }
        return parsed.size
    }

    fun resetToBundledIcs(context: Context) {
        val f = customIcsFile(context)
        if (f.exists()) f.delete()
        cachedEvents = null
        cachedSourceTag = ""
    }

    fun loadAllEvents(context: Context): List<KiengCuEvent> {
        val sourceTag = when {
            hasCustomIcs(context) -> "custom"
            hasRemoteIcs(context) -> "remote"
            else -> "bundled"
        }
        val existing = cachedEvents
        if (existing != null && cachedSourceTag == sourceTag) return existing

        val loaded = try {
            val stream = when (sourceTag) {
                "custom" -> FileInputStream(customIcsFile(context))
                "remote" -> FileInputStream(remoteIcsFile(context))
                else -> context.assets.open(BUNDLED_ASSET)
            }
            stream.use { parseIcsStream(it) }
        } catch (_: Exception) {
            emptyList()
        }
        cachedEvents = loaded
        cachedSourceTag = sourceTag
        return loaded
    }

    fun parseIcsStream(inputStream: InputStream): List<KiengCuEvent> =
        parseIcsText(inputStream.bufferedReader(StandardCharsets.UTF_8).readText())

    internal fun parseIcsText(rawText: String): List<KiengCuEvent> {
        // Unfold RFC 5545 folded lines (CRLF/LF followed by single space or tab)
        val unfolded = rawText
            .replace("\r\n ", "")
            .replace("\r\n\t", "")
            .replace("\n ", "")
            .replace("\n\t", "")

        val events = mutableListOf<KiengCuEvent>()
        val blocks = unfolded.split("BEGIN:VEVENT")
        for (block in blocks.drop(1)) {
            val body = block.substringBefore("END:VEVENT")
            var dtStart = ""
            var summary = ""
            var description = ""
            var categories = ""

            for (rawLine in body.lines()) {
                val line = rawLine.trimEnd('\r')
                when {
                    line.startsWith("DTSTART") -> dtStart = line.substringAfter(':').trim().take(8)
                    line.startsWith("SUMMARY") -> summary = unescapeIcs(line.substringAfter(':')).trim()
                    line.startsWith("DESCRIPTION") -> description = unescapeIcs(line.substringAfter(':')).trim()
                    line.startsWith("CATEGORIES") -> categories = unescapeIcs(line.substringAfter(':')).trim()
                }
            }

            if (dtStart.length != 8 || summary.isBlank()) continue

            val category = detectCategory(categories, summary)
            val lunarMatch = LUNAR_DATE_REGEX.find(description)
            val lDay = lunarMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val lMonth = lunarMatch?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0

            events.add(
                KiengCuEvent(
                    solarKey = dtStart,
                    summary = summary,
                    shortLabel = buildShortLabel(summary, category),
                    description = description,
                    category = category,
                    lunarDay = lDay,
                    lunarMonth = lMonth
                )
            )
        }
        return events.sortedBy { it.solarKey }
    }

    fun getEventForDate(context: Context, solar: SolarDate, prefs: AppPrefs): KiengCuEvent? {
        if (!prefs.showKiengCu) return null
        val all = loadAllEvents(context)
        return findEventForDate(
            events = all,
            solar = solar,
            showViaPhat = prefs.showViaPhat,
            showThapTrai = prefs.showThapTrai,
            showThoKhang = prefs.showThoKhang
        )
    }

    fun getUpcomingEvents(
        context: Context,
        startSolar: SolarDate,
        daysAhead: Int,
        prefs: AppPrefs
    ): List<Pair<SolarDate, KiengCuEvent>> {
        if (!prefs.showKiengCu) return emptyList()
        val all = loadAllEvents(context)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh")).apply {
            set(startSolar.year, startSolar.month - 1, startSolar.day, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val out = mutableListOf<Pair<SolarDate, KiengCuEvent>>()
        for (i in 0..daysAhead) {
            val s = SolarDate(
                day = cal.get(Calendar.DAY_OF_MONTH),
                month = cal.get(Calendar.MONTH) + 1,
                year = cal.get(Calendar.YEAR)
            )
            val ev = findEventForDate(
                events = all,
                solar = s,
                showViaPhat = prefs.showViaPhat,
                showThapTrai = prefs.showThapTrai,
                showThoKhang = prefs.showThoKhang
            )
            if (ev != null) out.add(s to ev)
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return out
    }

    internal fun findEventForDate(
        events: List<KiengCuEvent>,
        solar: SolarDate,
        showViaPhat: Boolean,
        showThapTrai: Boolean,
        showThoKhang: Boolean
    ): KiengCuEvent? {
        val key = String.format(Locale.US, "%04d%02d%02d", solar.year, solar.month, solar.day)
        val exact = events.firstOrNull { it.solarKey == key }
        if (exact != null) {
            return if (isCategoryAllowed(exact.category, showViaPhat, showThapTrai, showThoKhang)) exact else null
        }

        // If solar date lies inside the .ics exact range, a missing entry means a normal day!
        val firstKey = events.firstOrNull()?.solarKey
        val lastKey = events.lastOrNull()?.solarKey
        if (firstKey != null && lastKey != null && key in firstKey..lastKey) {
            return null
        }

        // Outside the .ics solar range (e.g. Nov-Dec 2026): infer cleanly via lunar day/month rules
        val lunar = LunarCalendar.convertSolar2Lunar(solar.day, solar.month, solar.year)
        val lunarMatches = events.filter { it.lunarDay == lunar.day && it.lunarMonth == lunar.month }

        // 1. Vía Phật / Bồ Tát (highest priority)
        val viaMatch = lunarMatches.firstOrNull { it.category == KiengCuCategory.VIA_PHAT }
        if (viaMatch != null) {
            return if (showViaPhat) viaMatch.copy(solarKey = key) else null
        }

        // 2. Thập trai giới (1, 8, 14, 15, 18, 23, 24, 28, 29, 30 or 27 on 29-day months)
        val isShortMonth = LunarCalendar.isShortLunarMonth(lunar.month, lunar.year)
        val isThapTrai = lunar.day in THAP_TRAI_DAYS ||
            (!isShortMonth && lunar.day == 30) ||
            (isShortMonth && lunar.day == 27)
        if (isThapTrai) {
            if (showThapTrai) {
                return KiengCuEvent(
                    solarKey = key,
                    summary = "🟡 Ngày thập trai giới",
                    shortLabel = "🟡 Thập trai giới",
                    description = String.format(
                        Locale.US,
                        "Âm lịch: %02d/%02d/%04d AL — Ngày thập trai giới",
                        lunar.day, lunar.month, lunar.year
                    ),
                    category = KiengCuCategory.THAP_TRAI,
                    lunarDay = lunar.day,
                    lunarMonth = lunar.month
                )
            }
            return null
        }

        // 3. Thọ Khang Bảo Giám lunar-date fallback
        val thoKhangMatch = lunarMatches.firstOrNull { it.category == KiengCuCategory.THO_KHANG }
        if (thoKhangMatch != null && showThoKhang) {
            return thoKhangMatch.copy(solarKey = key)
        }
        return null
    }

    private fun isCategoryAllowed(
        category: KiengCuCategory,
        showViaPhat: Boolean,
        showThapTrai: Boolean,
        showThoKhang: Boolean
    ): Boolean = when (category) {
        KiengCuCategory.VIA_PHAT -> showViaPhat
        KiengCuCategory.THAP_TRAI -> showThapTrai
        KiengCuCategory.THO_KHANG -> showThoKhang
    }

    private fun detectCategory(categories: String, summary: String): KiengCuCategory {
        val catLower = categories.lowercase(Locale.ROOT)
        val sumLower = summary.lowercase(Locale.ROOT)
        return when {
            catLower.contains("vía") || summary.startsWith("🔴") ||
                sumLower.contains("vía") || sumLower.contains("đại lễ") -> KiengCuCategory.VIA_PHAT
            catLower.contains("thập trai") || summary.startsWith("🟡") ||
                sumLower.contains("thập trai") -> KiengCuCategory.THAP_TRAI
            else -> KiengCuCategory.THO_KHANG
        }
    }

    internal fun buildShortLabel(summary: String, category: KiengCuCategory): String {
        return when (category) {
            KiengCuCategory.THAP_TRAI -> "🟡 Thập trai giới"
            KiengCuCategory.THO_KHANG -> "⚪ Kiêng (Thọ Khang BG)"
            KiengCuCategory.VIA_PHAT -> {
                val cleaned = summary
                    .replace("🔴", "")
                    .replace("Bồ Tát ", "")
                    .replace(" đản sanh", "")
                    .replace(" — Phật Hoan Hỷ", "")
                    .replace(" (Vesak)", "")
                    .trim()
                "🔴 $cleaned"
            }
        }
    }

    private fun unescapeIcs(raw: String): String {
        return raw
            .replace("\\n", "\n")
            .replace("\\,", ",")
            .replace("\\;", ";")
            .replace("\\\\", "\\")
    }
}
