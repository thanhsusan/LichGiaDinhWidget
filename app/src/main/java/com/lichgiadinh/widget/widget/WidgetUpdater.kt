package com.lichgiadinh.widget.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.lichgiadinh.widget.R
import com.lichgiadinh.widget.core.AppPrefs
import com.lichgiadinh.widget.core.FootballMatch
import com.lichgiadinh.widget.core.FootballRepository
import com.lichgiadinh.widget.core.ImageFrameHelper
import com.lichgiadinh.widget.core.KiengCuCategory
import com.lichgiadinh.widget.core.KiengCuEvent
import com.lichgiadinh.widget.core.KiengCuRepository
import com.lichgiadinh.widget.core.LunarCalendar
import com.lichgiadinh.widget.core.PhotoFrameSize
import com.lichgiadinh.widget.core.PhotoTapMode
import com.lichgiadinh.widget.core.RemoteConfig
import com.lichgiadinh.widget.core.RemoteConfigRepository
import com.lichgiadinh.widget.core.SolarDate
import com.lichgiadinh.widget.core.UpcomingMemorial
import com.lichgiadinh.widget.core.WidgetOpacity
import com.lichgiadinh.widget.core.WidgetTextScale
import com.lichgiadinh.widget.core.WidgetTheme
import com.lichgiadinh.widget.ui.QrOverlayActivity
import com.lichgiadinh.widget.ui.WidgetDetailActivity
import java.util.Locale

object WidgetUpdater {

    fun updateAllWidgets(context: Context) {
        val mgr = AppWidgetManager.getInstance(context)
        val compactIds = mgr.getAppWidgetIds(ComponentName(context, WidgetCompactProvider::class.java))
        val largeIds = mgr.getAppWidgetIds(ComponentName(context, WidgetLargeProvider::class.java))

        if (compactIds.isNotEmpty()) {
            updateCompactWidgets(context, mgr, compactIds)
        }
        if (largeIds.isNotEmpty()) {
            updateLargeWidgets(context, mgr, largeIds)
        }
    }

