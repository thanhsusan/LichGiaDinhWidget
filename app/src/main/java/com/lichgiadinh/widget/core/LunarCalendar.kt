package com.lichgiadinh.widget.core

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.floor

/**
 * Vietnamese Lunar Calendar & Can-Chi engine based on Ho Ngoc Duc's astronomical algorithm (UTC+7).
 */
object LunarCalendar {

    private const val PI = Math.PI
    private const val TIME_ZONE = 7.0

    private val CAN = arrayOf(
        "Giáp", "Ất", "Bính", "Đinh", "Mậu",
        "Kỷ", "Canh", "Tân", "Nhâm", "Quý"
    )

    private val CHI = arrayOf(
        "Tý", "Sửu", "Dần", "Mão", "Thìn", "Tỵ",
        "Ngọ", "Mùi", "Thân", "Dậu", "Tuất", "Hợi"
    )

    private val WEEKDAYS = arrayOf(
        "Chủ Nhật", "Thứ Hai", "Thứ Ba", "Thứ Tư",
        "Thứ Năm", "Thứ Sáu", "Thứ Bảy"
    )

    private val SHORT_WEEKDAYS = arrayOf(
        "CN", "Thứ 2", "Thứ 3", "Thứ 4",
        "Thứ 5", "Thứ 6", "Thứ 7"
    )

    fun todaySolarVN(): SolarDate {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"))
        return SolarDate(
            day = cal.get(Calendar.DAY_OF_MONTH),
            month = cal.get(Calendar.MONTH) + 1,
            year = cal.get(Calendar.YEAR)
        )
    }

    fun jdFromDate(dd: Int, mm: Int, yy: Int): Int {
        val a = (14 - mm) / 12
        val y = yy + 4800 - a
        val m = mm + 12 * a - 3
        var jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - y / 100 + y / 400 - 32045
        if (jd < 2299161) {
            jd = dd + (153 * m + 2) / 5 + 365 * y + y / 4 - 32083
        }
        return jd
    }

    fun jdToDate(jd: Int): SolarDate {
        val a: Int
        val b: Int
        val c: Int
        if (jd > 2299160) {
            a = jd + 32044
            b = (4 * a + 3) / 146097
            c = a - (b * 146097) / 4
        } else {
            b = 0
            c = jd + 32082
        }
        val d = (4 * c + 3) / 1461
        val e = c - (1461 * d) / 4
        val m = (5 * e + 2) / 153
        val day = e - (153 * m + 2) / 5 + 1
        val month = m + 3 - 12 * (m / 10)
        val year = b * 100 + d - 4800 + m / 10
        return SolarDate(day, month, year)
    }

    fun getNewMoonDay(k: Int, timeZone: Double = TIME_ZONE): Int {
        val t = k / 1236.85
        val t2 = t * t
        val t3 = t2 * t
        val dr = PI / 180.0
        var jd1 = 2415020.75933 + 29.53058868 * k + 0.0001178 * t2 - 0.000000155 * t3
        jd1 += 0.00033 * kotlin.math.sin((166.56 + 132.87 * t - 0.009173 * t2) * dr)
        val m = 359.2242 + 29.10535608 * k - 0.0000333 * t2 - 0.00000347 * t3
        val mpr = 306.0253 + 385.81691806 * k + 0.0107306 * t2 + 0.00001236 * t3
        val f = 21.2964 + 390.67050646 * k - 0.0016528 * t2 - 0.00000239 * t3
        var c1 = (0.1734 - 0.000393 * t) * kotlin.math.sin(m * dr) + 0.0021 * kotlin.math.sin(2 * dr * m)
        c1 = c1 - 0.4068 * kotlin.math.sin(mpr * dr) + 0.0161 * kotlin.math.sin(dr * 2 * mpr)
        c1 -= 0.0004 * kotlin.math.sin(dr * 3 * mpr)
        c1 = c1 + 0.0104 * kotlin.math.sin(dr * 2 * f) - 0.0051 * kotlin.math.sin(dr * (m + mpr))
        c1 = c1 - 0.0074 * kotlin.math.sin(dr * (m - mpr)) + 0.0004 * kotlin.math.sin(dr * (2 * f + m))
        c1 = c1 - 0.0004 * kotlin.math.sin(dr * (2 * f - m)) - 0.0006 * kotlin.math.sin(dr * (2 * f + mpr))
        c1 = c1 + 0.0010 * kotlin.math.sin(dr * (2 * f - mpr)) + 0.0005 * kotlin.math.sin(dr * (2 * mpr + m))
        val deltaT = if (t < -11) {
            0.001 + 0.000839 * t + 0.0002261 * t2 - 0.00000845 * t3 - 0.000000081 * t * t3
        } else {
            -0.000278 + 0.000265 * t + 0.000262 * t2
        }
        val jdNew = jd1 + c1 - deltaT
        return floor(jdNew + 0.5 + timeZone / 24.0).toInt()
    }

