package com.lichgiadinh.widget.core

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

sealed class UpdateCheckResult {
    data class UpdateAvailable(val info: RemoteVersionInfo) : UpdateCheckResult()
    data object UpToDate : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

object AppUpdateManager {

    private const val TIMEOUT_MS = 15_000

    fun getCurrentVersionCode(context: Context): Long {
        return try {
            val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pi.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pi.versionCode.toLong()
            }
        } catch (_: Exception) {
            1L
        }
    }

    fun getCurrentVersionName(context: Context): String {
        return try {
            val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            pi.versionName ?: "3.0.0"
        } catch (_: Exception) {
            "3.0.0"
        }
    }

    suspend fun checkForUpdate(context: Context, prefs: AppPrefs): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            val raw = RemoteConfigRepository.httpGetText(prefs.remoteVersionUrl)
                ?: return@withContext UpdateCheckResult.Error("Không thể kết nối GitHub để kiểm tra phiên bản.")

            prefs.lastUpdateCheckMillis = System.currentTimeMillis()
            val remote = parseVersionJson(raw)
                ?: return@withContext UpdateCheckResult.Error("File version.json không hợp lệ.")

            val localCode = getCurrentVersionCode(context)
            if (remote.versionCode > localCode && remote.apkUrl.isNotBlank()) {
                UpdateCheckResult.UpdateAvailable(remote)
            } else {
                UpdateCheckResult.UpToDate
            }
        }

    fun parseVersionJson(jsonText: String): RemoteVersionInfo? {
        return try {
            val obj = JSONObject(jsonText)
            val code = obj.optInt("versionCode", 0)
            val name = obj.optString("versionName", "").trim()
            val url = obj.optString("apkUrl", "").trim()
            if (code <= 0 || name.isBlank() || url.isBlank()) return null
            RemoteVersionInfo(
                versionCode = code,
                versionName = name,
                apkUrl = url,
                releaseNotes = obj.optString("releaseNotes", "").trim(),
                mandatory = obj.optBoolean("mandatory", false)
            )
        } catch (_: Exception) {
            null
        }
    }

    suspend fun downloadApk(
        context: Context,
        apkUrl: String,
        onProgress: (Int) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val targetFile = File(dir, "LichGiaDinhWidget-update.apk")
        if (targetFile.exists()) targetFile.delete()

        var currentUrl = apkUrl
        var redirects = 0
        while (redirects < 5) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "LichGiaDinhWidget/3.0")
                }
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val next = conn.getHeaderField("Location") ?: return@withContext null
                    currentUrl = URL(URL(currentUrl), next).toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) return@withContext null

                val total = conn.contentLengthLong
                var downloaded = 0L
                val buf = ByteArray(16 * 1024)
                conn.inputStream.use { input ->
                    FileOutputStream(targetFile).use { fos ->
                        var read: Int
                        var lastPct = -1
                        while (input.read(buf).also { read = it } != -1) {
                            fos.write(buf, 0, read)
                            downloaded += read
                            if (total > 0) {
                                val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    withContext(Dispatchers.Main) { onProgress(pct) }
                                }
                            }
                        }
                    }
                }

                // Verify APK integrity: > 100 KB & starts with ZIP/APK magic header 'PK'
                if (targetFile.length() < 100_000L) return@withContext null
                val header = ByteArray(2)
                targetFile.inputStream().use { it.read(header) }
                if (header[0] != 0x50.toByte() || header[1] != 0x4B.toByte()) {
                    targetFile.delete()
                    return@withContext null
                }
                return@withContext targetFile
            } catch (_: Exception) {
                return@withContext null
            } finally {
                conn?.disconnect()
            }
        }
        null
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activity.packageName}")
            )
            activity.startActivity(intent)
        }
    }

    fun installApk(activity: Activity, apkFile: File): Boolean {
        if (!canInstallPackages(activity)) return false
        val uri = FileProvider.getUriForFile(
            activity,
            "${activity.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        activity.startActivity(intent)
        return true
    }
}