    fun updateCompactWidgets(context: Context, mgr: AppWidgetManager, widgetIds: IntArray) {
        val state = buildSnapshot(context)
        val detailIntent = openDetailPendingIntent(context)
        val photoIntent = photoClickPendingIntent(context, state.tapMode, state.hasFeaturedPhoto)

        for (id in widgetIds) {
            val rv = RemoteViews(context.packageName, R.layout.widget_compact)
            applyThemeAndScale(rv, state, isLarge = false)

            rv.setTextViewText(R.id.tv_solar_date, state.compactSolarTitle)
            rv.setTextViewText(R.id.tv_lunar_date, state.compactLunarTitle)

            // 1. Kiêng cữ: strictly hidden on normal days
            if (state.kiengCu != null) {
                rv.setViewVisibility(R.id.tv_kieng_cu, View.VISIBLE)
                rv.setTextViewText(R.id.tv_kieng_cu, state.kiengCu.shortLabel)
                rv.setTextColor(R.id.tv_kieng_cu, kiengCuColor(state.kiengCu.category, state.theme == WidgetTheme.GLASS_LIGHT))
            } else {
                rv.setViewVisibility(R.id.tv_kieng_cu, View.GONE)
            }

            // 2. Memorial: strictly hidden if none within memorialWindowDays (default 7 days)
            val m0 = state.upcomingMemorials.firstOrNull()
            if (m0 != null) {
                rv.setViewVisibility(R.id.tv_memorial, View.VISIBLE)
                rv.setTextViewText(R.id.tv_memorial, formatMemorialCompact(m0))
            } else {
                rv.setViewVisibility(R.id.tv_memorial, View.GONE)
            }

            // 3. Football distribution: balance left column & full-width bottom line (hide FINISHED on compact)
            if (state.showFootball) {
                val allowed = state.activeMatches.take(state.compactMaxMatches)
                if (allowed.isEmpty()) {
                    rv.setViewVisibility(R.id.tv_match_1, View.VISIBLE)
                    val emptyMsg = if (state.finishedMatches.isNotEmpty()) {
                        "⚽ Hết trận sắp đá • Bấm xem ${state.finishedMatches.size} kết quả"
                    } else {
                        "⚽ Hôm nay & mai chưa có trận HOT"
                    }
                    rv.setTextViewText(R.id.tv_match_1, emptyMsg)
                    rv.setViewVisibility(R.id.tv_match_2, View.GONE)
                    rv.setViewVisibility(R.id.tv_match_bottom, View.GONE)
                } else {
                    val hasBothSpecial = state.kiengCu != null && m0 != null
                    if (hasBothSpecial) {
                        // Left already has 2 special lines -> put 1 match on left, 1 on full-width bottom
                        bindMatchLine(rv, R.id.tv_match_1, allowed.getOrNull(0), state.nowMillis, state.showMatchChannel, state.remoteConfig)
                        rv.setViewVisibility(R.id.tv_match_2, View.GONE)
                        bindMatchLine(rv, R.id.tv_match_bottom, allowed.getOrNull(1), state.nowMillis, state.showMatchChannel, state.remoteConfig)
                    } else if (allowed.size <= 2) {
                        // Keep 1 match on left + 1 on full-width bottom if Kiêng cữ or Ngày ĐB is shown,
                        // or both cleanly on left with full wrapping when space allows
                        bindMatchLine(rv, R.id.tv_match_1, allowed.getOrNull(0), state.nowMillis, state.showMatchChannel, state.remoteConfig)
                        if (state.kiengCu != null || m0 != null) {
                            rv.setViewVisibility(R.id.tv_match_2, View.GONE)
                            bindMatchLine(rv, R.id.tv_match_bottom, allowed.getOrNull(1), state.nowMillis, state.showMatchChannel, state.remoteConfig)
                        } else {
                            bindMatchLine(rv, R.id.tv_match_2, allowed.getOrNull(1), state.nowMillis, state.showMatchChannel, state.remoteConfig)
                            rv.setViewVisibility(R.id.tv_match_bottom, View.GONE)
                        }
                    } else {
                        bindMatchLine(rv, R.id.tv_match_1, allowed.getOrNull(0), state.nowMillis, state.showMatchChannel, state.remoteConfig)
                        bindMatchLine(rv, R.id.tv_match_2, allowed.getOrNull(1), state.nowMillis, state.showMatchChannel, state.remoteConfig)
                        bindMatchLine(rv, R.id.tv_match_bottom, allowed.getOrNull(2), state.nowMillis, state.showMatchChannel, state.remoteConfig)
                    }
                }
            } else {
                rv.setViewVisibility(R.id.tv_match_1, View.GONE)
                rv.setViewVisibility(R.id.tv_match_2, View.GONE)
                rv.setViewVisibility(R.id.tv_match_bottom, View.GONE)
            }

            // 4. Right Photo Frame
            bindPhotoFrame(context, rv, state, maxContainerDp = 96)

            // 5. Click actions: tapping info opens read-only WidgetDetailActivity (NOT Settings)
            rv.setOnClickPendingIntent(R.id.layout_header, detailIntent)
            rv.setOnClickPendingIntent(R.id.layout_info_left, detailIntent)
            rv.setOnClickPendingIntent(R.id.tv_match_bottom, detailIntent)
            rv.setOnClickPendingIntent(R.id.iv_photo_square, photoIntent)

            mgr.updateAppWidget(id, rv)
        }
    }

