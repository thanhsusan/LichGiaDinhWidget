package com.lichgiadinh.widget.core

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

class AppPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getMemorials(): List<MemorialEvent> {
        migrateSeedV2()
        val raw = prefs.getString(KEY_MEMORIALS, null)
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        MemorialEvent(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            day = o.optInt("day", 1).coerceIn(1, 31),
                            month = o.optInt("month", 1).coerceIn(1, 12),
                            isLunar = o.optBoolean("isLunar", true),
                            note = o.optString("note", ""),
                            category = EventCategory.fromKey(o.optString("category", "gio"))
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveMemorials(list: List<MemorialEvent>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("day", item.day)
                    put("month", item.month)
                    put("isLunar", item.isLunar)
                    put("note", item.note)
                    put("category", item.category.key)
                }
            )
        }
        prefs.edit()
            .putString(KEY_MEMORIALS, arr.toString())
            .putBoolean(KEY_MEMORIALS_INITIALIZED, true)
            .apply()
    }

    fun getFootballMatches(): List<FootballMatch> {
        val raw = prefs.getString(KEY_FOOTBALL, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        FootballMatch(
                            id = o.optString("id"),
                            leagueCode = o.optString("leagueCode", "HOT"),
                            leagueLabel = o.optString("leagueLabel", ""),
                            homeTeam = o.optString("homeTeam"),
                            awayTeam = o.optString("awayTeam"),
                            kickoffMillis = o.optLong("kickoffMillis", 0L),
                            channel = o.optString("channel", ""),
                            status = o.optString("status", "SCHEDULED"),
                            scoreText = o.optString("scoreText", ""),
                            isManual = o.optBoolean("isManual", false),
                            priorityRank = o.optInt("priorityRank", 4),
                            isHot = o.optBoolean("isHot", false)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveFootballMatches(list: List<FootballMatch>, updateSyncTime: Boolean = true) {
        val arr = JSONArray()
        for (m in list) {
            arr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("leagueCode", m.leagueCode)
                    put("leagueLabel", m.leagueLabel)
                    put("homeTeam", m.homeTeam)
                    put("awayTeam", m.awayTeam)
                    put("kickoffMillis", m.kickoffMillis)
                    put("channel", m.channel)
                    put("status", m.status)
                    put("scoreText", m.scoreText)
                    put("isManual", m.isManual)
                    put("priorityRank", m.priorityRank)
                    put("isHot", m.isHot)
                }
            )
        }
        val editor = prefs.edit().putString(KEY_FOOTBALL, arr.toString())
        if (updateSyncTime) {
            editor.putLong(KEY_LAST_SYNC, System.currentTimeMillis())
        }
        editor.apply()
    }

    var lastFootballSyncMillis: Long
        get() = prefs.getLong(KEY_LAST_SYNC, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_SYNC, value).apply()

    // Kiêng Cữ settings
    var showKiengCu: Boolean
        get() = prefs.getBoolean(KEY_SHOW_KIENG_CU, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_KIENG_CU, value).apply()

    var showViaPhat: Boolean
        get() = prefs.getBoolean(KEY_SHOW_VIA_PHAT, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_VIA_PHAT, value).apply()

    var showThapTrai: Boolean
        get() = prefs.getBoolean(KEY_SHOW_THAP_TRAI, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_THAP_TRAI, value).apply()

    var showThoKhang: Boolean
        get() = prefs.getBoolean(KEY_SHOW_THO_KHANG, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_THO_KHANG, value).apply()

    // Memorial settings (default: show within 7 days)
    var showMemorials: Boolean
        get() = prefs.getBoolean(KEY_SHOW_MEMORIALS, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_MEMORIALS, value).apply()

    var memorialWindowDays: Int
        get() = prefs.getInt(KEY_MEMORIAL_WINDOW_DAYS, 7)
        set(value) = prefs.edit().putInt(KEY_MEMORIAL_WINDOW_DAYS, value).apply()

    // Football settings
    var showFootball: Boolean
        get() = prefs.getBoolean(KEY_SHOW_FOOTBALL, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_FOOTBALL, value).apply()

    var showMatchChannel: Boolean
        get() = prefs.getBoolean(KEY_SHOW_MATCH_CHANNEL, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_MATCH_CHANNEL, value).apply()

    var onlyHotMatches: Boolean
        get() = prefs.getBoolean(KEY_ONLY_HOT_MATCHES, true)
        set(value) = prefs.edit().putBoolean(KEY_ONLY_HOT_MATCHES, value).apply()

    var compactMaxMatches: Int
        get() = prefs.getInt(KEY_COMPACT_MAX_MATCHES, 3).coerceIn(1, 3)
        set(value) = prefs.edit().putInt(KEY_COMPACT_MAX_MATCHES, value.coerceIn(1, 3)).apply()

    var enabledFootballGroups: Set<String>
        get() = prefs.getStringSet(KEY_ENABLED_GROUPS, DEFAULT_FOOTBALL_GROUPS) ?: DEFAULT_FOOTBALL_GROUPS
        set(value) = prefs.edit().putStringSet(KEY_ENABLED_GROUPS, value).apply()

    var favoriteTeams: String
        get() = prefs.getString(KEY_FAVORITE_TEAMS, "") ?: ""
        set(value) = prefs.edit().putString(KEY_FAVORITE_TEAMS, value.trim()).apply()

    // Appearance & Photo Frame settings
    var showPhotoFrame: Boolean
        get() = prefs.getBoolean(KEY_SHOW_PHOTO_FRAME, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_PHOTO_FRAME, value).apply()

    var photoFrameSize: PhotoFrameSize
        get() = PhotoFrameSize.fromKey(prefs.getString(KEY_PHOTO_FRAME_SIZE, PhotoFrameSize.MEDIUM.key))
        set(value) = prefs.edit().putString(KEY_PHOTO_FRAME_SIZE, value.key).apply()

    var widgetTheme: WidgetTheme
        get() = WidgetTheme.fromKey(prefs.getString(KEY_THEME, WidgetTheme.GLASS_DARK.key))
        set(value) = prefs.edit().putString(KEY_THEME, value.key).apply()

    var widgetOpacity: WidgetOpacity
        get() = WidgetOpacity.fromKey(prefs.getString(KEY_OPACITY, WidgetOpacity.MEDIUM.key))
        set(value) = prefs.edit().putString(KEY_OPACITY, value.key).apply()

    var widgetTextScale: WidgetTextScale
        get() = WidgetTextScale.fromKey(prefs.getString(KEY_TEXT_SCALE, WidgetTextScale.NORMAL.key))
        set(value) = prefs.edit().putString(KEY_TEXT_SCALE, value.key).apply()

    var photoTapMode: PhotoTapMode
        get() = PhotoTapMode.fromKey(prefs.getString(KEY_PHOTO_TAP_MODE, PhotoTapMode.POPUP_BRIGHT_QR.key))
        set(value) = prefs.edit().putString(KEY_PHOTO_TAP_MODE, value.key).apply()

    var slideIntervalMinutes: Int
        get() = prefs.getInt(KEY_SLIDE_INTERVAL, 15)
        set(value) = prefs.edit().putInt(KEY_SLIDE_INTERVAL, value).apply()

    var currentSlideIndex: Int
        get() = prefs.getInt(KEY_SLIDE_INDEX, 0)
        set(value) = prefs.edit().putInt(KEY_SLIDE_INDEX, value).apply()

    var isShowingQrInWidget: Boolean
        get() = prefs.getBoolean(KEY_SHOWING_QR_IN_WIDGET, false)
        set(value) = prefs.edit().putBoolean(KEY_SHOWING_QR_IN_WIDGET, value).apply()

    var qrWidgetExpireMillis: Long
        get() = prefs.getLong(KEY_QR_EXPIRE_MILLIS, 0L)
        set(value) = prefs.edit().putLong(KEY_QR_EXPIRE_MILLIS, value).apply()

    // Remote Config & Self-Update settings
    var remoteConfigUrl: String
        get() = prefs.getString(KEY_REMOTE_CONFIG_URL, DEFAULT_REMOTE_CONFIG_URL) ?: DEFAULT_REMOTE_CONFIG_URL
        set(value) = prefs.edit().putString(KEY_REMOTE_CONFIG_URL, value.trim().ifBlank { DEFAULT_REMOTE_CONFIG_URL }).apply()

    var remoteVersionUrl: String
        get() = prefs.getString(KEY_REMOTE_VERSION_URL, DEFAULT_REMOTE_VERSION_URL) ?: DEFAULT_REMOTE_VERSION_URL
        set(value) = prefs.edit().putString(KEY_REMOTE_VERSION_URL, value.trim().ifBlank { DEFAULT_REMOTE_VERSION_URL }).apply()

    var cachedRemoteConfigJson: String
        get() = prefs.getString(KEY_CACHED_REMOTE_CONFIG, "") ?: ""
        set(value) = prefs.edit().putString(KEY_CACHED_REMOTE_CONFIG, value).apply()

    var lastRemoteConfigSyncMillis: Long
        get() = prefs.getLong(KEY_LAST_REMOTE_CONFIG_SYNC, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_REMOTE_CONFIG_SYNC, value).apply()

    var appliedRemoteIcsVersion: Int
        get() = prefs.getInt(KEY_APPLIED_REMOTE_ICS_VER, 0)
        set(value) = prefs.edit().putInt(KEY_APPLIED_REMOTE_ICS_VER, value).apply()

    var lastUpdateCheckMillis: Long
        get() = prefs.getLong(KEY_LAST_UPDATE_CHECK, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_UPDATE_CHECK, value).apply()

    /**
     * Chạy 1 lần: xóa dữ liệu mẫu cũ (sample-*) và nạp danh sách giỗ + sinh nhật gia đình.
     * Không ghi đè các mục người dùng đã tự thêm.
     */
    private fun migrateSeedV2() {
        if (prefs.getBoolean(KEY_SEED_V2, false)) return
        val raw = prefs.getString(KEY_MEMORIALS, null)
        val existing = if (raw.isNullOrBlank()) emptyList() else try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        MemorialEvent(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            day = o.optInt("day", 1).coerceIn(1, 31),
                            month = o.optInt("month", 1).coerceIn(1, 12),
                            isLunar = o.optBoolean("isLunar", true),
                            note = o.optString("note", ""),
                            category = EventCategory.fromKey(o.optString("category", "gio"))
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
        val kept = existing.filterNot { it.id.startsWith("sample-") }
        val keptIds = kept.map { it.id }.toSet()
        val merged = kept + SpecialDaysSeed.build().filter { it.id !in keptIds }
        saveMemorials(merged)
        prefs.edit().putBoolean(KEY_SEED_V2, true).apply()
    }

    companion object {
        private const val PREFS_NAME = "lich_gia_dinh_prefs"
        private const val KEY_MEMORIALS = "memorials_json"
        private const val KEY_MEMORIALS_INITIALIZED = "memorials_initialized"
        private const val KEY_SEED_V2 = "special_days_seed_v2"
        private const val KEY_FOOTBALL = "football_json"
        private const val KEY_LAST_SYNC = "last_football_sync"

        private const val KEY_SHOW_KIENG_CU = "show_kieng_cu"
        private const val KEY_SHOW_VIA_PHAT = "show_via_phat"
        private const val KEY_SHOW_THAP_TRAI = "show_thap_trai"
        private const val KEY_SHOW_THO_KHANG = "show_tho_khang"

        private const val KEY_SHOW_MEMORIALS = "show_memorials"
        private const val KEY_MEMORIAL_WINDOW_DAYS = "memorial_window_days"

        private const val KEY_SHOW_FOOTBALL = "show_football"
        private const val KEY_SHOW_MATCH_CHANNEL = "show_match_channel"
        private const val KEY_ONLY_HOT_MATCHES = "only_hot_matches"
        private const val KEY_COMPACT_MAX_MATCHES = "compact_max_matches"
        private const val KEY_ENABLED_GROUPS = "enabled_football_groups"
        private const val KEY_FAVORITE_TEAMS = "favorite_teams"

        private const val KEY_SHOW_PHOTO_FRAME = "show_photo_frame"
        private const val KEY_PHOTO_FRAME_SIZE = "photo_frame_size"
        private const val KEY_THEME = "widget_theme"
        private const val KEY_OPACITY = "widget_opacity"
        private const val KEY_TEXT_SCALE = "widget_text_scale"
        private const val KEY_PHOTO_TAP_MODE = "photo_tap_mode"
        private const val KEY_SLIDE_INTERVAL = "slide_interval_min"
        private const val KEY_SLIDE_INDEX = "slide_index"
        private const val KEY_SHOWING_QR_IN_WIDGET = "showing_qr_in_widget"
        private const val KEY_QR_EXPIRE_MILLIS = "qr_widget_expire"

        private const val KEY_REMOTE_CONFIG_URL = "remote_config_url"
        private const val KEY_REMOTE_VERSION_URL = "remote_version_url"
        private const val KEY_CACHED_REMOTE_CONFIG = "cached_remote_config_json"
        private const val KEY_LAST_REMOTE_CONFIG_SYNC = "last_remote_config_sync"
        private const val KEY_APPLIED_REMOTE_ICS_VER = "applied_remote_ics_ver"
        private const val KEY_LAST_UPDATE_CHECK = "last_update_check_millis"

        const val DEFAULT_REMOTE_CONFIG_URL =
            "https://raw.githubusercontent.com/thanhsusan/LichGiaDinhWidget/main/remote/config.json"
        const val DEFAULT_REMOTE_VERSION_URL =
            "https://raw.githubusercontent.com/thanhsusan/LichGiaDinhWidget/main/remote/version.json"

        val DEFAULT_FOOTBALL_GROUPS = setOf("VN_TEAM", "VLEAGUE", "EPL", "HOT")
    }
}
