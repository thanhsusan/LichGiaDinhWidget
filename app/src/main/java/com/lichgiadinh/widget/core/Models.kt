package com.lichgiadinh.widget.core

import java.util.UUID

data class SolarDate(
    val day: Int,
    val month: Int,
    val year: Int
)

data class LunarDate(
    val day: Int,
    val month: Int,
    val year: Int,
    val isLeap: Boolean = false
)

enum class EventCategory(val key: String, val icon: String, val label: String) {
    GIO("gio", "🕯", "Giỗ"),
    SINH_NHAT("sinh_nhat", "🎂", "Sinh nhật"),
    KHAC("khac", "⭐", "Khác");

    companion object {
        fun fromKey(key: String?): EventCategory =
            entries.firstOrNull { it.key == key } ?: GIO
    }
}

data class MemorialEvent(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val day: Int,
    val month: Int,
    val isLunar: Boolean = true,
    val note: String = "",
    val category: EventCategory = EventCategory.GIO
)

data class UpcomingMemorial(
    val event: MemorialEvent,
    val nextSolarDate: SolarDate,
    val daysUntil: Int
)

enum class KiengCuCategory(val key: String, val badge: String, val label: String) {
    VIA_PHAT("via_phat", "🔴", "Vía Phật / Bồ Tát"),
    THAP_TRAI("thap_trai", "🟡", "Thập trai giới"),
    THO_KHANG("tho_khang", "⚪", "Thọ Khang Bảo Giám");

    companion object {
        fun fromKey(key: String?): KiengCuCategory =
            entries.firstOrNull { it.key == key } ?: THO_KHANG
    }
}

data class KiengCuEvent(
    val solarKey: String, // YYYYMMDD
    val summary: String,
    val shortLabel: String,
    val description: String,
    val category: KiengCuCategory,
    val lunarDay: Int = 0,
    val lunarMonth: Int = 0
)

enum class MatchTimeBucket {
    LIVE,
    TODAY,
    TONIGHT_LATE,
    TOMORROW,
    FINISHED
}

data class FootballMatch(
    val id: String,
    val leagueCode: String, // "VN_TEAM", "VLEAGUE", "EPL", "HOT"
    val leagueLabel: String,
    val homeTeam: String,
    val awayTeam: String,
    val kickoffMillis: Long,
    val channel: String,
    val status: String = "SCHEDULED", // "SCHEDULED", "LIVE", "FINISHED"
    val scoreText: String = "",
    val isManual: Boolean = false,
    val priorityRank: Int = 4, // 1=Tuyển VN, 2=V-League, 3=NHA, 4=HOT
    val isHot: Boolean = false
)

enum class WidgetTheme(val key: String, val label: String) {
    GLASS_DARK("glass_dark", "Kính mờ Tối"),
    GLASS_LIGHT("glass_light", "Kính mờ Sáng"),
    GLASS_CLEAR("glass_clear", "Trong suốt nhẹ"),
    GLASS_NAVY("glass_navy", "Kính xanh Đêm");

    companion object {
        fun fromKey(key: String?): WidgetTheme =
            entries.firstOrNull { it.key == key } ?: GLASS_DARK
    }
}

enum class WidgetOpacity(val key: String, val label: String) {
    LIGHT("light", "Nhẹ"),
    MEDIUM("medium", "Vừa"),
    STRONG("strong", "Đậm");

    companion object {
        fun fromKey(key: String?): WidgetOpacity =
            entries.firstOrNull { it.key == key } ?: MEDIUM
    }
}

enum class WidgetTextScale(val key: String, val label: String, val deltaSp: Float) {
    COMPACT("compact", "Nhỏ gọn", -1.0f),
    NORMAL("normal", "Tiêu chuẩn", 0f),
    LARGE("large", "To rõ", 1.5f);

    companion object {
        fun fromKey(key: String?): WidgetTextScale =
            entries.firstOrNull { it.key == key } ?: NORMAL
    }
}

enum class PhotoFrameSize(val key: String, val label: String, val dpSize: Int) {
    SMALL("small", "Nhỏ", 76),
    MEDIUM("medium", "Vừa", 88),
    LARGE("large", "Lớn", 100);

    companion object {
        fun fromKey(key: String?): PhotoFrameSize =
            entries.firstOrNull { it.key == key } ?: MEDIUM
    }
}

enum class PhotoTapMode(val key: String, val label: String) {
    POPUP_BRIGHT_QR("popup", "Mở phóng to sáng rõ (quét QR nhanh)"),
    TOGGLE_IN_WIDGET("toggle", "Đổi trực tiếp ngay trong ô vuông Widget");

    companion object {
        fun fromKey(key: String?): PhotoTapMode =
            entries.firstOrNull { it.key == key } ?: POPUP_BRIGHT_QR
    }
}

data class RemoteConfig(
    val configVersion: Int = 1,
    val updatedAt: String = "",
    val bongda24hUrl: String = "https://bongda24h.vn/bong-da/lich-thi-dau.html",
    val jsonFeedUrl: String = DEFAULT_JSON_FEED_URL,
    val teamShortNames: Map<String, String> = emptyMap(),
    val channelShortNames: Map<String, String> = emptyMap(),
    val vnTeamKeywords: List<String> = emptyList(),
    val vleagueLeagueIds: Set<Int> = setOf(25),
    val eplLeagueIds: Set<Int> = setOf(1),
    val hotLeagueKeywords: List<String> = listOf("champions league", "cúp c1"),
    val remoteIcsUrl: String = "",
    val remoteIcsVersion: Int = 0,
    val announcement: String = ""
) {
    companion object {
        const val DEFAULT_JSON_FEED_URL =
            "https://raw.githubusercontent.com/thanhsusan/LichGiaDinhWidget/main/remote/football.json"
    }
}

data class RemoteVersionInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val releaseNotes: String = "",
    val mandatory: Boolean = false
)

