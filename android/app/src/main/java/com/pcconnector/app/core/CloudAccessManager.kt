package com.pcconnector.app.core

import android.os.Build
import com.pcconnector.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Syncs Android user registrations directly into Firestore (`app_checkins/{emailHash}`)
 * and enforces live ban status checks against the PII-free `app_bans/{emailHash}` collection.
 * Zero extra SDKs or google-services.json required — uses Firestore REST API with server timestamps.
 */
object CloudAccessManager {
    private const val PROJECT_ID = "gen-lang-client-0312841821"
    private const val DATABASE_ID = "ai-studio-pcconnector-4580b5fc-ff15-46d3-8cc0-266499751491"
    private const val BASE_DOCS_URL =
        "https://firestore.googleapis.com/v1/projects/$PROJECT_ID/databases/$DATABASE_ID/documents"
    private const val COMMIT_URL = "$BASE_DOCS_URL:commit"
    private const val DOC_NAME_PREFIX =
        "projects/$PROJECT_ID/databases/$DATABASE_ID/documents"

    data class SyncResult(
        val synced: Boolean,
        val banned: Boolean,
        val error: String = ""
    )

    fun emailHash(email: String): String {
        val clean = email.trim().lowercase()
        val digest = MessageDigest.getInstance("SHA-256").digest(clean.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun deviceModelLabel(): String {
        val mfg = Build.MANUFACTURER?.trim().orEmpty()
        val model = Build.MODEL?.trim().orEmpty()
        val raw = if (model.startsWith(mfg, ignoreCase = true)) model else "$mfg $model".trim()
        return raw.ifBlank { "Android Phone" }.take(120)
    }

    /**
     * Checks the PII-free `app_bans/{emailHash}` document.
     * Returns true ONLY when the admin explicitly marked this email as banned.
     * Fails open (returns false) if offline on LAN so Wi-Fi usage never breaks without internet.
     */
    suspend fun checkIsBanned(email: String): Boolean = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim().lowercase()
        if (!cleanEmail.contains("@")) return@withContext false
        val hash = emailHash(cleanEmail)
        var conn: HttpURLConnection? = null
        try {
            conn = (URL("$BASE_DOCS_URL/app_bans/$hash").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 6000
                useCaches = false
                setRequestProperty("Cache-Control", "no-cache")
            }
            if (conn.responseCode !in 200..299) return@withContext false
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            val fields = json.optJSONObject("fields") ?: return@withContext false
            val bannedObj = fields.optJSONObject("banned") ?: return@withContext false
            bannedObj.optBoolean("booleanValue", false)
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Registers a new user (or updates heartbeat for an active returning user) in `app_checkins/{emailHash}`
     * using Firestore server timestamps (`REQUEST_TIME`). Immediately blocks if banned.
     */
    suspend fun registerOrHeartbeat(email: String, fullName: String): SyncResult = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim().lowercase().take(200)
        val cleanName = fullName.trim().ifBlank { "User" }.take(120)
        if (!cleanEmail.contains("@") || !cleanEmail.contains(".")) {
            return@withContext SyncResult(synced = false, banned = false, error = "Invalid email")
        }

        // Check ban status first so banned users get locked instantly
        if (checkIsBanned(cleanEmail)) {
            return@withContext SyncResult(synced = true, banned = true)
        }

        val hash = emailHash(cleanEmail)
        val device = deviceModelLabel()
        val version = BuildConfig.VERSION_NAME.take(40)
        val docPath = "$DOC_NAME_PREFIX/app_checkins/$hash"

        // Step 1: Try create (exists=false) so createdAt is set exactly once by REQUEST_TIME
        val createResult = sendCommit(
            JSONObject().apply {
                put("writes", JSONArray().apply {
                    put(JSONObject().apply {
                        put("currentDocument", JSONObject().apply { put("exists", false) })
                        put("update", JSONObject().apply {
                            put("name", docPath)
                            put("fields", JSONObject().apply {
                                put("emailHash", strField(hash))
                                put("email", strField(cleanEmail))
                                put("displayName", strField(cleanName))
                                put("deviceModel", strField(device))
                                put("platform", strField("android"))
                                put("appVersion", strField(version))
                                put("status", strField("active"))
                            })
                        })
                        put("updateTransforms", JSONArray().apply {
                            put(serverTimeTransform("createdAt"))
                            put(serverTimeTransform("lastSeenAt"))
                        })
                    })
                })
            }
        )

        if (createResult.first in 200..299) {
            return@withContext SyncResult(synced = true, banned = false)
        }

        // Step 2: If document already exists (409 / ALREADY_EXISTS), send heartbeat update preserving createdAt & status
        val isExists = createResult.first == 409 || createResult.second.contains("ALREADY_EXISTS", ignoreCase = true)
        if (isExists) {
            val updateResult = sendCommit(
                JSONObject().apply {
                    put("writes", JSONArray().apply {
                        put(JSONObject().apply {
                            put("currentDocument", JSONObject().apply { put("exists", true) })
                            put("updateMask", JSONObject().apply {
                                put("fieldPaths", JSONArray().apply {
                                    put("displayName")
                                    put("deviceModel")
                                    put("platform")
                                    put("appVersion")
                                })
                            })
                            put("update", JSONObject().apply {
                                put("name", docPath)
                                put("fields", JSONObject().apply {
                                    put("displayName", strField(cleanName))
                                    put("deviceModel", strField(device))
                                    put("platform", strField("android"))
                                    put("appVersion", strField(version))
                                })
                            })
                            put("updateTransforms", JSONArray().apply {
                                put(serverTimeTransform("lastSeenAt"))
                            })
                        })
                    })
                }
            )
            if (updateResult.first in 200..299) {
                return@withContext SyncResult(synced = true, banned = false)
            }
            // If update was denied because status is 'banned', re-verify ban flag immediately
            if (updateResult.first == 403) {
                return@withContext SyncResult(synced = false, banned = checkIsBanned(cleanEmail), error = "Access denied")
            }
            return@withContext SyncResult(synced = false, banned = false, error = "HTTP ${updateResult.first}")
        }

        if (createResult.first == 403 && checkIsBanned(cleanEmail)) {
            return@withContext SyncResult(synced = true, banned = true)
        }

        SyncResult(synced = false, banned = false, error = "HTTP ${createResult.first}")
    }

    private fun strField(value: String): JSONObject = JSONObject().put("stringValue", value)

    private fun serverTimeTransform(fieldPath: String): JSONObject = JSONObject().apply {
        put("fieldPath", fieldPath)
        put("setToServerValue", "REQUEST_TIME")
    }

    private fun sendCommit(payload: JSONObject): Pair<Int, String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(COMMIT_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8000
                readTimeout = 8000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            conn.outputStream.use { os ->
                os.write(payload.toString().toByteArray(Charsets.UTF_8))
                os.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            Pair(code, body)
        } catch (e: Exception) {
            Pair(-1, e.message.orEmpty())
        } finally {
            conn?.disconnect()
        }
    }
}