    fun updateLargeWidgets(context: Context, mgr: AppWidgetManager, widgetIds: IntArray) {
        val state = buildSnapshot(context)
        val detailIntent = openDetailPendingIntent(context)
        val photoIntent = photoClickPendingIntent(context, state.tapMode, state.hasFeaturedPhoto)

        for (id in widgetIds) {
            val rv = RemoteViews(context.packageName, R.layout.widget_large)
            applyThemeAndScale(rv, state, isLarge = true)

            rv.setTextViewText(R.id.tv_solar_date, state.largeSolarTitle)
            rv.setTextViewText(R.id.tv_lunar_date, state.largeLunarTitle)

            if (state.kiengCu != null) {
                rv.setViewVisibility(R.id.tv_kieng_cu, View.VISIBLE)
                rv.setTextViewText(R.id.tv_kieng_cu, state.kiengCu.shortLabel)
                rv.setTextColor(R.id.tv_kieng_cu, kiengCuColor(state.kiengCu.category, state.theme == WidgetTheme.GLASS_LIGHT))
            } else {
                rv.setViewVisibility(R.id.tv_kieng_cu, View.GONE)
            }

            val m0 = state.upcomingMemorials.getOrNull(0)
            val m1 = state.upcomingMemorials.getOrNull(1)
            if (m0 != null) {
                rv.setViewVisibility(R.id.tv_section_memorial, View.VISIBLE)
                rv.setTextViewText(R.id.tv_section_memorial, "NGÀY ĐẶC BIỆT (${state.memorialWindowDays} NGÀY TỚI)")
                rv.setViewVisibility(R.id.tv_memorial_1, View.VISIBLE)
                rv.setTextViewText(R.id.tv_memorial_1, formatMemorialCompact(m0))
            } else {
                rv.setViewVisibility(R.id.tv_section_memorial, View.GONE)
                rv.setViewVisibility(R.id.tv_memorial_1, View.GONE)
            }
            if (m1 != null) {
                rv.setViewVisibility(R.id.tv_memorial_2, View.VISIBLE)
                rv.setTextViewText(R.id.tv_memorial_2, formatMemorialCompact(m1))
            } else {
                rv.setViewVisibility(R.id.tv_memorial_2, View.GONE)
            }

            rv.setViewVisibility(
                R.id.tv_normal_day_note,
                if (state.kiengCu == null && m0 == null) View.VISIBLE else View.GONE
            )

            if (state.showFootball) {
                rv.setViewVisibility(R.id.layout_lists_area, View.VISIBLE)
                val matchViews = listOf(
                    R.id.tv_match_1, R.id.tv_match_2, R.id.tv_match_3, R.id.tv_match_4, R.id.tv_match_5
                )
                if (state.activeMatches.isNotEmpty()) {
                    rv.setTextViewText(R.id.tv_section_football, "BÓNG ĐÁ HOT • ĐANG ĐÁ & SẮP ĐÁ")
                    matchViews.forEachIndexed { idx, viewId ->
                        bindMatchLine(rv, viewId, state.activeMatches.getOrNull(idx), state.nowMillis, state.showMatchChannel, state.remoteConfig)
                    }
                } else if (state.finishedMatches.isNotEmpty()) {
                    rv.setTextViewText(R.id.tv_section_football, "BÓNG ĐÁ • KẾT QUẢ HÔM NAY")
                    val recentFinished = state.finishedMatches.take(3)
                    matchViews.forEachIndexed { idx, viewId ->
                        bindMatchLine(rv, viewId, recentFinished.getOrNull(idx), state.nowMillis, state.showMatchChannel, state.remoteConfig)
                    }
                } else {
                    rv.setTextViewText(R.id.tv_section_football, "BÓNG ĐÁ HOT • ĐANG ĐÁ & SẮP ĐÁ")
                    rv.setViewVisibility(R.id.tv_match_1, View.VISIBLE)
                    rv.setTextViewText(R.id.tv_match_1, "⚽ Hôm nay & mai chưa có trận HOT • Bấm xem chi tiết")
                    matchViews.drop(1).forEach { rv.setViewVisibility(it, View.GONE) }
                }
            } else {
                rv.setViewVisibility(R.id.layout_lists_area, View.GONE)
            }

            bindPhotoFrame(context, rv, state, maxContainerDp = 100)

            rv.setOnClickPendingIntent(R.id.layout_header, detailIntent)
            rv.setOnClickPendingIntent(R.id.layout_info_left, detailIntent)
            rv.setOnClickPendingIntent(R.id.layout_lists_area, detailIntent)
            rv.setOnClickPendingIntent(R.id.iv_photo_square, photoIntent)

            mgr.updateAppWidget(id, rv)
        }
    }

    private fun bindPhotoFrame(context: Context, rv: RemoteViews, state: WidgetSnapshot, maxContainerDp: Int) {
        if (!state.showPhotoFrame) {
            rv.setViewVisibility(R.id.frame_photo, View.GONE)
            return
        }
        rv.setViewVisibility(R.id.frame_photo, View.VISIBLE)
        val density = context.resources.displayMetrics.density
        val padDp = ((maxContainerDp - state.photoFrameSize.dpSize).coerceAtLeast(0)) / 2
        val padPx = (padDp * density).toInt()
        rv.setViewPadding(R.id.frame_photo, padPx, padPx, padPx, padPx)
        rv.setImageViewBitmap(R.id.iv_photo_square, state.squareBitmap)
        rv.setViewVisibility(
            R.id.tv_qr_badge,
            if (state.showQrInWidget && state.hasFeaturedPhoto) View.VISIBLE else View.GONE
        )
    }