    fun getSunLongitude(jdn: Int, timeZone: Double = TIME_ZONE): Int {
        val t = (jdn - 2451545.5 - timeZone / 24.0) / 36525.0
        val t2 = t * t
        val dr = PI / 180.0
        val m = 357.52910 + 35999.05030 * t - 0.0001559 * t2 - 0.00000048 * t * t2
        val l0 = 280.46645 + 36000.76983 * t + 0.0003032 * t2
        var dl = (1.914600 - 0.004817 * t - 0.000014 * t2) * kotlin.math.sin(dr * m)
        dl += (0.019993 - 0.000101 * t) * kotlin.math.sin(dr * 2 * m) + 0.000290 * kotlin.math.sin(dr * 3 * m)
        var l = (l0 + dl) * dr
        l -= PI * 2 * floor(l / (PI * 2))
        return floor(l / PI * 6.0).toInt()
    }

    fun getLunarMonth11(yy: Int, timeZone: Double = TIME_ZONE): Int {
        val off = jdFromDate(31, 12, yy) - 2415021
        val k = floor(off / 29.530588853).toInt()
        var nm = getNewMoonDay(k, timeZone)
        val sunLong = getSunLongitude(nm, timeZone)
        if (sunLong >= 9) {
            nm = getNewMoonDay(k - 1, timeZone)
        }
        return nm
    }

    fun getLeapMonthOffset(a11: Int, timeZone: Double = TIME_ZONE): Int {
        val k = floor((a11 - 2415021.076998695) / 29.530588853 + 0.5).toInt()
        var last: Int
        var i = 1
        var arc = getSunLongitude(getNewMoonDay(k + i, timeZone), timeZone)
        do {
            last = arc
            i++
            arc = getSunLongitude(getNewMoonDay(k + i, timeZone), timeZone)
        } while (arc != last && i < 14)
        return i - 1
    }

    fun convertSolar2Lunar(dd: Int, mm: Int, yy: Int, timeZone: Double = TIME_ZONE): LunarDate {
        val dayNumber = jdFromDate(dd, mm, yy)
        val k = floor((dayNumber - 2415021.076998695) / 29.530588853).toInt()
        var monthStart = getNewMoonDay(k + 1, timeZone)
        if (monthStart > dayNumber) {
            monthStart = getNewMoonDay(k, timeZone)
        }
        var a11 = getLunarMonth11(yy, timeZone)
        var b11 = a11
        var lunarYear: Int
        if (a11 >= monthStart) {
            lunarYear = yy
            a11 = getLunarMonth11(yy - 1, timeZone)
        } else {
            lunarYear = yy + 1
            b11 = getLunarMonth11(yy + 1, timeZone)
        }
        val lunarDay = dayNumber - monthStart + 1
        val diff = floor((monthStart - a11) / 29.0).toInt()
        var lunarLeap = false
        var lunarMonth = diff + 11
        if (b11 - a11 > 365) {
            val leapMonthDiff = getLeapMonthOffset(a11, timeZone)
            if (diff >= leapMonthDiff) {
                lunarMonth = diff + 10
                if (diff == leapMonthDiff) {
                    lunarLeap = true
                }
            }
        }
        if (lunarMonth > 12) {
            lunarMonth -= 12
        }
        if (lunarMonth >= 11 && diff < 4) {
            lunarYear -= 1
        }
        return LunarDate(lunarDay, lunarMonth, lunarYear, lunarLeap)
    }

    fun convertLunar2Solar(
        lunarDay: Int,
        lunarMonth: Int,
        lunarYear: Int,
        lunarLeap: Boolean = false,
        timeZone: Double = TIME_ZONE
    ): SolarDate {
        val a11: Int
        val b11: Int
        if (lunarMonth < 11) {
            a11 = getLunarMonth11(lunarYear - 1, timeZone)
            b11 = getLunarMonth11(lunarYear, timeZone)
        } else {
            a11 = getLunarMonth11(lunarYear, timeZone)
            b11 = getLunarMonth11(lunarYear + 1, timeZone)
        }
        var off = lunarMonth - 11
        if (off < 0) {
            off += 12
        }
        if (b11 - a11 > 365) {
            val leapOff = getLeapMonthOffset(a11, timeZone)
            var leapMonth = leapOff - 2
            if (leapMonth < 0) {
                leapMonth += 12
            }
            if (lunarLeap && lunarMonth != leapMonth) {
                return SolarDate(0, 0, 0)
            } else if (lunarLeap || off >= leapOff) {
                off += 1
            }
        }
        val k = floor(0.5 + (a11 - 2415021.076998695) / 29.530588853).toInt()
        val monthStart = getNewMoonDay(k + off, timeZone)
        return jdToDate(monthStart + lunarDay - 1)
    }

