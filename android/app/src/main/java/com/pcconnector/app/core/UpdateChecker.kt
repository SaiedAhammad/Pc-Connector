package com.pcconnector.app.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.pcconnector.app.BuildConfig
import com.pcconnector.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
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

    /**
     * Downloads the latest APK directly into app cache and launches Android's
     * native package installer so the app updates in-place with one tap.
     */
    suspend fun downloadAndInstallUpdate(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit
    ): String? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            withContext(Dispatchers.Main) {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(permIntent) }
            }
            return@withContext "install_permission_required"
        }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val targetApk = File(updatesDir, "PCConnector-${info.latestVersion}.apk")
        var currentUrl = info.downloadUrl

        try {
            var conn: HttpURLConnection? = null
            var redirects = 0
            while (redirects < 6) {
                val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = true
                    connectTimeout = 15000
                    readTimeout = 60000
                    setRequestProperty("User-Agent", "PCConnector-Android")
                }
                c.connect()
                val code = c.responseCode
                if (code in 301..308) {
                    val loc = c.getHeaderField("Location")
                    c.disconnect()
                    if (loc.isNullOrBlank()) break
                    currentUrl = loc
                    redirects++
                    continue
                }
                conn = c
                break
            }

            if (conn == null || conn.responseCode !in 200..299) {
                val code = conn?.responseCode ?: -1
                conn?.disconnect()
                return@withContext "HTTP $code"
            }

            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                FileOutputStream(targetApk).use { out ->
                    val buf = ByteArray(32 * 1024)
                    var readTotal = 0L
                    var lastPct = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        readTotal += n
                        if (total > 0L) {
                            val pct = ((readTotal * 100L) / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                withContext(Dispatchers.Main) { onProgress(pct) }
                            }
                        }
                    }
                    out.flush()
                }
            }
            conn.disconnect()

            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                targetApk
            )
            withContext(Dispatchers.Main) {
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(apkUri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(installIntent)
            }
            null
        } catch (e: Exception) {
            e.message ?: "Download failed"
        }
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
