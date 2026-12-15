package com.lichgiadinh.widget.ui

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.lichgiadinh.widget.R
import com.lichgiadinh.widget.core.AppPrefs
import com.lichgiadinh.widget.core.FootballMatch
import com.lichgiadinh.widget.core.FootballRepository
import com.lichgiadinh.widget.core.KiengCuRepository
import com.lichgiadinh.widget.core.LunarCalendar
import com.lichgiadinh.widget.core.MatchTimeBucket
import com.lichgiadinh.widget.widget.WidgetUpdater
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Read-only detail view opened when tapping the Widget info area.
 * Contains no Widget Settings UI (settings are only via App launcher or Widget long-press Edit).
 */
class WidgetDetailActivity : AppCompatActivity() {

    private lateinit var prefs: AppPrefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_widget_detail)
        applySystemBarInsets()
        prefs = AppPrefs(this)

        findViewById<Button>(R.id.btn_detail_close).setOnClickListener { finish() }
        findViewById<Button>(R.id.btn_detail_sync).setOnClickListener { syncNow(silent = false) }

        renderAll()

        if (FootballRepository.needsAutoSync(prefs.lastFootballSyncMillis) &&
            FootballRepository.isNetworkAvailable(this)
        ) {
            syncNow(silent = true)
        }
    }

    private fun syncNow(silent: Boolean) {
        if (!FootballRepository.isNetworkAvailable(this)) {
            if (!silent) Toast.makeText(this, "Không có kết nối mạng", Toast.LENGTH_SHORT).show()
            return
        }
        val btn = findViewById<Button>(R.id.btn_detail_sync)
        btn.isEnabled = false
        btn.text = "Đang tải..."
        lifecycleScope.launch {
            FootballRepository.syncMatches(this@WidgetDetailActivity, prefs)
            WidgetUpdater.updateAllWidgets(this@WidgetDetailActivity)
            btn.isEnabled = true
            btn.text = "↻ Làm mới"
            renderAll()
            if (!silent) Toast.makeText(this@WidgetDetailActivity, "Đã cập nhật lịch bóng đá", Toast.LENGTH_SHORT).show()
        }
    }

    private fun renderAll() {
        val solar = LunarCalendar.todaySolarVN()
        val lunar = LunarCalendar.convertSolar2Lunar(solar.day, solar.month, solar.year)
        val weekday = LunarCalendar.getWeekdayName(solar)
        val dayCanChi = LunarCalendar.getDayCanChi(solar)
        val monthCanChi = LunarCalendar.getMonthCanChi(lunar.year, lunar.month)
        val yearCanChi = LunarCalendar.getYearCanChi(lunar.year)

        findViewById<TextView>(R.id.tv_detail_solar).text =
            String.format(Locale.US, "%s, %02d/%02d/%04d", weekday, solar.day, solar.month, solar.year)
        findViewById<TextView>(R.id.tv_detail_lunar).text =
            String.format(
                Locale.US,
                "Âm lịch: %02d/%02d/%04d%s",
                lunar.day, lunar.month, lunar.year, if (lunar.isLeap) " (Nhuận)" else ""
            )
        findViewById<TextView>(R.id.tv_detail_canchi).text =
            "Ngày $dayCanChi • Tháng $monthCanChi • Năm $yearCanChi"

        // Kiêng cữ
        val todayKieng = KiengCuRepository.getEventForDate(this, solar, prefs)
        val tvKiengToday = findViewById<TextView>(R.id.tv_detail_kieng_today)
        val tvKiengDesc = findViewById<TextView>(R.id.tv_detail_kieng_desc)
        if (todayKieng != null) {
            tvKiengToday.text = todayKieng.summary
            tvKiengToday.setTextColor(Color.parseColor("#FFD54F"))
            tvKiengDesc.visibility = View.VISIBLE
            tvKiengDesc.text = todayKieng.description
        } else {
            tvKiengToday.text = "Hôm nay là ngày bình thường"
            tvKiengToday.setTextColor(Color.parseColor("#D5DFED"))
            tvKiengDesc.visibility = View.GONE
        }

        val kiengContainer = findViewById<LinearLayout>(R.id.container_detail_kieng_upcoming)
        kiengContainer.removeAllViews()
        val upcomingKieng = KiengCuRepository.getUpcomingEvents(this, solar, 14, prefs)
            .filter { (d, _) -> !(d.day == solar.day && d.month == solar.month && d.year == solar.year) }
            .take(5)
        if (upcomingKieng.isEmpty()) {
            kiengContainer.addView(makeLine("Không có sự kiện trong 14 ngày tới", "#8E9DB2"))
        } else {
            for ((d, ev) in upcomingKieng) {
                val l = LunarCalendar.convertSolar2Lunar(d.day, d.month, d.year)
                val line = String.format(
                    Locale.US,
                    "%02d/%02d DL (%02d/%02d AL) — %s",
                    d.day, d.month, l.day, l.month, ev.shortLabel
                )
                kiengContainer.addView(makeLine(line, "#E5ECF6"))
            }
        }

        // Memorials
        val memContainer = findViewById<LinearLayout>(R.id.container_detail_memorials)
        memContainer.removeAllViews()
        val memorials = LunarCalendar.getUpcomingMemorials(prefs.getMemorials(), solar)
        if (memorials.isEmpty()) {
            memContainer.addView(makeLine("Chưa có ngày đặc biệt nào.", "#8E9DB2"))
        } else {
            val window = prefs.memorialWindowDays
            for (u in memorials.take(8)) {
                val whenText = when (u.daysUntil) {
                    0 -> "HÔM NAY"
                    1 -> "Ngày mai"
                    else -> "còn ${u.daysUntil} ngày"
                }
                val isSoon = u.daysUntil <= window
                val prefix = (if (isSoon) "🔔 " else "") + u.event.category.icon + " "
                val color = if (isSoon) "#FFE082" else "#B8C4D6"
                val line = String.format(
                    Locale.US,
                    "%s%s • %02d/%02d %s (%02d/%02d DL • %s)",
                    prefix, u.event.name, u.event.day, u.event.month,
                    if (u.event.isLunar) "AL" else "DL",
                    u.nextSolarDate.day, u.nextSolarDate.month, whenText
                )
                memContainer.addView(makeLine(line, color, bold = isSoon))
                if (u.event.note.isNotBlank()) {
                    memContainer.addView(makeLine("    Ghi chú: ${u.event.note}", "#8E9DB2", sizeSp = 12f))
                }
            }
        }

        // Football
        val lastSync = prefs.lastFootballSyncMillis
        if (lastSync > 0L) {
            val fmt = SimpleDateFormat("HH:mm dd/MM", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
            }
            findViewById<TextView>(R.id.tv_detail_updated).text =
                "Cập nhật bóng đá: ${fmt.format(Date(lastSync))} • Giữ Widget để chỉnh cài đặt"
        }

        val matchContainer = findViewById<LinearLayout>(R.id.container_detail_matches)
        matchContainer.removeAllViews()
        val nowMillis = System.currentTimeMillis()
        val matches = FootballRepository.getDisplayMatches(prefs, nowMillis)
        if (matches.isEmpty()) {
            matchContainer.addView(
                makeLine(
                    "Không có trận HOT nào hôm nay và ngày mai. Bấm '↻ Làm mới' để tải từ 24h.com.vn.",
                    "#8E9DB2"
                )
            )
        } else {
            val sectionOrder = listOf(
                MatchTimeBucket.LIVE to "🔴 ĐANG DIỄN RA",
                MatchTimeBucket.TODAY to "🔥 HÔM NAY",
                MatchTimeBucket.TONIGHT_LATE to "🌙 ĐÊM NAY (RẠNG SÁNG MAI)",
                MatchTimeBucket.TOMORROW to "📅 NGÀY MAI",
                MatchTimeBucket.FINISHED to "✅ KẾT QUẢ ĐÃ ĐÁ"
            )
            val grouped = matches.groupBy { FootballRepository.classifyTimeBucket(it, nowMillis) }
            val padTopSection = (8 * resources.displayMetrics.density).toInt()
            var isFirstSection = true
            for ((bucket, title) in sectionOrder) {
                val list = grouped[bucket].orEmpty()
                if (list.isEmpty()) continue
                val header = makeLine(title, "#FFA73B", bold = true, sizeSp = 12f).apply {
                    setPadding(0, if (isFirstSection) 0 else padTopSection, 0, padTopSection / 2)
                }
                isFirstSection = false
                matchContainer.addView(header)

                for (m in list) {
                    val leagueColor = when (m.leagueCode) {
                        "VN_TEAM" -> "#FF8A65"
                        "VLEAGUE" -> "#FFA73B"
                        "EPL" -> "#64B5F6"
                        else -> "#4DD0E1"
                    }
                    val dt = FootballRepository.formatMatchDateTimeVN(m.kickoffMillis)
                    val timePart = if (bucket == MatchTimeBucket.TONIGHT_LATE) "$dt (rạng sáng)" else dt
                    val statusStr = when (m.status) {
                        "LIVE" -> if (m.scoreText.isNotBlank()) " • 🔴 LIVE ${m.scoreText}" else " • 🔴 LIVE"
                        "FINISHED" -> if (m.scoreText.isNotBlank()) " • FT ${m.scoreText}" else " • FT"
                        else -> ""
                    }
                    matchContainer.addView(
                        makeLine("[${m.leagueLabel}] • $timePart$statusStr", leagueColor, bold = true, sizeSp = 12f)
                    )
                    val matchup = if (m.scoreText.isNotBlank()) {
                        "    ${m.homeTeam}   ${m.scoreText}   ${m.awayTeam}"
                    } else {
                        "    ${m.homeTeam}  vs  ${m.awayTeam}"
                    }
                    matchContainer.addView(
                        makeLine(matchup, if (m.status == "FINISHED") "#D5DFED" else "#FFFFFF", bold = true, sizeSp = 13.5f)
                    )
                    if (m.channel.isNotBlank()) {
                        matchContainer.addView(
                            makeLine("    📺 ${m.channel}", "#9AA8BD", sizeSp = 12f)
                        )
                    }
                }
            }
        }
    }

    private fun makeLine(text: String, hexColor: String, bold: Boolean = false, sizeSp: Float = 13f): TextView {
        val padTop = (3 * resources.displayMetrics.density).toInt()
        return TextView(this).apply {
            this.text = text
            setTextColor(Color.parseColor(hexColor))
            textSize = sizeSp
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, padTop, 0, padTop)
        }
    }

    private fun applySystemBarInsets() {
        val root = findViewById<View>(R.id.detail_root)
        val header = findViewById<View>(R.id.detail_header_bar)
        val scroll = findViewById<View>(R.id.detail_scroll_view)

        val hLeft = header.paddingLeft
        val hTop = header.paddingTop
        val hRight = header.paddingRight
        val hBottom = header.paddingBottom

        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, windowInsets ->
            val bars = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(bars.left, 0, bars.right, 0)
            header.setPadding(hLeft, hTop + bars.top, hRight, hBottom)
            scroll.setPadding(0, 0, 0, bars.bottom)
            windowInsets
        }
    }
}
