package com.lichgiadinh.widget.ui

import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.lichgiadinh.widget.R
import com.lichgiadinh.widget.core.AppPrefs
import com.lichgiadinh.widget.core.AppUpdateManager
import com.lichgiadinh.widget.core.DocumentImporter
import com.lichgiadinh.widget.core.EventCategory
import com.lichgiadinh.widget.core.FootballMatch
import com.lichgiadinh.widget.core.FootballRepository
import com.lichgiadinh.widget.core.ImageFrameHelper
import com.lichgiadinh.widget.core.KiengCuRepository
import com.lichgiadinh.widget.core.LunarCalendar
import com.lichgiadinh.widget.core.MatchTimeBucket
import com.lichgiadinh.widget.core.MemorialEvent
import com.lichgiadinh.widget.core.PhotoFrameSize
import com.lichgiadinh.widget.core.PhotoTapMode
import com.lichgiadinh.widget.core.RemoteConfigRepository
import com.lichgiadinh.widget.core.RemoteSyncResult
import com.lichgiadinh.widget.core.RemoteVersionInfo
import com.lichgiadinh.widget.core.UpdateCheckResult
import com.lichgiadinh.widget.core.WidgetOpacity
import com.lichgiadinh.widget.core.WidgetTextScale
import com.lichgiadinh.widget.core.WidgetTheme
import com.lichgiadinh.widget.widget.WidgetCompactProvider
import com.lichgiadinh.widget.widget.WidgetLargeProvider
import com.lichgiadinh.widget.widget.WidgetScheduler
import com.lichgiadinh.widget.widget.WidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: AppPrefs
    private var currentTab = 0
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var pendingUpdateInfo: RemoteVersionInfo? = null
    private var pendingInstallApkFile: File? = null
    private var isBindingPhotosSpinner = false

    private val memorialWindowOptions = listOf(
        3 to "3 ngày",
        7 to "7 ngày (Mặc định)",
        14 to "14 ngày",
        30 to "30 ngày"
    )

    private val compactMatchesOptions = listOf(
        1 to "1 trận",
        2 to "2 trận",
        3 to "3 trận (Tối đa)"
    )

    private val intervalOptions = listOf(
        1 to "1 phút",
        2 to "2 phút",
        3 to "3 phút",
        5 to "5 phút",
        15 to "15 phút",
        30 to "30 phút",
        60 to "1 giờ",
        180 to "3 giờ",
        0 to "Tắt tự động (giữ cố định 1 ảnh)"
    )

    private val importDocLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) handleDocumentImport(uri)
    }

    private val importIcsLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) handleIcsImport(uri)
    }

    private val exportCsvLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            try {
                contentResolver.openOutputStream(uri)?.use { os ->
                    os.write(DocumentImporter.buildCsv(prefs.getMemorials()).toByteArray(Charsets.UTF_8))
                }
                toast("Đã xuất danh sách Ngày ĐB ra CSV (mở bằng Excel để sửa, rồi Nhập lại)")
            } catch (e: Exception) {
                toast("Không thể xuất file: ${e.message}")
            }
        }
    }

    // Native visual Android gallery picker for multiple slideshow images
    private val pickSlidesLauncher = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(20)
    ) { uris ->
        if (uris.isNotEmpty()) {
            lifecycleScope.launch(Dispatchers.IO) {
                var added = 0
                for (u in uris) {
                    if (ImageFrameHelper.addSlideshowPhoto(this@MainActivity, u) != null) added++
                }
                withContext(Dispatchers.Main) {
                    toast("Đã thêm $added ảnh vào slide Widget")
                    renderPhotosTab()
                    refreshWidgetsNow()
                }
            }
        }
    }

    // Native visual Android gallery picker for QR / Default image
    private val pickQrLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            lifecycleScope.launch(Dispatchers.IO) {
                val saved = ImageFrameHelper.saveFeaturedPhoto(this@MainActivity, uri)
                withContext(Dispatchers.Main) {
                    if (saved != null) {
                        toast("Đã lưu ảnh mặc định / QR")
                        renderPhotosTab()
                        refreshWidgetsNow()
                    } else {
                        toast("Không thể đọc ảnh đã chọn")
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applySystemBarInsets()
        prefs = AppPrefs(this)

        appWidgetId = intent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        }

        setupHeaderToday()
        setupNavigation()
        setupDisplayTab()
        setupMemorialsTab()
        setupFootballTab()
        setupPhotosTab()

        val startTab = intent?.getIntExtra(EXTRA_TAB_INDEX, 0) ?: 0
        selectTab(startTab)

        // Auto-sync bongda24h.vn if stale (> 2 hours)
        if (System.currentTimeMillis() - prefs.lastFootballSyncMillis > 2 * 3_600_000L &&
            FootballRepository.isNetworkAvailable(this)
        ) {
            syncFootballAsync(silent = true)
        }

        // Silent remote config & update check every 6 hours
        if (FootballRepository.isNetworkAvailable(this)) {
            if (System.currentTimeMillis() - prefs.lastRemoteConfigSyncMillis > 6 * 3_600_000L) {
                lifecycleScope.launch {
                    val res = RemoteConfigRepository.syncRemoteConfig(this@MainActivity, prefs)
                    if (res is RemoteSyncResult.Success) {
                        if (currentTab == 0) renderDisplayTab()
                        refreshWidgetsNow()
                    }
                }
            }
            if (System.currentTimeMillis() - prefs.lastUpdateCheckMillis > 6 * 3_600_000L) {
                lifecycleScope.launch {
                    val chk = AppUpdateManager.checkForUpdate(this@MainActivity, prefs)
                    if (chk is UpdateCheckResult.UpdateAvailable) {
                        showUpdateBanner(chk.info)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val apk = pendingInstallApkFile
        if (apk != null && apk.exists() && AppUpdateManager.canInstallPackages(this)) {
            pendingInstallApkFile = null
            AppUpdateManager.installApk(this, apk)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val tab = intent.getIntExtra(EXTRA_TAB_INDEX, -1)
        if (tab in 0..3) selectTab(tab)
    }

    private fun setupHeaderToday() {
        val solar = LunarCalendar.todaySolarVN()
        val lunar = LunarCalendar.convertSolar2Lunar(solar.day, solar.month, solar.year)
        val shortDay = LunarCalendar.getShortWeekdayName(solar)
        findViewById<TextView>(R.id.tv_header_today).text = String.format(
            Locale.US,
            "%s, %02d/%02d/%04d • %02d/%02d AL • %s",
            shortDay, solar.day, solar.month, solar.year,
            lunar.day, lunar.month, LunarCalendar.getDayCanChi(solar)
        )
    }

    private fun setupNavigation() {
        findViewById<Button>(R.id.nav_display).setOnClickListener { selectTab(0) }
        findViewById<Button>(R.id.nav_memorials).setOnClickListener { selectTab(1) }
        findViewById<Button>(R.id.nav_football).setOnClickListener { selectTab(2) }
        findViewById<Button>(R.id.nav_photos).setOnClickListener { selectTab(3) }
    }

    private fun selectTab(index: Int) {
        currentTab = index.coerceIn(0, 3)
        val tabs = listOf(R.id.tab_display, R.id.tab_memorials, R.id.tab_football, R.id.tab_photos)
        val navBtns = listOf(R.id.nav_display, R.id.nav_memorials, R.id.nav_football, R.id.nav_photos)
        tabs.forEachIndexed { i, id ->
            findViewById<View>(id).visibility = if (i == currentTab) View.VISIBLE else View.GONE
        }
        navBtns.forEachIndexed { i, id ->
            findViewById<Button>(id).setTextColor(
                if (i == currentTab) Color.parseColor("#FFA73B") else Color.parseColor("#9AA8BD")
            )
        }
        when (currentTab) {
            0 -> renderDisplayTab()
            1 -> renderMemorialsTab()
            2 -> renderFootballTab()
            3 -> renderPhotosTab()
        }
    }

    private fun setupDisplayTab() {
        findViewById<Button>(R.id.btn_pin_compact).setOnClickListener {
            requestPinWidget(WidgetCompactProvider::class.java)
        }
        findViewById<Button>(R.id.btn_pin_large).setOnClickListener {
            requestPinWidget(WidgetLargeProvider::class.java)
        }
        findViewById<Button>(R.id.btn_refresh_widget).setOnClickListener {
            saveDisplaySettings(silent = true)
            toast("Đã cập nhật Widget")
        }

        findViewById<Button>(R.id.btn_import_ics).setOnClickListener {
            importIcsLauncher.launch(arrayOf("text/calendar", "application/octet-stream", "*/*"))
        }
        findViewById<Button>(R.id.btn_reset_ics).setOnClickListener {
            KiengCuRepository.resetToBundledIcs(this)
            renderDisplayTab()
            refreshWidgetsNow()
            toast("Đã khôi phục lịch Kiêng Cữ 2027 mặc định")
        }

        val spMemWindow = findViewById<Spinner>(R.id.sp_memorial_window)
        spMemWindow.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            memorialWindowOptions.map { it.second }
        )
        spMemWindow.onItemSelectedListener = whiteTextSpinnerListener()

        val spCompactMatches = findViewById<Spinner>(R.id.sp_compact_matches)
        spCompactMatches.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            compactMatchesOptions.map { it.second }
        )
        spCompactMatches.onItemSelectedListener = whiteTextSpinnerListener()

        findViewById<Button>(R.id.btn_save_display).setOnClickListener {
            saveDisplaySettings(silent = false)
        }

        findViewById<Button>(R.id.btn_banner_update_now).setOnClickListener {
            pendingUpdateInfo?.let { promptAndDownloadUpdate(it) }
        }
        findViewById<Button>(R.id.btn_sync_remote_config).setOnClickListener {
            syncRemoteConfigInteractive()
        }
        findViewById<Button>(R.id.btn_check_update).setOnClickListener {
            checkForUpdateInteractive()
        }
        findViewById<Button>(R.id.btn_edit_remote_urls).setOnClickListener {
            showEditRemoteUrlsDialog()
        }
    }

    private fun renderDisplayTab() {
        findViewById<CheckBox>(R.id.cb_show_kieng_cu).isChecked = prefs.showKiengCu
        findViewById<CheckBox>(R.id.cb_via_phat).isChecked = prefs.showViaPhat
        findViewById<CheckBox>(R.id.cb_thap_trai).isChecked = prefs.showThapTrai
        findViewById<CheckBox>(R.id.cb_tho_khang).isChecked = prefs.showThoKhang

        val icsCount = KiengCuRepository.loadAllEvents(this).size
        findViewById<TextView>(R.id.tv_ics_status).text = when {
            KiengCuRepository.hasCustomIcs(this) -> "Đang dùng file .ics tùy chỉnh ($icsCount ngày sự kiện)"
            KiengCuRepository.hasRemoteIcs(this) -> "Đang dùng lịch .ics đồng bộ từ GitHub ($icsCount ngày)"
            else -> "Đang dùng lịch 2027 Đinh Mùi tích hợp ($icsCount ngày sự kiện)"
        }

        findViewById<CheckBox>(R.id.cb_show_memorials).isChecked = prefs.showMemorials
        val rawMemIdx = memorialWindowOptions.indexOfFirst { it.first == prefs.memorialWindowDays }
        findViewById<Spinner>(R.id.sp_memorial_window).setSelection(if (rawMemIdx >= 0) rawMemIdx else 1, false)

        findViewById<CheckBox>(R.id.cb_show_football).isChecked = prefs.showFootball
        val groups = prefs.enabledFootballGroups
        findViewById<CheckBox>(R.id.cb_grp_vn_team).isChecked = "VN_TEAM" in groups
        findViewById<CheckBox>(R.id.cb_grp_vleague).isChecked = "VLEAGUE" in groups
        findViewById<CheckBox>(R.id.cb_grp_epl).isChecked = "EPL" in groups
        findViewById<CheckBox>(R.id.cb_grp_hot).isChecked = "HOT" in groups

        val rawMatchIdx = compactMatchesOptions.indexOfFirst { it.first == prefs.compactMaxMatches }
        findViewById<Spinner>(R.id.sp_compact_matches).setSelection(if (rawMatchIdx >= 0) rawMatchIdx else 2, false)
        findViewById<CheckBox>(R.id.cb_show_channel).isChecked = prefs.showMatchChannel
        findViewById<CheckBox>(R.id.cb_only_hot).isChecked = prefs.onlyHotMatches
        findViewById<EditText>(R.id.et_fav_teams).setText(prefs.favoriteTeams)

        findViewById<CheckBox>(R.id.cb_show_photo).isChecked = prefs.showPhotoFrame
        when (prefs.photoFrameSize) {
            PhotoFrameSize.SMALL -> findViewById<RadioButton>(R.id.rb_size_small).isChecked = true
            PhotoFrameSize.MEDIUM -> findViewById<RadioButton>(R.id.rb_size_medium).isChecked = true
            PhotoFrameSize.LARGE -> findViewById<RadioButton>(R.id.rb_size_large).isChecked = true
        }

        when (prefs.widgetTheme) {
            WidgetTheme.GLASS_DARK -> findViewById<RadioButton>(R.id.rb_theme_dark).isChecked = true
            WidgetTheme.GLASS_LIGHT -> findViewById<RadioButton>(R.id.rb_theme_light).isChecked = true
            WidgetTheme.GLASS_CLEAR -> findViewById<RadioButton>(R.id.rb_theme_clear).isChecked = true
            WidgetTheme.GLASS_NAVY -> findViewById<RadioButton>(R.id.rb_theme_navy).isChecked = true
        }

        when (prefs.widgetOpacity) {
            WidgetOpacity.LIGHT -> findViewById<RadioButton>(R.id.rb_op_light).isChecked = true
            WidgetOpacity.MEDIUM -> findViewById<RadioButton>(R.id.rb_op_medium).isChecked = true
            WidgetOpacity.STRONG -> findViewById<RadioButton>(R.id.rb_op_strong).isChecked = true
        }

        when (prefs.widgetTextScale) {
            WidgetTextScale.COMPACT -> findViewById<RadioButton>(R.id.rb_scale_compact).isChecked = true
            WidgetTextScale.NORMAL -> findViewById<RadioButton>(R.id.rb_scale_normal).isChecked = true
            WidgetTextScale.LARGE -> findViewById<RadioButton>(R.id.rb_scale_large).isChecked = true
        }

        // Remote config & version summary
        val verName = AppUpdateManager.getCurrentVersionName(this)
        val verCode = AppUpdateManager.getCurrentVersionCode(this)
        findViewById<TextView>(R.id.tv_app_version).text = "Phiên bản hiện tại: v$verName (Build $verCode)"

        val cfg = RemoteConfigRepository.getCachedConfig(prefs)
        val syncMillis = prefs.lastRemoteConfigSyncMillis
        val syncText = if (syncMillis > 0L) {
            val fmt = SimpleDateFormat("HH:mm dd/MM", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
            }
            "Đã đồng bộ cấu hình v${cfg.configVersion} lúc ${fmt.format(Date(syncMillis))}"
        } else {
            "Nguồn GitHub: ${prefs.remoteConfigUrl.substringAfter("githubusercontent.com/").substringBefore("/main/")}"
        }
        findViewById<TextView>(R.id.tv_remote_status).text = syncText

        val tvAnnounce = findViewById<TextView>(R.id.tv_remote_announcement)
        if (cfg.announcement.isNotBlank()) {
            tvAnnounce.visibility = View.VISIBLE
            tvAnnounce.text = "📢 ${cfg.announcement}"
        } else {
            tvAnnounce.visibility = View.GONE
        }
    }

    private fun saveDisplaySettings(silent: Boolean) {
        prefs.showKiengCu = findViewById<CheckBox>(R.id.cb_show_kieng_cu).isChecked
        prefs.showViaPhat = findViewById<CheckBox>(R.id.cb_via_phat).isChecked
        prefs.showThapTrai = findViewById<CheckBox>(R.id.cb_thap_trai).isChecked
        prefs.showThoKhang = findViewById<CheckBox>(R.id.cb_tho_khang).isChecked

        prefs.showMemorials = findViewById<CheckBox>(R.id.cb_show_memorials).isChecked
        val memPos = findViewById<Spinner>(R.id.sp_memorial_window).selectedItemPosition
        prefs.memorialWindowDays = memorialWindowOptions.getOrNull(memPos)?.first ?: 7

        prefs.showFootball = findViewById<CheckBox>(R.id.cb_show_football).isChecked
        val groups = mutableSetOf<String>()
        if (findViewById<CheckBox>(R.id.cb_grp_vn_team).isChecked) groups.add("VN_TEAM")
        if (findViewById<CheckBox>(R.id.cb_grp_vleague).isChecked) groups.add("VLEAGUE")
        if (findViewById<CheckBox>(R.id.cb_grp_epl).isChecked) groups.add("EPL")
        if (findViewById<CheckBox>(R.id.cb_grp_hot).isChecked) groups.add("HOT")
        prefs.enabledFootballGroups = groups.ifEmpty { AppPrefs.DEFAULT_FOOTBALL_GROUPS }

        val mPos = findViewById<Spinner>(R.id.sp_compact_matches).selectedItemPosition
        prefs.compactMaxMatches = compactMatchesOptions.getOrNull(mPos)?.first ?: 3
        prefs.showMatchChannel = findViewById<CheckBox>(R.id.cb_show_channel).isChecked
        prefs.onlyHotMatches = findViewById<CheckBox>(R.id.cb_only_hot).isChecked
        prefs.favoriteTeams = findViewById<EditText>(R.id.et_fav_teams).text.toString().trim()

        prefs.showPhotoFrame = findViewById<CheckBox>(R.id.cb_show_photo).isChecked
        prefs.photoFrameSize = when {
            findViewById<RadioButton>(R.id.rb_size_small).isChecked -> PhotoFrameSize.SMALL
            findViewById<RadioButton>(R.id.rb_size_large).isChecked -> PhotoFrameSize.LARGE
            else -> PhotoFrameSize.MEDIUM
        }

        prefs.widgetTheme = when {
            findViewById<RadioButton>(R.id.rb_theme_light).isChecked -> WidgetTheme.GLASS_LIGHT
            findViewById<RadioButton>(R.id.rb_theme_clear).isChecked -> WidgetTheme.GLASS_CLEAR
            findViewById<RadioButton>(R.id.rb_theme_navy).isChecked -> WidgetTheme.GLASS_NAVY
            else -> WidgetTheme.GLASS_DARK
        }

        prefs.widgetOpacity = when {
            findViewById<RadioButton>(R.id.rb_op_light).isChecked -> WidgetOpacity.LIGHT
            findViewById<RadioButton>(R.id.rb_op_strong).isChecked -> WidgetOpacity.STRONG
            else -> WidgetOpacity.MEDIUM
        }

        prefs.widgetTextScale = when {
            findViewById<RadioButton>(R.id.rb_scale_compact).isChecked -> WidgetTextScale.COMPACT
            findViewById<RadioButton>(R.id.rb_scale_large).isChecked -> WidgetTextScale.LARGE
            else -> WidgetTextScale.NORMAL
        }

        refreshWidgetsNow()
        if (!silent) {
            toast("Đã lưu & cập nhật Widget")
            if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
                finish()
            }
        }
    }

    private fun showUpdateBanner(info: RemoteVersionInfo) {
        pendingUpdateInfo = info
        val banner = findViewById<LinearLayout>(R.id.card_update_banner)
        banner.visibility = View.VISIBLE
        findViewById<TextView>(R.id.tv_update_banner_title).text =
            "Có bản mới v${info.versionName} (Build ${info.versionCode})"
        findViewById<TextView>(R.id.tv_update_banner_notes).text =
            info.releaseNotes.ifBlank { "Bấm Cập nhật để tải và cài đặt tự động" }
    }

    private fun syncRemoteConfigInteractive() {
        if (!FootballRepository.isNetworkAvailable(this)) {
            toast("Không có kết nối mạng")
            return
        }
        val btn = findViewById<Button>(R.id.btn_sync_remote_config)
        btn.isEnabled = false
        btn.text = "Đang đồng bộ..."
        lifecycleScope.launch {
            val result = RemoteConfigRepository.syncRemoteConfig(this@MainActivity, prefs, forceIcs = true)
            if (result is RemoteSyncResult.Success) {
                FootballRepository.syncMatches(this@MainActivity, prefs)
                renderDisplayTab()
                refreshWidgetsNow()
                val extra = if (result.icsUpdatedCount > 0) " + ${result.icsUpdatedCount} ngày .ics" else ""
                toast("Đã đồng bộ cấu hình v${result.config.configVersion}$extra")
            } else if (result is RemoteSyncResult.Error) {
                toast(result.message)
            }
            btn.isEnabled = true
            btn.text = "☁ Đồng bộ cấu hình"
        }
    }

    private fun checkForUpdateInteractive() {
        if (!FootballRepository.isNetworkAvailable(this)) {
            toast("Không có kết nối mạng")
            return
        }
        val btn = findViewById<Button>(R.id.btn_check_update)
        btn.isEnabled = false
        btn.text = "Đang kiểm tra..."
        lifecycleScope.launch {
            val res = AppUpdateManager.checkForUpdate(this@MainActivity, prefs)
            btn.isEnabled = true
            btn.text = "⬇ Kiểm tra cập nhật"
            when (res) {
                is UpdateCheckResult.UpdateAvailable -> {
                    showUpdateBanner(res.info)
                    promptAndDownloadUpdate(res.info)
                }
                is UpdateCheckResult.UpToDate -> {
                    toast("Bạn đang dùng phiên bản mới nhất (v${AppUpdateManager.getCurrentVersionName(this@MainActivity)})")
                }
                is UpdateCheckResult.Error -> toast(res.message)
            }
        }
    }

    private fun promptAndDownloadUpdate(info: RemoteVersionInfo) {
        val msg = "Phiên bản mới: v${info.versionName} (Build ${info.versionCode})\n\n" +
            info.releaseNotes.ifBlank { "Cải thiện hiệu năng và sửa lỗi." }
        AlertDialog.Builder(this)
            .setTitle("Cập nhật Lịch Gia Đình")
            .setMessage(msg)
            .setPositiveButton("Tải & Cài đặt ngay") { _, _ -> startApkDownloadAndInstall(info) }
            .setNegativeButton("Để sau", null)
            .show()
    }

    private fun startApkDownloadAndInstall(info: RemoteVersionInfo) {
        val progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            setPadding(dp(20), dp(16), dp(20), dp(10))
        }
        val tvStatus = TextView(this).apply {
            text = "Đang tải APK từ GitHub... 0%"
            setPadding(dp(20), 0, dp(20), dp(12))
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(progressBar)
            addView(tvStatus)
        }
        val dlg = AlertDialog.Builder(this)
            .setTitle("Đang tải bản cập nhật v${info.versionName}")
            .setView(container)
            .setCancelable(false)
            .show()

        lifecycleScope.launch {
            val apkFile = AppUpdateManager.downloadApk(this@MainActivity, info.apkUrl) { pct ->
                progressBar.progress = pct
                tvStatus.text = "Đang tải APK từ GitHub... $pct%"
            }
            dlg.dismiss()
            if (apkFile == null) {
                toast("Không tải được file APK. Kiểm tra lại đường dẫn hoặc kết nối mạng.")
                return@launch
            }
            if (!AppUpdateManager.canInstallPackages(this@MainActivity)) {
                pendingInstallApkFile = apkFile
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Cấp quyền cài đặt cập nhật")
                    .setMessage("Android yêu cầu bật quyền 'Cho phép từ nguồn này' cho Lịch Gia Đình để tự cài bản cập nhật.")
                    .setPositiveButton("Mở Cài đặt") { _, _ ->
                        AppUpdateManager.openInstallPermissionSettings(this@MainActivity)
                    }
                    .setNegativeButton("Hủy", null)
                    .show()
                return@launch
            }
            AppUpdateManager.installApk(this@MainActivity, apkFile)
        }
    }

    private fun showEditRemoteUrlsDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(6))
        }
        val etConfig = EditText(this).apply {
            hint = "URL file config.json"
            setText(prefs.remoteConfigUrl)
        }
        val etVersion = EditText(this).apply {
            hint = "URL file version.json"
            setText(prefs.remoteVersionUrl)
        }
        layout.addView(etConfig)
        layout.addView(etVersion)

        AlertDialog.Builder(this)
            .setTitle("Đường dẫn GitHub cập nhật")
            .setView(layout)
            .setPositiveButton("Lưu") { _, _ ->
                prefs.remoteConfigUrl = etConfig.text.toString().trim()
                prefs.remoteVersionUrl = etVersion.text.toString().trim()
                renderDisplayTab()
                toast("Đã lưu đường dẫn mới")
            }
            .setNeutralButton("Khôi phục mặc định") { _, _ ->
                prefs.remoteConfigUrl = AppPrefs.DEFAULT_REMOTE_CONFIG_URL
                prefs.remoteVersionUrl = AppPrefs.DEFAULT_REMOTE_VERSION_URL
                renderDisplayTab()
                toast("Đã khôi phục link GitHub mặc định")
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun handleIcsImport(uri: Uri) {
        lifecycleScope.launch(Dispatchers.IO) {
            val count = try {
                contentResolver.openInputStream(uri)?.use { stream ->
                    KiengCuRepository.saveCustomIcs(this@MainActivity, stream)
                } ?: 0
            } catch (_: Exception) {
                0
            }
            withContext(Dispatchers.Main) {
                if (count > 0) {
                    toast("Đã nhập $count ngày từ file .ics")
                    renderDisplayTab()
                    refreshWidgetsNow()
                } else {
                    toast("File .ics không hợp lệ hoặc không có sự kiện VEVENT")
                }
            }
        }
    }

    private fun setupMemorialsTab() {
        findViewById<Button>(R.id.btn_add_memorial).setOnClickListener {
            showMemorialEditorDialog(null)
        }
        findViewById<Button>(R.id.btn_import_doc).setOnClickListener {
            importDocLauncher.launch(
                arrayOf(
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "text/csv",
                    "text/comma-separated-values",
                    "text/plain",
                    "*/*"
                )
            )
        }
        findViewById<Button>(R.id.btn_export_sample).setOnClickListener {
            exportCsvLauncher.launch("ngay_dac_biet.csv")
        }
    }

    private fun renderMemorialsTab() {
        val container = findViewById<LinearLayout>(R.id.container_memorials)
        container.removeAllViews()
        val list = LunarCalendar.getUpcomingMemorials(prefs.getMemorials())
        if (list.isEmpty()) {
            container.addView(makeEmptyText("Chưa có ngày đặc biệt nào. Bấm '+ Thêm' hoặc 'Nhập Word / Excel'."))
            return
        }
        val window = prefs.memorialWindowDays
        for (item in list) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_card_dark)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                setOnClickListener { showMemorialEditorDialog(item.event) }
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val tvName = TextView(this).apply {
                text = "${item.event.category.icon} ${item.event.name}"
                setTextColor(Color.WHITE)
                textSize = 15f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val countdown = when (item.daysUntil) {
                0 -> "Hôm nay"
                1 -> "Ngày mai"
                else -> "Còn ${item.daysUntil} ngày"
            }
            val isSoon = item.daysUntil <= window
            val tvDays = TextView(this).apply {
                text = if (isSoon) "🔔 $countdown" else countdown
                setTextColor(if (isSoon) Color.parseColor("#141821") else Color.parseColor("#B8C4D6"))
                setBackgroundResource(if (isSoon) R.drawable.bg_qr_badge else R.drawable.bg_btn_secondary)
                setPadding(dp(8), dp(3), dp(8), dp(3))
                textSize = 11.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
            topRow.addView(tvName)
            topRow.addView(tvDays)

            val typeLabel = if (item.event.isLunar) "AL" else "DL"
            val tvDate = TextView(this).apply {
                text = String.format(
                    Locale.US,
                    "%02d/%02d %s  →  DL kế tiếp: %02d/%02d/%04d",
                    item.event.day, item.event.month, typeLabel,
                    item.nextSolarDate.day, item.nextSolarDate.month, item.nextSolarDate.year
                )
                setTextColor(Color.parseColor("#FFA73B"))
                textSize = 12.5f
                setPadding(0, dp(4), 0, 0)
            }
            card.addView(topRow)
            card.addView(tvDate)

            if (item.event.note.isNotBlank()) {
                card.addView(TextView(this).apply {
                    text = item.event.note
                    setTextColor(Color.parseColor("#9AA8BD"))
                    textSize = 12f
                    setPadding(0, dp(3), 0, 0)
                })
            }
            container.addView(card)
        }
    }

    private fun showMemorialEditorDialog(existing: MemorialEvent?) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(6))
        }
        val etName = EditText(this).apply {
            hint = "Tên (VD: Giỗ Ông Nội / Kim Hương)"
            setText(existing?.name ?: "")
        }
        val spCat = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                EventCategory.entries.map { "${it.icon} ${it.label}" }
            )
            setSelection(EventCategory.entries.indexOf(existing?.category ?: EventCategory.GIO))
        }
        val dateRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val etDay = EditText(this).apply {
            hint = "Ngày (1-31)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(existing?.day?.toString() ?: "")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val etMonth = EditText(this).apply {
            hint = "Tháng (1-12)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(existing?.month?.toString() ?: "")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        dateRow.addView(etDay)
        dateRow.addView(etMonth)

        val cbLunar = CheckBox(this).apply {
            text = "Tính theo Âm lịch"
            isChecked = existing?.isLunar ?: true
        }
        spCat.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (existing == null) {
                    cbLunar.isChecked = EventCategory.entries[position] != EventCategory.SINH_NHAT
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        val etNote = EditText(this).apply {
            hint = "Ghi chú (tùy chọn)"
            setText(existing?.note ?: "")
        }

        layout.addView(spCat)
        layout.addView(etName)
        layout.addView(dateRow)
        layout.addView(cbLunar)
        layout.addView(etNote)

        val builder = AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Thêm ngày đặc biệt" else "Sửa ngày đặc biệt")
            .setView(layout)
            .setPositiveButton("Lưu") { _, _ ->
                val name = etName.text.toString().trim()
                val day = etDay.text.toString().toIntOrNull()
                val month = etMonth.text.toString().toIntOrNull()
                if (name.isBlank() || day == null || month == null || day !in 1..31 || month !in 1..12) {
                    toast("Vui lòng nhập đầy đủ tên và ngày/tháng hợp lệ")
                    return@setPositiveButton
                }
                val list = prefs.getMemorials().toMutableList()
                val updated = MemorialEvent(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    name = name,
                    day = day,
                    month = month,
                    isLunar = cbLunar.isChecked,
                    category = EventCategory.entries[spCat.selectedItemPosition],
                    note = etNote.text.toString().trim()
                )
                if (existing == null) {
                    list.add(updated)
                } else {
                    val idx = list.indexOfFirst { it.id == existing.id }
                    if (idx >= 0) list[idx] = updated else list.add(updated)
                }
                prefs.saveMemorials(list)
                renderMemorialsTab()
                refreshWidgetsNow()
            }
            .setNegativeButton("Hủy", null)

        if (existing != null) {
            builder.setNeutralButton("Xóa") { _, _ ->
                prefs.saveMemorials(prefs.getMemorials().filterNot { it.id == existing.id })
                renderMemorialsTab()
                refreshWidgetsNow()
            }
        }
        builder.show()
    }

    private fun handleDocumentImport(uri: Uri) {
        val fileName = resolveFileName(uri)
        lifecycleScope.launch(Dispatchers.IO) {
            val parsed = try {
                contentResolver.openInputStream(uri)?.use { stream ->
                    DocumentImporter.importFromStream(stream, fileName)
                } ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }

            withContext(Dispatchers.Main) {
                if (parsed.isEmpty()) {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Không đọc được Ngày ĐB")
                        .setMessage("Không tìm thấy dòng ngày hợp lệ trong file '$fileName'.")
                        .setPositiveButton("Đóng", null)
                        .show()
                    return@withContext
                }

                val preview = parsed.take(6).joinToString("\n") {
                    "${it.category.icon} ${it.name} — ${it.day}/${it.month} ${if (it.isLunar) "AL" else "DL"}"
                } + if (parsed.size > 6) "\n... và ${parsed.size - 6} mục khác" else ""

                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Tìm thấy ${parsed.size} mục")
                    .setMessage(preview)
                    .setPositiveButton("Thêm vào danh sách") { _, _ ->
                        val merged = prefs.getMemorials().toMutableList().apply { addAll(parsed) }
                        prefs.saveMemorials(merged)
                        renderMemorialsTab()
                        refreshWidgetsNow()
                        toast("Đã thêm ${parsed.size} mục")
                    }
                    .setNeutralButton("Thay thế danh sách") { _, _ ->
                        prefs.saveMemorials(parsed)
                        renderMemorialsTab()
                        refreshWidgetsNow()
                        toast("Đã thay thế bằng ${parsed.size} mục")
                    }
                    .setNegativeButton("Hủy", null)
                    .show()
            }
        }
    }

    private fun setupFootballTab() {
        findViewById<Button>(R.id.btn_sync_football).setOnClickListener {
            syncFootballAsync(silent = false)
        }
        findViewById<Button>(R.id.btn_add_match).setOnClickListener {
            showManualMatchDialog()
        }
    }

    private fun renderFootballTab() {
        val lastSync = prefs.lastFootballSyncMillis
        val syncStr = if (lastSync > 0L) {
            val fmt = SimpleDateFormat("HH:mm dd/MM", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
            }
            "Cập nhật lần cuối từ 24h.com.vn: ${fmt.format(Date(lastSync))}"
        } else {
            "Chưa đồng bộ từ 24h.com.vn"
        }
        findViewById<TextView>(R.id.tv_sync_status).text = syncStr

        val container = findViewById<LinearLayout>(R.id.container_football)
        container.removeAllViews()
        val nowMillis = System.currentTimeMillis()
        val matches = FootballRepository.getDisplayMatches(prefs, nowMillis)
        if (matches.isEmpty()) {
            container.addView(makeEmptyText("Chưa có trận HOT nào hôm nay & ngày mai.\nBấm 'Cập nhật từ 24h.com.vn' hoặc '+ Thêm trận'."))
            return
        }

        val sectionOrder = listOf(
            MatchTimeBucket.LIVE to "🔴 ĐANG DIỄN RA",
            MatchTimeBucket.TODAY to "🔥 HÔM NAY",
            MatchTimeBucket.TONIGHT_LATE to "🌙 ĐÊM NAY (RẠNG SÁNG MAI)",
            MatchTimeBucket.TOMORROW to "📅 NGÀY MAI",
            MatchTimeBucket.FINISHED to "✅ KẾT QUẢ ĐÃ ĐÁ"
        )
        val grouped = matches.groupBy { FootballRepository.classifyTimeBucket(it, nowMillis) }
        var isFirstSection = true

        for ((bucket, title) in sectionOrder) {
            val list = grouped[bucket].orEmpty()
            if (list.isEmpty()) continue

            container.addView(TextView(this).apply {
                text = title
                setTextColor(Color.parseColor("#FFA73B"))
                textSize = 12f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(dp(2), if (isFirstSection) 0 else dp(10), 0, dp(6))
            })
            isFirstSection = false

            for (m in list) {
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.bg_card_dark)
                    setPadding(dp(14), dp(11), dp(14), dp(11))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                    setOnClickListener { showMatchOptionsDialog(m) }
                }

                val leagueColor = when (m.leagueCode) {
                    "VN_TEAM" -> "#FF8A65"
                    "VLEAGUE" -> "#FFA73B"
                    "EPL" -> "#64B5F6"
                    else -> "#4DD0E1"
                }
                val timeStr = FootballRepository.formatMatchDateTimeVN(m.kickoffMillis)
                val timePart = if (bucket == MatchTimeBucket.TONIGHT_LATE) "$timeStr (rạng sáng)" else timeStr
                val statusTag = when (m.status) {
                    "LIVE" -> if (m.scoreText.isNotBlank()) " • 🔴 LIVE ${m.scoreText}" else " • 🔴 LIVE"
                    "FINISHED" -> if (m.scoreText.isNotBlank()) " • FT ${m.scoreText}" else " • FT"
                    else -> ""
                }
                card.addView(TextView(this).apply {
                    text = "[${m.leagueLabel}] • $timePart$statusTag"
                    setTextColor(Color.parseColor(leagueColor))
                    textSize = 12f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                })
                val matchup = if (m.scoreText.isNotBlank()) {
                    "${m.homeTeam}   ${m.scoreText}   ${m.awayTeam}"
                } else {
                    "${m.homeTeam}  vs  ${m.awayTeam}"
                }
                card.addView(TextView(this).apply {
                    text = matchup
                    setTextColor(if (m.status == "FINISHED") Color.parseColor("#D5DFED") else Color.WHITE)
                    textSize = 15f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setPadding(0, dp(3), 0, 0)
                })
                card.addView(TextView(this).apply {
                    text = "📺 Kênh: ${m.channel.ifBlank { "Đang cập nhật" }}" + if (m.isManual) " (Tự thêm)" else ""
                    setTextColor(Color.parseColor("#9AA8BD"))
                    textSize = 12f
                    setPadding(0, dp(3), 0, 0)
                })
                container.addView(card)
            }
        }
    }

    private fun syncFootballAsync(silent: Boolean) {
        if (!FootballRepository.isNetworkAvailable(this)) {
            if (!silent) toast("Không có kết nối mạng")
            return
        }
        if (!silent) findViewById<TextView>(R.id.tv_sync_status).text = "Đang tải lịch từ 24h.com.vn..."
        lifecycleScope.launch {
            val list = FootballRepository.syncMatches(this@MainActivity, prefs)
            renderFootballTab()
            refreshWidgetsNow()
            if (!silent) toast("Đã cập nhật ${list.size} trận HOT hôm nay & mai")
        }
    }

    private fun showManualMatchDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(6))
        }
        val spLeague = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("Tuyển Việt Nam", "V-League", "Ngoại hạng Anh", "Trận HOT / C1")
            )
        }
        val etHome = EditText(this).apply { hint = "Đội nhà (VD: Việt Nam / Nam Định)" }
        val etAway = EditText(this).apply { hint = "Đội khách (VD: Thái Lan / CAHN)" }
        val etDate = EditText(this).apply {
            hint = "Ngày dd/MM"
            val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"))
            setText(String.format(Locale.US, "%02d/%02d", cal.get(Calendar.DAY_OF_MONTH), cal.get(Calendar.MONTH) + 1))
        }
        val etTime = EditText(this).apply {
            hint = "Giờ HH:mm (VD: 19:30)"
            setText("19:30")
        }
        val etChannel = EditText(this).apply {
            hint = "Kênh phát sóng (VD: FPT Play / VTV5)"
            setText("FPT Play")
        }
        layout.addView(spLeague)
        layout.addView(etHome)
        layout.addView(etAway)
        layout.addView(etDate)
        layout.addView(etTime)
        layout.addView(etChannel)

        AlertDialog.Builder(this)
            .setTitle("Thêm trận đấu thủ công")
            .setView(layout)
            .setPositiveButton("Lưu") { _, _ ->
                val home = etHome.text.toString().trim()
                val away = etAway.text.toString().trim()
                val dateParts = etDate.text.toString().trim().split("/", "-", ".")
                val timeParts = etTime.text.toString().trim().split(":", ".")
                val d = dateParts.getOrNull(0)?.toIntOrNull()
                val m = dateParts.getOrNull(1)?.toIntOrNull()
                val hh = timeParts.getOrNull(0)?.toIntOrNull()
                val min = timeParts.getOrNull(1)?.toIntOrNull()
                if (home.isBlank() || away.isBlank() || d == null || m == null || hh == null || min == null) {
                    toast("Vui lòng nhập đầy đủ thông tin trận đấu")
                    return@setPositiveButton
                }
                val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh")).apply {
                    set(Calendar.MONTH, (m - 1).coerceIn(0, 11))
                    set(Calendar.DAY_OF_MONTH, d.coerceIn(1, 31))
                    set(Calendar.HOUR_OF_DAY, hh.coerceIn(0, 23))
                    set(Calendar.MINUTE, min.coerceIn(0, 59))
                    set(Calendar.SECOND, 0)
                }
                val (rank, code, label) = when (spLeague.selectedItemPosition) {
                    0 -> Triple(1, "VN_TEAM", "ĐT VN")
                    1 -> Triple(2, "VLEAGUE", "V-League")
                    2 -> Triple(3, "EPL", "NHA")
                    else -> Triple(4, "HOT", "HOT")
                }
                val match = FootballMatch(
                    id = "MANUAL_${UUID.randomUUID()}",
                    leagueCode = code,
                    leagueLabel = label,
                    homeTeam = home,
                    awayTeam = away,
                    kickoffMillis = cal.timeInMillis,
                    channel = etChannel.text.toString().trim(),
                    isManual = true,
                    priorityRank = rank,
                    isHot = true
                )
                val updated = prefs.getFootballMatches().toMutableList().apply { add(match) }
                prefs.saveFootballMatches(updated, updateSyncTime = false)
                renderFootballTab()
                refreshWidgetsNow()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showMatchOptionsDialog(match: FootballMatch) {
        val etChannel = EditText(this).apply {
            setText(match.channel)
            hint = "Tên kênh phát sóng"
        }
        val builder = AlertDialog.Builder(this)
            .setTitle("${match.homeTeam} - ${match.awayTeam}")
            .setView(etChannel)
            .setPositiveButton("Lưu kênh") { _, _ ->
                val list = prefs.getFootballMatches().map {
                    if (it.id == match.id) it.copy(channel = etChannel.text.toString().trim()) else it
                }
                prefs.saveFootballMatches(list, updateSyncTime = false)
                renderFootballTab()
                refreshWidgetsNow()
            }
            .setNegativeButton("Đóng", null)
        if (match.isManual) {
            builder.setNeutralButton("Xóa trận") { _, _ ->
                prefs.saveFootballMatches(
                    prefs.getFootballMatches().filterNot { it.id == match.id },
                    updateSyncTime = false
                )
                renderFootballTab()
                refreshWidgetsNow()
            }
        }
        builder.show()
    }

    private fun setupPhotosTab() {
        findViewById<Button>(R.id.btn_pick_slides).setOnClickListener {
            pickSlidesLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
        findViewById<Button>(R.id.btn_next_slide).setOnClickListener {
            val slides = ImageFrameHelper.listSlideshowPhotos(this)
            if (slides.isEmpty()) {
                toast("Chưa có ảnh slide nào")
                return@setOnClickListener
            }
            prefs.currentSlideIndex = (prefs.currentSlideIndex + 1) % slides.size
            prefs.isShowingQrInWidget = false
            renderPhotosTab()
            refreshWidgetsNow()
        }
        findViewById<Button>(R.id.btn_clear_slides).setOnClickListener {
            val slides = ImageFrameHelper.listSlideshowPhotos(this)
            if (slides.isEmpty()) return@setOnClickListener
            AlertDialog.Builder(this)
                .setTitle("Xóa toàn bộ ảnh slide?")
                .setPositiveButton("Xóa hết") { _, _ ->
                    slides.forEach { ImageFrameHelper.deleteSlideshowPhoto(it) }
                    prefs.currentSlideIndex = 0
                    renderPhotosTab()
                    refreshWidgetsNow()
                }
                .setNegativeButton("Hủy", null)
                .show()
        }

        val spInterval = findViewById<Spinner>(R.id.sp_slide_interval)
        spInterval.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            intervalOptions.map { it.second }
        )
        spInterval.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (view is TextView) view.setTextColor(Color.WHITE)
                if (isBindingPhotosSpinner) return
                val (minutes, label) = intervalOptions[position]
                if (prefs.slideIntervalMinutes != minutes) {
                    prefs.slideIntervalMinutes = minutes
                    WidgetScheduler.scheduleAll(this@MainActivity)
                    val msg = if (minutes == 0) "Đã tắt tự chuyển slide (giữ cố định 1 ảnh)"
                    else "Đã đặt tự chuyển ảnh mỗi $label"
                    toast(msg)
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        findViewById<Button>(R.id.btn_pick_qr).setOnClickListener {
            pickQrLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
        findViewById<Button>(R.id.btn_preview_qr).setOnClickListener {
            startActivity(Intent(this, QrOverlayActivity::class.java))
        }
        findViewById<Button>(R.id.btn_clear_qr).setOnClickListener {
            ImageFrameHelper.clearFeaturedPhoto(this)
            prefs.isShowingQrInWidget = false
            renderPhotosTab()
            refreshWidgetsNow()
            toast("Đã xóa ảnh QR / mặc định")
        }

        findViewById<RadioGroup>(R.id.rg_tap_mode).setOnCheckedChangeListener { _, checkedId ->
            val mode = if (checkedId == R.id.rb_tap_toggle) {
                PhotoTapMode.TOGGLE_IN_WIDGET
            } else {
                PhotoTapMode.POPUP_BRIGHT_QR
            }
            if (prefs.photoTapMode != mode) {
                prefs.photoTapMode = mode
                if (mode == PhotoTapMode.POPUP_BRIGHT_QR) prefs.isShowingQrInWidget = false
                refreshWidgetsNow()
            }
        }
    }

    private fun renderPhotosTab() {
        val rawIdx = intervalOptions.indexOfFirst { it.first == prefs.slideIntervalMinutes }
        val idx = if (rawIdx >= 0) rawIdx else intervalOptions.indexOfFirst { it.first == 15 }.coerceAtLeast(0)
        isBindingPhotosSpinner = true
        findViewById<Spinner>(R.id.sp_slide_interval).setSelection(idx, false)
        findViewById<Spinner>(R.id.sp_slide_interval).post { isBindingPhotosSpinner = false }

        val grid = findViewById<LinearLayout>(R.id.container_slides_grid)
        grid.removeAllViews()
        val slides = ImageFrameHelper.listSlideshowPhotos(this)
        if (slides.isEmpty()) {
            grid.addView(makeEmptyText("Chưa có ảnh slide. Bấm '+ Chọn ảnh từ Thư viện'."))
        } else {
            val activeIdx = (prefs.currentSlideIndex % slides.size + slides.size) % slides.size
            val chunked = slides.mapIndexed { i, f -> i to f }.chunked(3)
            for (rowItems in chunked) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                }
                for (col in 0 until 3) {
                    val item = rowItems.getOrNull(col)
                    if (item != null) {
                        row.addView(createGridThumbnail(item.first, item.second, item.first == activeIdx))
                    } else {
                        row.addView(View(this).apply {
                            layoutParams = LinearLayout.LayoutParams(0, dp(96), 1f).apply {
                                marginStart = dp(4)
                                marginEnd = dp(4)
                            }
                        })
                    }
                }
                grid.addView(row)
            }
        }

        val ivPreview = findViewById<ImageView>(R.id.iv_qr_preview)
        val qrFile = ImageFrameHelper.getFeaturedFile(this)
        if (qrFile.exists()) {
            ivPreview.setImageBitmap(BitmapFactory.decodeFile(qrFile.absolutePath))
        } else {
            ivPreview.setImageBitmap(
                ImageFrameHelper.renderWidgetSquareBitmap(null, isQrMode = true, sizePx = 180, cornerRadiusPx = 24f)
            )
        }

        when (prefs.photoTapMode) {
            PhotoTapMode.POPUP_BRIGHT_QR -> findViewById<RadioButton>(R.id.rb_tap_popup).isChecked = true
            PhotoTapMode.TOGGLE_IN_WIDGET -> findViewById<RadioButton>(R.id.rb_tap_toggle).isChecked = true
        }
    }

    private fun createGridThumbnail(index: Int, file: File, isActive: Boolean): View {
        val tile = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(98), 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            }
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#222C3D"))
                if (isActive) setStroke(dp(2), Color.parseColor("#FFA73B"))
            }
            setPadding(dp(3), dp(3), dp(3), dp(3))
            setOnClickListener {
                prefs.currentSlideIndex = index
                prefs.isShowingQrInWidget = false
                renderPhotosTab()
                refreshWidgetsNow()
                toast("Đã chọn ảnh #${index + 1} hiển thị trên Widget")
            }
        }

        val iv = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageBitmap(
                ImageFrameHelper.renderWidgetSquareBitmap(file, isQrMode = false, sizePx = 240, cornerRadiusPx = 24f)
            )
        }

        val tvDel = TextView(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            textSize = 11f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CCCF2D2D"))
            }
            layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.END).apply {
                topMargin = dp(4)
                marginEnd = dp(4)
            }
            setOnClickListener {
                ImageFrameHelper.deleteSlideshowPhoto(file)
                renderPhotosTab()
                refreshWidgetsNow()
            }
        }

        tile.addView(iv)
        tile.addView(tvDel)
        if (isActive) {
            val tvBadge = TextView(this).apply {
                text = "Đang hiện"
                setTextColor(Color.parseColor("#141821"))
                textSize = 9.5f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setBackgroundResource(R.drawable.bg_qr_badge)
                setPadding(dp(5), dp(1), dp(5), dp(1))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.START
                ).apply {
                    bottomMargin = dp(4)
                    marginStart = dp(4)
                }
            }
            tile.addView(tvBadge)
        }
        return tile
    }

    private fun applySystemBarInsets() {
        val root = findViewById<View>(R.id.main_root)
        val header = findViewById<View>(R.id.header_bar)
        val footer = findViewById<View>(R.id.bottom_nav_bar)

        val hLeft = header.paddingLeft
        val hTop = header.paddingTop
        val hRight = header.paddingRight
        val hBottom = header.paddingBottom

        val fLeft = footer.paddingLeft
        val fTop = footer.paddingTop
        val fRight = footer.paddingRight
        val fBottom = footer.paddingBottom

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
            footer.setPadding(fLeft, fTop, fRight, fBottom + bars.bottom)
            windowInsets
        }
    }

    private fun whiteTextSpinnerListener() = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
            if (view is TextView) view.setTextColor(Color.WHITE)
        }

        override fun onNothingSelected(parent: AdapterView<*>?) {}
    }

    private fun refreshWidgetsNow() {
        WidgetUpdater.updateAllWidgets(this)
        WidgetScheduler.scheduleAll(this)
    }

    private fun requestPinWidget(providerClass: Class<*>) {
        val mgr = AppWidgetManager.getInstance(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && mgr.isRequestPinAppWidgetSupported) {
            val ok = mgr.requestPinAppWidget(ComponentName(this, providerClass), null, null)
            if (!ok) toast("Hãy giữ tay ngoài màn hình chính → chọn Widget → Lịch Gia Đình")
        } else {
            toast("Hãy giữ tay ngoài màn hình chính → chọn Widget → Lịch Gia Đình")
        }
    }

    private fun resolveFileName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) {
                return c.getString(idx) ?: "import.txt"
            }
        }
        return uri.lastPathSegment ?: "import.txt"
    }

    private fun makeEmptyText(msg: String): TextView = TextView(this).apply {
        text = msg
        setTextColor(Color.parseColor("#8E9DB2"))
        textSize = 13f
        setPadding(dp(8), dp(16), dp(8), dp(16))
        gravity = Gravity.CENTER
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val EXTRA_TAB_INDEX = "extra_tab_index"
    }
}