    fun getWeekdayName(solar: SolarDate): String {
        val jd = jdFromDate(solar.day, solar.month, solar.year)
        return WEEKDAYS[(jd + 1) % 7]
    }

    fun getShortWeekdayName(solar: SolarDate): String {
        val jd = jdFromDate(solar.day, solar.month, solar.year)
        return SHORT_WEEKDAYS[(jd + 1) % 7]
    }

    fun isShortLunarMonth(lunarMonth: Int, lunarYear: Int): Boolean {
        val candidate = convertLunar2Solar(30, lunarMonth, lunarYear, false)
        if (candidate.year <= 0) return true
        val check = convertSolar2Lunar(candidate.day, candidate.month, candidate.year)
        return check.day != 30 || check.month != lunarMonth
    }

    fun getDayCanChi(solar: SolarDate): String {
        val jd = jdFromDate(solar.day, solar.month, solar.year)
        return "${CAN[(jd + 9) % 10]} ${CHI[(jd + 1) % 12]}"
    }

    fun getYearCanChi(lunarYear: Int): String {
        return "${CAN[(lunarYear + 6) % 10]} ${CHI[(lunarYear + 8) % 12]}"
    }

    fun getMonthCanChi(lunarYear: Int, lunarMonth: Int): String {
        return "${CAN[(lunarYear * 12 + lunarMonth + 3) % 10]} ${CHI[(lunarMonth + 1) % 12]}"
    }

    /**
     * Resolves a lunar day/month in a given lunar year, gracefully falling back day 30 -> 29
     * if the target lunar month only has 29 days.
     */
    private fun resolveLunarDateInYear(day: Int, month: Int, lunarYear: Int): SolarDate {
        val candidate = convertLunar2Solar(day, month, lunarYear, false)
        if (candidate.year <= 0) return candidate
        if (day == 30) {
            val check = convertSolar2Lunar(candidate.day, candidate.month, candidate.year)
            if (check.day != 30 || check.month != month) {
                return convertLunar2Solar(29, month, lunarYear, false)
            }
        }
        return candidate
    }

    private fun isValidSolarDay(day: Int, month: Int, year: Int): Int {
        val maxDay = when (month) {
            2 -> if ((year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)) 29 else 28
            4, 6, 9, 11 -> 30
            else -> 31
        }
        return day.coerceIn(1, maxDay)
    }

    fun findNextAnniversaryOccurrence(
        event: MemorialEvent,
        todaySolar: SolarDate = todaySolarVN()
    ): UpcomingMemorial {
        val todayJd = jdFromDate(todaySolar.day, todaySolar.month, todaySolar.year)

        if (event.isLunar) {
            val todayLunar = convertSolar2Lunar(todaySolar.day, todaySolar.month, todaySolar.year)
            var nextSolar = resolveLunarDateInYear(event.day, event.month, todayLunar.year)
            var nextJd = jdFromDate(nextSolar.day, nextSolar.month, nextSolar.year)
            if (nextJd < todayJd) {
                nextSolar = resolveLunarDateInYear(event.day, event.month, todayLunar.year + 1)
                nextJd = jdFromDate(nextSolar.day, nextSolar.month, nextSolar.year)
            }
            return UpcomingMemorial(
                event = event,
                nextSolarDate = nextSolar,
                daysUntil = (nextJd - todayJd).coerceAtLeast(0)
            )
        } else {
            val dayThisYear = isValidSolarDay(event.day, event.month, todaySolar.year)
            var nextSolar = SolarDate(dayThisYear, event.month, todaySolar.year)
            var nextJd = jdFromDate(nextSolar.day, nextSolar.month, nextSolar.year)
            if (nextJd < todayJd) {
                val nextYear = todaySolar.year + 1
                nextSolar = SolarDate(isValidSolarDay(event.day, event.month, nextYear), event.month, nextYear)
                nextJd = jdFromDate(nextSolar.day, nextSolar.month, nextSolar.year)
            }
            return UpcomingMemorial(
                event = event,
                nextSolarDate = nextSolar,
                daysUntil = (nextJd - todayJd).coerceAtLeast(0)
            )
        }
    }

    fun getUpcomingMemorials(
        events: List<MemorialEvent>,
        todaySolar: SolarDate = todaySolarVN()
    ): List<UpcomingMemorial> {
        return events.map { findNextAnniversaryOccurrence(it, todaySolar) }
            .sortedWith(compareBy<UpcomingMemorial> { it.daysUntil }.thenBy { it.event.name })
    }
}
