package com.pcconnector.app.core

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class TrustedPc(
    val pcId: String,
    val pcName: String,
    val lastIp: String,
    val tlsPort: Int,
    val fingerprint: String,
    val token: String,
    val pairedAtMs: Long,
    val macAddress: String = ""
)

class SecurityStore(context: Context) {
    private val prefs = context.getSharedPreferences("pc_connector_prefs", Context.MODE_PRIVATE)

    val deviceId: String
        get() {
            val existing = prefs.getString("device_id", null)
            if (!existing.isNullOrBlank()) return existing
            val generated = UUID.randomUUID().toString()
            prefs.edit().putString("device_id", generated).apply()
            return generated
        }

    val deviceName: String
        get() {
            val manufacturer = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
            val model = Build.MODEL.orEmpty()
            return "$manufacturer $model".trim().ifBlank { "Android Phone" }
        }

    var language: String
        get() = prefs.getString("language", "bn") ?: "bn"
        set(value) = prefs.edit().putString("language", value).apply()

    var themeMode: String
        get() = prefs.getString("theme_mode", "system") ?: "system"
        set(value) = prefs.edit().putString("theme_mode", value).apply()

    var leftHandedMouse: Boolean
        get() = prefs.getBoolean("left_handed_mouse", false)
        set(value) = prefs.edit().putBoolean("left_handed_mouse", value).apply()

    var pointerSensitivity: Float
        get() = prefs.getFloat("pointer_sensitivity", 1.5f)
        set(value) = prefs.edit().putFloat("pointer_sensitivity", value).apply()

    var lastManualIp: String
        get() = prefs.getString("last_manual_ip", "") ?: ""
        set(value) = prefs.edit().putString("last_manual_ip", value.trim()).apply()

    var hasSeenWelcomeGuide: Boolean
        get() = prefs.getBoolean("seen_welcome_guide_v1", false)
        set(value) {
            prefs.edit().putBoolean("seen_welcome_guide_v1", value).commit()
        }

    var userEmail: String
        get() = prefs.getString("user_email", "") ?: ""
        set(value) = prefs.edit().putString("user_email", value.trim()).apply()

    var userName: String
        get() = prefs.getString("user_name", "") ?: ""
        set(value) = prefs.edit().putString("user_name", value.trim()).apply()

    var userAccountConfirmed: Boolean
        get() = prefs.getBoolean("user_account_confirmed", false)
        set(value) {
            prefs.edit().putBoolean("user_account_confirmed", value).commit()
        }

    var isBanned: Boolean
        get() = prefs.getBoolean("user_access_banned", false)
        set(value) {
            prefs.edit().putBoolean("user_access_banned", value).commit()
        }

    fun hasSeenTabGuide(tabKey: String): Boolean =
        prefs.getBoolean("seen_tab_guide_$tabKey", false)

    fun markTabGuideSeen(tabKey: String) {
        prefs.edit().putBoolean("seen_tab_guide_$tabKey", true).commit()
    }

    fun resetAllGuides() {
        val editor = prefs.edit()
        editor.putBoolean("seen_welcome_guide_v1", false)
        listOf("connect", "input", "files", "remote", "tools", "settings", "fingerprint_wake").forEach {
            editor.putBoolean("seen_tab_guide_$it", false)
        }
        editor.commit()
    }

