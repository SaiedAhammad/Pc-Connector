package com.pcconnector.app.core

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.widget.Toast
import com.pcconnector.app.R
import java.security.MessageDigest

/**
 * Embedded creator attribution & integrity verifier.
 * Stores author name, Dua request, and copyright notice in encoded form and
 * verifies the bundled profile image SHA-256 digest at runtime.
 */
object CreatorAttribution {
    private const val XOR_KEY = 0x5A
    private const val EXPECTED_PHOTO_SHA256 =
        "195a8a56b2d56d832d53506940fda101b84c5a175b1919ece7ac7142fd5a0711"

    const val FACEBOOK_PROFILE_URL = "https://www.facebook.com/share/1AKvbgzx3H/"
    const val FACEBOOK_PAGE_URL = "https://www.facebook.com/share/1KgcxK3xbc/"

    fun openExternalUrl(context: Context, url: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return
        val uri = Uri.parse(cleanUrl)
        val viewIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(viewIntent)
            return
        } catch (_: Exception) {
            // Try plain VIEW without BROWSABLE category or with chooser
        }
        try {
            val fallback = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(fallback, "Open link").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            return
        } catch (_: Exception) {
            // Final fallback: copy link to clipboard and inform user
            runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("PC Connector Link", cleanUrl))
            }
            runCatching {
                Toast.makeText(
                    context,
                    "লিংকটি কপি হয়েছে — ব্রাউজারে পেস্ট করে খুলুন",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun messengerHelpText(bn: Boolean): String =
        if (bn) "যদি কোনো সমস্যা হয়, মেসেঞ্জারে জানান!"
        else "If you face any issue, message me on Messenger!"

    private const val ENC_NAME_BN = "uvziuvzkuvzduvz1uvzmuv3duvz8err83Lr847r89Lr917r89Lr8/A=="
    private const val ENC_NAME_EN = "CTszPz56GzI7Nzc7Pg=="
    private const val ENC_DUA_BN =
        "uvz8uv3Ruv3Fuvzkuvzqerr8/Lr86rr8zLr85Lr84rr917r8/mB6uvzVuvzderr837r917r89br85Lr88Lr8xbr85Xq6/Pe6/OS6/Oi6/dF6uvzouvzkuvzNuvzouv3derr89rr85Hq6/M+6/OS6/Ma6/d16uvzVuvzouv3derr837r88rr927r8zbr917r86rr843q6/M+6/Oq6/d16uvzcuvz0uvzkuvzqerr8xrr88rr917r89Xq6/Py6/dG6/cW6/OR6uvzPuvzquvz2uv3duvzyuv/+err81br8xbr85Xq6/Pa6/PK6/de6/P26/du6/Pa6/OS6/PK6/de6/P26/PZ6uvzJerr88Lr86rr85br8wLr85br8/rr8/Lr93br86nq6/OK6/OS6/P+6/d16uvz2uvzluvzyuvzkuvz0uv3Yuvzouv3Xuvz1uv3derr87Lr93br8xbr85Lr86nq6/M+6/Oq6/P66/d16uvzwuvzkuvzquv3duvzyuv/+"
    private const val ENC_DUA_EN =
        "Hi87egg/Ky8/KS5gehM8ei4yMyl6OyoqejMpejI/Nio8LzZ6LjV6IzUvdnoqNj87KT96KD83Pzc4Pyh6Nz96MzR6IzUvKHoqKDsjPygpdHocPz82ejwoPz96LjV6KTI7KD96My56LTMuMno8KDM/ND4pejs0Pno8OzczNiN6PDUoejwoPz90"
    private const val ENC_COPYRIGHT_BN =
        "mPN6uv3yuv38uv3yuv33err84rr85Lr83br89br85rr93br8/Hq6/Ny6/OO6/PS6/de6/PS6/Px6cgk7Mz8+ehsyOzc3Oz5zerjaznq6/OK6/Oq6/de6/Pa6/OK6/de6/Pa6/P66/de6/PZ6uvziuvzYuvzquvzPuv3Xuvztuvzluvz+"
    private const val ENC_COPYRIGHT_EN =
        "mPN6aGpobXoJOzM/PnobMjs3Nzs+erjaznobNjZ6CDM9Mi4pegg/KT8oLD8+"

    private fun decode(encoded: String): String {
        return try {
            val raw = Base64.decode(encoded, Base64.DEFAULT)
            val decoded = ByteArray(raw.size) { i -> (raw[i].toInt() xor XOR_KEY).toByte() }
            String(decoded, Charsets.UTF_8)
        } catch (_: Exception) {
            "Saied Ahammad"
        }
    }

    val nameBn: String by lazy { decode(ENC_NAME_BN) }
    val nameEn: String by lazy { decode(ENC_NAME_EN) }
    val duaBn: String by lazy { decode(ENC_DUA_BN) }
    val duaEn: String by lazy { decode(ENC_DUA_EN) }
    val copyrightBn: String by lazy { decode(ENC_COPYRIGHT_BN) }
    val copyrightEn: String by lazy { decode(ENC_COPYRIGHT_EN) }

    fun displayName(bn: Boolean): String = if (bn) "$nameBn ($nameEn)" else nameEn
    fun duaText(bn: Boolean): String = if (bn) duaBn else duaEn
    fun copyrightText(bn: Boolean): String = if (bn) copyrightBn else copyrightEn

    fun verifyPhotoIntegrity(context: Context): Boolean {
        return try {
            context.resources.openRawResource(R.drawable.creator_saied_ahammad).use { input ->
                val md = MessageDigest.getInstance("SHA-256")
                val buf = ByteArray(8192)
                var read: Int
                while (input.read(buf).also { read = it } != -1) {
                    md.update(buf, 0, read)
                }
                val digestHex = md.digest().joinToString("") { "%02x".format(it) }
                digestHex.equals(EXPECTED_PHOTO_SHA256, ignoreCase = true)
            }
        } catch (_: Exception) {
            false
        }
    }
}
