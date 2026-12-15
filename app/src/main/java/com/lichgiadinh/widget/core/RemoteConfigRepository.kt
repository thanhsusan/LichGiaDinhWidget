package com.lichgiadinh.widget.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

sealed class RemoteSyncResult {
    data class Success(val config: RemoteConfig, val icsUpdatedCount: Int) : RemoteSyncResult()
    data class Error(val message: String) : RemoteSyncResult()
}

object RemoteConfigRepository {

    private const val TIMEOUT_MS = 10_000

    fun getCachedConfig(prefs: AppPrefs): RemoteConfig {
        val raw = prefs.cachedRemoteConfigJson
        if (raw.isBlank()) return RemoteConfig()
        return try {
            parseConfigJson(raw)
        } catch (_: Exception) {
            RemoteConfig()
        }
    }

    suspend fun syncRemoteConfig(
        context: Context,
        prefs: AppPrefs,
        forceIcs: Boolean = false
    ): RemoteSyncResult = withContext(Dispatchers.IO) {
        val rawJson = httpGetText(prefs.remoteConfigUrl)
            ?: return@withContext RemoteSyncResult.Error("Không tải được config.json từ GitHub")

        val config = try {
            parseConfigJson(rawJson)
        } catch (e: Exception) {
            return@withContext RemoteSyncResult.Error("Lỗi định dạng config.json: ${e.message}")
        }

        prefs.cachedRemoteConfigJson = rawJson
        prefs.lastRemoteConfigSyncMillis = System.currentTimeMillis()

        var icsUpdatedCount = 0
        if (config.remoteIcsUrl.isNotBlank() &&
            (forceIcs || config.remoteIcsVersion > prefs.appliedRemoteIcsVersion)
        ) {
            val icsBytes = httpGetBytes(config.remoteIcsUrl)
            if (icsBytes != null && icsBytes.isNotEmpty()) {
                val count = KiengCuRepository.saveRemoteIcs(context, icsBytes)
                if (count > 0) {
                    prefs.appliedRemoteIcsVersion = config.remoteIcsVersion
                    icsUpdatedCount = count
                }
            }
        }

        RemoteSyncResult.Success(config, icsUpdatedCount)
    }

    fun parseConfigJson(jsonText: String): RemoteConfig {
        val obj = JSONObject(jsonText)
        val teamMap = mutableMapOf<String, String>()
        obj.optJSONObject("teamShortNames")?.let { tm ->
            val keys = tm.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = tm.optString(k)
                if (k.isNotBlank() && v.isNotBlank()) teamMap[k] = v
            }
        }

        val chMap = mutableMapOf<String, String>()
        obj.optJSONObject("channelShortNames")?.let { cm ->
            val keys = cm.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = cm.optString(k)
                if (k.isNotBlank() && v.isNotBlank()) chMap[k] = v
            }
        }

        val vnKeywords = buildList {
            obj.optJSONArray("vnTeamKeywords")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i).trim()
                    if (s.isNotEmpty()) add(s)
                }
            }
        }

        val vleagueIds = buildSet {
            obj.optJSONArray("vleagueLeagueIds")?.let { arr ->
                for (i in 0 until arr.length()) add(arr.optInt(i))
            }
        }.ifEmpty { setOf(25) }

        val eplIds = buildSet {
            obj.optJSONArray("eplLeagueIds")?.let { arr ->
                for (i in 0 until arr.length()) add(arr.optInt(i))
            }
        }.ifEmpty { setOf(1) }

        val hotKeywords = buildList {
            obj.optJSONArray("hotLeagueKeywords")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i).trim()
                    if (s.isNotEmpty()) add(s)
                }
            }
        }.ifEmpty { listOf("champions league", "cúp c1") }

        return RemoteConfig(
            configVersion = obj.optInt("configVersion", 1),
            updatedAt = obj.optString("updatedAt", ""),
            bongda24hUrl = obj.optString("bongda24hUrl", "https://bongda24h.vn/bong-da/lich-thi-dau.html")
                .ifBlank { "https://bongda24h.vn/bong-da/lich-thi-dau.html" },
            jsonFeedUrl = obj.optString("jsonFeedUrl", RemoteConfig.DEFAULT_JSON_FEED_URL)
                .trim()
                .ifBlank { RemoteConfig.DEFAULT_JSON_FEED_URL },
            teamShortNames = teamMap,
            channelShortNames = chMap,
            vnTeamKeywords = vnKeywords,
            vleagueLeagueIds = vleagueIds,
            eplLeagueIds = eplIds,
            hotLeagueKeywords = hotKeywords,
            remoteIcsUrl = obj.optString("remoteIcsUrl", "").trim(),
            remoteIcsVersion = obj.optInt("remoteIcsVersion", 0),
            announcement = obj.optString("announcement", "").trim()
        )
    }

    internal fun httpGetText(urlStr: String): String? =
        httpGetBytes(urlStr)?.toString(Charsets.UTF_8)

    internal fun httpGetBytes(urlStr: String): ByteArray? {
        var currentUrl = urlStr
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
                    setRequestProperty("Cache-Control", "no-cache")
                }
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val next = conn.getHeaderField("Location") ?: return null
                    currentUrl = URL(URL(currentUrl), next).toString()
                    redirects++
                    continue
                }
                return if (code in 200..299) {
                    conn.inputStream.use { it.readBytes() }
                } else {
                    null
                }
            } catch (_: Exception) {
                return null
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }
}