    fun getTrustedPcs(): List<TrustedPc> {
        val raw = prefs.getString("trusted_pcs", "[]") ?: "[]"
        val arr = try {
            JSONArray(raw)
        } catch (_: Exception) {
            JSONArray()
        }
        val list = mutableListOf<TrustedPc>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                TrustedPc(
                    pcId = o.optString("pcId"),
                    pcName = o.optString("pcName"),
                    lastIp = o.optString("lastIp"),
                    tlsPort = o.optInt("tlsPort", Protocol.TLS_PORT),
                    fingerprint = Protocol.normalizeFingerprint(o.optString("fingerprint")),
                    token = o.optString("token"),
                    pairedAtMs = o.optLong("pairedAtMs", 0L),
                    macAddress = WakeOnLanHelper.normalizeMac(o.optString("macAddress", ""))
                )
            )
        }
        return list
    }

    fun getTrustedPcById(pcId: String): TrustedPc? =
        getTrustedPcs().firstOrNull { it.pcId == pcId }

    fun getTrustedPcByIp(ip: String): TrustedPc? =
        getTrustedPcs().firstOrNull { it.lastIp == ip }

    fun saveTrustedPc(pc: TrustedPc) {
        val current = getTrustedPcs().filterNot { it.pcId == pc.pcId }.toMutableList()
        current.add(0, pc)
        persistTrustedPcs(current)
    }

    fun removeTrustedPc(pcId: String) {
        val filtered = getTrustedPcs().filterNot { it.pcId == pcId }
        persistTrustedPcs(filtered)
    }

    fun getCustomShortcuts(): List<Pair<String, List<String>>> {
        val raw = prefs.getString("custom_shortcuts", null)
        if (raw.isNullOrBlank()) {
            return listOf(
                "Copy" to listOf("CTRL", "C"),
                "Paste" to listOf("CTRL", "V"),
                "Undo" to listOf("CTRL", "Z"),
                "Select All" to listOf("CTRL", "A")
            )
        }
        val arr = try {
            JSONArray(raw)
        } catch (_: Exception) {
            return emptyList()
        }
        val out = mutableListOf<Pair<String, List<String>>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val label = o.optString("label")
            val keysArr = o.optJSONArray("keys") ?: continue
            val keys = mutableListOf<String>()
            for (j in 0 until keysArr.length()) {
                keys.add(keysArr.optString(j))
            }
            if (label.isNotBlank() && keys.isNotEmpty()) {
                out.add(label to keys)
            }
        }
        return out
    }

    fun saveCustomShortcuts(items: List<Pair<String, List<String>>>) {
        val arr = JSONArray()
        for ((label, keys) in items) {
            val keysArr = JSONArray()
            keys.forEach { keysArr.put(it) }
            arr.put(
                JSONObject().apply {
                    put("label", label)
                    put("keys", keysArr)
                }
            )
        }
        prefs.edit().putString("custom_shortcuts", arr.toString()).apply()
    }

    fun getGamepadBindings(): Map<String, String> {
        val defaults = DEFAULT_GAMEPAD_BINDINGS.toMutableMap()
        val raw = prefs.getString("gamepad_bindings_v1", null) ?: return defaults
        return runCatching {
            val obj = JSONObject(raw)
            obj.keys().forEach { key ->
                val v = obj.optString(key).trim().uppercase()
                if (v.isNotBlank()) defaults[key] = v
            }
            defaults
        }.getOrDefault(defaults)
    }

    fun saveGamepadBindings(map: Map<String, String>) {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v.trim().uppercase()) }
        prefs.edit().putString("gamepad_bindings_v1", obj.toString()).commit()
    }

    private fun persistTrustedPcs(list: List<TrustedPc>) {
        val arr = JSONArray()
        for (pc in list) {
            arr.put(
                JSONObject().apply {
                    put("pcId", pc.pcId)
                    put("pcName", pc.pcName)
                    put("lastIp", pc.lastIp)
                    put("tlsPort", pc.tlsPort)
                    put("fingerprint", Protocol.normalizeFingerprint(pc.fingerprint))
                    put("token", pc.token)
                    put("pairedAtMs", pc.pairedAtMs)
                    put("macAddress", WakeOnLanHelper.normalizeMac(pc.macAddress))
                }
            )
        }
        prefs.edit().putString("trusted_pcs", arr.toString()).apply()
    }

    companion object {
        val DEFAULT_GAMEPAD_BINDINGS: Map<String, String> = mapOf(
            "stick_up" to "W",
            "stick_down" to "S",
            "stick_left" to "A",
            "stick_right" to "D",
            "up" to "W",
            "down" to "S",
            "left" to "A",
            "right" to "D",
            "a" to "SPACE",
            "b" to "ESC",
            "x" to "E",
            "y" to "R",
            "l1" to "SHIFT",
            "r1" to "CTRL",
            "l2" to "MOUSE_RIGHT",
            "r2" to "MOUSE_LEFT",
            "start" to "ENTER",
            "select" to "TAB"
        )

        val FPS_GAMEPAD_BINDINGS: Map<String, String> = mapOf(
            "stick_up" to "W",
            "stick_down" to "S",
            "stick_left" to "A",
            "stick_right" to "D",
            "up" to "1",
            "down" to "3",
            "left" to "Q",
            "right" to "E",
            "a" to "SPACE",
            "b" to "C",
            "x" to "R",
            "y" to "F",
            "l1" to "SHIFT",
            "r1" to "G",
            "l2" to "MOUSE_RIGHT",
            "r2" to "MOUSE_LEFT",
            "start" to "ESC",
            "select" to "TAB"
        )

        val RACING_GAMEPAD_BINDINGS: Map<String, String> = mapOf(
            "stick_up" to "UP",
            "stick_down" to "DOWN",
            "stick_left" to "LEFT",
            "stick_right" to "RIGHT",
            "up" to "UP",
            "down" to "DOWN",
            "left" to "LEFT",
            "right" to "RIGHT",
            "a" to "SPACE",
            "b" to "S",
            "x" to "SHIFT",
            "y" to "R",
            "l1" to "C",
            "r1" to "N",
            "l2" to "DOWN",
            "r2" to "UP",
            "start" to "ENTER",
            "select" to "ESC"
        )
    }
}