    private fun bindMatchLine(
        rv: RemoteViews,
        viewId: Int,
        match: FootballMatch?,
        nowMillis: Long,
        showChannel: Boolean,
        remoteConfig: RemoteConfig
    ) {
        if (match != null) {
            rv.setViewVisibility(viewId, View.VISIBLE)
            rv.setTextViewText(viewId, FootballRepository.formatCompactMatchLine(match, nowMillis, showChannel, remoteConfig))
        } else {
            rv.setViewVisibility(viewId, View.GONE)
        }
    }

    private fun applyThemeAndScale(rv: RemoteViews, state: WidgetSnapshot, isLarge: Boolean) {
        val bgRes = resolveBackgroundDrawable(state.theme, state.opacity)
        rv.setInt(R.id.widget_root, "setBackgroundResource", bgRes)

        val isLight = state.theme == WidgetTheme.GLASS_LIGHT
        val primaryText = if (isLight) Color.parseColor("#18202C") else Color.WHITE
        val lunarText = if (isLight) Color.parseColor("#B94A00") else Color.parseColor("#FFA73B")
        val memorialText = if (isLight) Color.parseColor("#7A4500") else Color.parseColor("#FFE082")
        val matchText = if (isLight) Color.parseColor("#253042") else Color.parseColor("#F0FFFFFF")

        rv.setTextColor(R.id.tv_solar_date, primaryText)
        rv.setTextColor(R.id.tv_clock, primaryText)
        rv.setTextColor(R.id.tv_lunar_date, lunarText)
        rv.setTextColor(R.id.tv_match_1, matchText)
        rv.setTextColor(R.id.tv_match_2, matchText)

        val d = state.textScale.deltaSp
        if (isLarge) {
            rv.setTextColor(R.id.tv_memorial_1, memorialText)
            rv.setTextColor(R.id.tv_memorial_2, memorialText)
            rv.setTextColor(R.id.tv_match_3, matchText)
            rv.setTextColor(R.id.tv_match_4, matchText)
            rv.setTextColor(R.id.tv_match_5, matchText)
            rv.setTextColor(R.id.tv_section_memorial, lunarText)
            rv.setTextColor(R.id.tv_section_football, lunarText)
            rv.setTextColor(R.id.tv_normal_day_note, if (isLight) Color.parseColor("#556070") else Color.parseColor("#A8FFFFFF"))

            rv.setTextViewTextSize(R.id.tv_solar_date, TypedValue.COMPLEX_UNIT_SP, 14.5f + d)
            rv.setTextViewTextSize(R.id.tv_lunar_date, TypedValue.COMPLEX_UNIT_SP, 12f + d)
            rv.setTextViewTextSize(R.id.tv_kieng_cu, TypedValue.COMPLEX_UNIT_SP, 12f + d)
            rv.setTextViewTextSize(R.id.tv_memorial_1, TypedValue.COMPLEX_UNIT_SP, 12f + d)
            rv.setTextViewTextSize(R.id.tv_memorial_2, TypedValue.COMPLEX_UNIT_SP, 12f + d)
            listOf(R.id.tv_match_1, R.id.tv_match_2, R.id.tv_match_3, R.id.tv_match_4, R.id.tv_match_5).forEach {
                rv.setTextViewTextSize(it, TypedValue.COMPLEX_UNIT_SP, 11.5f + d)
            }
        } else {
            rv.setTextColor(R.id.tv_memorial, memorialText)
            rv.setTextColor(R.id.tv_match_bottom, matchText)

            rv.setTextViewTextSize(R.id.tv_solar_date, TypedValue.COMPLEX_UNIT_SP, 13.5f + d)
            rv.setTextViewTextSize(R.id.tv_lunar_date, TypedValue.COMPLEX_UNIT_SP, 11.5f + d)
            rv.setTextViewTextSize(R.id.tv_kieng_cu, TypedValue.COMPLEX_UNIT_SP, 11.5f + d)
            rv.setTextViewTextSize(R.id.tv_memorial, TypedValue.COMPLEX_UNIT_SP, 11.5f + d)
            rv.setTextViewTextSize(R.id.tv_match_1, TypedValue.COMPLEX_UNIT_SP, 11.5f + d)
            rv.setTextViewTextSize(R.id.tv_match_2, TypedValue.COMPLEX_UNIT_SP, 11.5f + d)
            rv.setTextViewTextSize(R.id.tv_match_bottom, TypedValue.COMPLEX_UNIT_SP, 11.5f + d)
        }
    }

