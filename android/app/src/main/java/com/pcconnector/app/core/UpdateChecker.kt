package com.pcconnector.app.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import com.pcconnector.app.BuildConfig
import com.pcconnector.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val hasUpdate: Boolean,
    val currentVersion: String,
    val latestVersion: String,
    val downloadUrl: String,
    val releaseUrl: String,
    val error: String = ""
)

object UpdateChecker {
    private const val REPO = "SaiedAhammad/Pc-Connector"
    private const val LATEST_API_URL = "https://api.github.com/repos/$REPO/releases/latest"
    private const val VERSION_JSON_URL = "https://github.com/$REPO/releases/latest/download/version.json"
    private const val FALLBACK_APK_URL = "https://github.com/$REPO/releases/latest/download/PCConnector.apk"
    private const val CHANNEL_ID = "pc_connector_updates"
    private const val NOTIFICATION_ID = 45801

    suspend fun check(): UpdateInfo = withContext(Dispatchers.IO) {
        val currentName = BuildConfig.VERSION_NAME
        val currentCode = BuildConfig.VERSION_CODE

        try {
            // Try GitHub Releases API first (always reflects latest tag cleanly)
            val apiResult = fetchJson("$LATEST_API_URL?t=${System.currentTimeMillis()}")
            if (apiResult != null) {
                val tag = apiResult.optString("tag_name", "").trim()
                val latestName = tag.removePrefix("v").ifBlank { currentName }
                val releaseUrl = apiResult.optString("html_url", "https://github.com/$REPO/releases/latest")
                var apkUrl = ""
                val assets = apiResult.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        if (a.optString("name").equals("PCConnector.apk", ignoreCase = true)) {
                            apkUrl = a.optString("browser_download_url", "")
                            break
                        }
                    }
                }
                if (apkUrl.isBlank()) {
                    apkUrl = "$FALLBACK_APK_URL?t=${System.currentTimeMillis()}"
                }
                val isNewer = isRemoteNewer(currentName, currentCode, latestName, null)
                return@withContext UpdateInfo(
                    hasUpdate = isNewer,
                    currentVersion = currentName,
                    latestVersion = latestName,
                    downloadUrl = apkUrl,
                    releaseUrl = releaseUrl
                )
            }

            // Fallback: version.json attached directly to latest release
            val verJson = fetchJson("$VERSION_JSON_URL?t=${System.currentTimeMillis()}")
            if (verJson != null) {
                val latestName = verJson.optString("versionName", currentName)
                val latestCode = verJson.optInt("versionCode", currentCode)
                val apkUrl = verJson.optString("apkUrl", "$FALLBACK_APK_URL?t=${System.currentTimeMillis()}")
                val releaseUrl = verJson.optString("releaseUrl", "https://github.com/$REPO/releases/latest")
                val isNewer = isRemoteNewer(currentName, currentCode, latestName, latestCode)
                return@withContext UpdateInfo(
                    hasUpdate = isNewer,
                    currentVersion = currentName,
                    latestVersion = latestName,
                    downloadUrl = apkUrl,
                    releaseUrl = releaseUrl
                )
            }

            UpdateInfo(
                hasUpdate = false,
                currentVersion = currentName,
                latestVersion = currentName,
                downloadUrl = "$FALLBACK_APK_URL?t=${System.currentTimeMillis()}",
                releaseUrl = "https://github.com/$REPO/releases/latest",
                error = "Could not reach GitHub right now."
            )
        } catch (e: Exception) {
            UpdateInfo(
                hasUpdate = false,
                currentVersion = currentName,
                latestVersion = currentName,
                downloadUrl = "$FALLBACK_APK_URL?t=${System.currentTimeMillis()}",
                releaseUrl = "https://github.com/$REPO/releases/latest",
                error = e.message ?: "Network error"
            )
        }
    }

    fun showUpdateNotification(context: Context, info: UpdateInfo, isBangla: Boolean) {
        if (!info.hasUpdate) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                if (isBangla) "অ্যাপ আপডেট" else "App Updates",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            nm.createNotificationChannel(channel)
        }

        val downloadIntent = Intent(Intent.ACTION_VIEW, Uri.parse(info.downloadUrl)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = PendingIntent.getActivity(context, 0, downloadIntent, flags)

        val title = if (isBangla) {
            "PC Connector নতুন আপডেট এসেছে (v${info.latestVersion})"
        } else {
            "PC Connector update available (v${info.latestVersion})"
        }
        val body = if (isBangla) {
            "সর্বশেষ APK ডাউনলোড করতে ট্যাপ করুন।"
        } else {
            "Tap to download the latest APK."
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pc_connector_logo)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        runCatching { nm.notify(NOTIFICATION_ID, notification) }
    }

    private fun fetchJson(urlString: String): JSONObject? {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6000
            readTimeout = 6000
            useCaches = false
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("User-Agent", "PCConnector-Android")
        }
        return try {
            if (conn.responseCode in 200..299) {
                val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                JSONObject(text)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun isRemoteNewer(
        currentName: String,
        currentCode: Int,
        latestName: String,
        latestCode: Int?
    ): Boolean {
        if (latestCode != null && latestCode > currentCode) return true
        val curParts = currentName.split(".").mapNotNull { it.toIntOrNull() }
        val latParts = latestName.split(".").mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(curParts.size, latParts.size)
        for (i in 0 until maxLen) {
            val c = curParts.getOrElse(i) { 0 }
            val l = latParts.getOrElse(i) { 0 }
            if (l > c) return true
            if (l < c) return false
        }
        return false
    }
}