    private fun kiengCuColor(category: KiengCuCategory, isLightBg: Boolean): Int {
        return if (isLightBg) {
            when (category) {
                KiengCuCategory.VIA_PHAT -> Color.parseColor("#B71C1C")
                KiengCuCategory.THAP_TRAI -> Color.parseColor("#9A5B00")
                KiengCuCategory.THO_KHANG -> Color.parseColor("#37474F")
            }
        } else {
            when (category) {
                KiengCuCategory.VIA_PHAT -> Color.parseColor("#FF8A80")
                KiengCuCategory.THAP_TRAI -> Color.parseColor("#FFD54F")
                KiengCuCategory.THO_KHANG -> Color.parseColor("#E0E6F0")
            }
        }
    }

    private fun resolveBackgroundDrawable(theme: WidgetTheme, opacity: WidgetOpacity): Int {
        return when (theme) {
            WidgetTheme.GLASS_DARK -> when (opacity) {
                WidgetOpacity.LIGHT -> R.drawable.bg_widget_glass_dark_light
                WidgetOpacity.MEDIUM -> R.drawable.bg_widget_glass_dark
                WidgetOpacity.STRONG -> R.drawable.bg_widget_glass_dark_strong
            }
            WidgetTheme.GLASS_LIGHT -> when (opacity) {
                WidgetOpacity.LIGHT -> R.drawable.bg_widget_glass_light_light
                WidgetOpacity.MEDIUM -> R.drawable.bg_widget_glass_light
                WidgetOpacity.STRONG -> R.drawable.bg_widget_glass_light_strong
            }
            WidgetTheme.GLASS_CLEAR -> when (opacity) {
                WidgetOpacity.LIGHT -> R.drawable.bg_widget_glass_clear_light
                WidgetOpacity.MEDIUM -> R.drawable.bg_widget_glass_clear
                WidgetOpacity.STRONG -> R.drawable.bg_widget_glass_clear_strong
            }
            WidgetTheme.GLASS_NAVY -> when (opacity) {
                WidgetOpacity.LIGHT -> R.drawable.bg_widget_glass_navy_light
                WidgetOpacity.MEDIUM -> R.drawable.bg_widget_glass_navy
                WidgetOpacity.STRONG -> R.drawable.bg_widget_glass_navy_strong
            }
        }
    }

    private fun openDetailPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, WidgetDetailActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            250,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun photoClickPendingIntent(
        context: Context,
        tapMode: PhotoTapMode,
        hasFeaturedPhoto: Boolean
    ): PendingIntent {
        if (!hasFeaturedPhoto || tapMode == PhotoTapMode.POPUP_BRIGHT_QR) {
            val intent = Intent(context, QrOverlayActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                301,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        return WidgetScheduler.broadcastPendingIntent(context, 302, WidgetScheduler.ACTION_TOGGLE_QR)
    }

    private data class WidgetSnapshot(
        val todaySolar: SolarDate,
        val compactSolarTitle: String,
        val compactLunarTitle: String,
        val largeSolarTitle: String,
        val largeLunarTitle: String,
        val kiengCu: KiengCuEvent?,
        val upcomingMemorials: List<UpcomingMemorial>,
        val memorialWindowDays: Int,
        val showFootball: Boolean,
        val showMatchChannel: Boolean,
        val compactMaxMatches: Int,
        val activeMatches: List<FootballMatch>,
        val finishedMatches: List<FootballMatch>,
        val nowMillis: Long,
        val showPhotoFrame: Boolean,
        val photoFrameSize: PhotoFrameSize,
        val squareBitmap: Bitmap,
        val theme: WidgetTheme,
        val opacity: WidgetOpacity,
        val textScale: WidgetTextScale,
        val tapMode: PhotoTapMode,
        val showQrInWidget: Boolean,
        val hasFeaturedPhoto: Boolean,
        val remoteConfig: RemoteConfig
    )

    private fun buildSnapshot(context: Context): WidgetSnapshot {
        val prefs = AppPrefs(context)
        val remoteConfig = RemoteConfigRepository.getCachedConfig(prefs)
        val now = System.currentTimeMillis()
        val solar = LunarCalendar.todaySolarVN()
        val lunar = LunarCalendar.convertSolar2Lunar(solar.day, solar.month, solar.year)
        val shortDay = LunarCalendar.getShortWeekdayName(solar)
        val dayCanChi = LunarCalendar.getDayCanChi(solar)
        val yearCanChi = LunarCalendar.getYearCanChi(lunar.year)

        val compactSolarTitle = String.format(Locale.US, "%s, %02d/%02d", shortDay, solar.day, solar.month)
        val leapTag = if (lunar.isLeap) "N" else ""
        val compactLunarTitle = String.format(
            Locale.US,
            "• %02d/%02d%s AL • %s",
            lunar.day, lunar.month, leapTag, dayCanChi
        )

        val largeSolarTitle = String.format(Locale.US, "%s, %02d/%02d/%04d", shortDay, solar.day, solar.month, solar.year)
        val largeLunarTitle = String.format(
            Locale.US,
            "%02d/%02d%s AL • %s • %s",
            lunar.day, lunar.month, leapTag, dayCanChi, yearCanChi
        )

        val kiengCu = KiengCuRepository.getEventForDate(context, solar, prefs)

        val windowDays = prefs.memorialWindowDays
        val memorials = if (prefs.showMemorials) {
            LunarCalendar.getUpcomingMemorials(prefs.getMemorials(), solar)
                .filter { it.daysUntil <= windowDays }
        } else {
            emptyList()
        }

        val activeMatches = if (prefs.showFootball) {
            FootballRepository.getWidgetMatches(prefs, now)
        } else {
            emptyList()
        }
        val finishedMatches = if (prefs.showFootball) {
            FootballRepository.getFinishedMatches(prefs, now)
        } else {
            emptyList()
        }

        val hasFeatured = ImageFrameHelper.hasFeaturedPhoto(context)
        if (prefs.isShowingQrInWidget && prefs.qrWidgetExpireMillis in 1..now) {
            prefs.isShowingQrInWidget = false
            prefs.qrWidgetExpireMillis = 0L
        }
        val showQr = prefs.photoTapMode == PhotoTapMode.TOGGLE_IN_WIDGET &&
            prefs.isShowingQrInWidget &&
            hasFeatured

        val photoFile = if (showQr) {
            ImageFrameHelper.getFeaturedFile(context)
        } else {
            val slides = ImageFrameHelper.listSlideshowPhotos(context)
            if (slides.isNotEmpty()) {
                val idx = (prefs.currentSlideIndex % slides.size + slides.size) % slides.size
                slides[idx]
            } else {
                null
            }
        }

        val bitmap = ImageFrameHelper.renderWidgetSquareBitmap(
            file = photoFile,
            isQrMode = showQr,
            sizePx = 360,
            cornerRadiusPx = 56f
        )

        return WidgetSnapshot(
            todaySolar = solar,
            compactSolarTitle = compactSolarTitle,
            compactLunarTitle = compactLunarTitle,
            largeSolarTitle = largeSolarTitle,
            largeLunarTitle = largeLunarTitle,
            kiengCu = kiengCu,
            upcomingMemorials = memorials,
            memorialWindowDays = windowDays,
            showFootball = prefs.showFootball,
            showMatchChannel = prefs.showMatchChannel,
            compactMaxMatches = prefs.compactMaxMatches,
            activeMatches = activeMatches,
            finishedMatches = finishedMatches,
            nowMillis = now,
            showPhotoFrame = prefs.showPhotoFrame,
            photoFrameSize = prefs.photoFrameSize,
            squareBitmap = bitmap,
            theme = prefs.widgetTheme,
            opacity = prefs.widgetOpacity,
            textScale = prefs.widgetTextScale,
            tapMode = prefs.photoTapMode,
            showQrInWidget = showQr,
            hasFeaturedPhoto = hasFeatured,
            remoteConfig = remoteConfig
        )
    }

    private fun formatMemorialCompact(item: UpcomingMemorial): String {
        val e = item.event
        val typeTag = if (e.isLunar) "AL" else "DL"
        val whenText = when (item.daysUntil) {
            0 -> "Hôm nay"
            1 -> "Mai"
            else -> "${item.daysUntil}ng"
        }
        return String.format(
            Locale.US,
            "%s %s • %02d/%02d %s (%s)",
            e.category.icon, e.name, e.day, e.month, typeTag, whenText
        )
    }
}
