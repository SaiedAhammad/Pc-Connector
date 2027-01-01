package com.pcconnector.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pcconnector.app.BuildConfig
import com.pcconnector.app.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreScreen(
    state: MainUiState,
    userEmail: String,
    userName: String,
    onEditAccount: () -> Unit,
    onLanguageChange: (String) -> Unit,
    onThemeChange: (String) -> Unit,
    onForgetPc: (String) -> Unit,
    onCheckForUpdates: () -> Unit,
    onOpenGuide: (String) -> Unit,
    onResetGuides: () -> Unit
) {
    val context = LocalContext.current
    val bn = state.language == "bn"
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        // Creator Profile (Circular Photo + Dua Request + Copyright)
        CreatorCreditCard(bn = bn)

        // Logged-in User Account Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (bn) "ব্যবহারকারীর অ্যাকাউন্ট" else "User Account",
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (userEmail.isNotBlank()) "$userName · $userEmail"
                        else if (bn) "এখনো লগইন করা হয়নি" else "Not logged in yet",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(onClick = onEditAccount) {
                    Text(
                        if (userEmail.isNotBlank()) (if (bn) "পরিবর্তন" else "Edit")
                        else (if (bn) "লগইন" else "Login")
                    )
                }
            }
        }

        // Instructions / Help Menu (Bangla guides for every single section)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (bn) "ব্যবহার নির্দেশনা (কোনটা কীভাবে কাজ করে)" else "Instructions & Guides",
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (bn) {
                        "যেকোনো অপশনে চাপ দিলে বাংলায় ধাপে ধাপে নিয়ম দেখতে পারবেন।"
                    } else {
                        "Tap any section below to view its step-by-step guide."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                AppGuides.allSections.forEach { section ->
                    OutlinedButton(
                        onClick = { onOpenGuide(section.key) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (bn) "ℹ️ ${section.titleBn}" else "ℹ️ ${section.titleEn}")
                    }
                }
                TextButton(
                    onClick = onResetGuides,
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(if (bn) "সব পপআপ নির্দেশনা আবার দেখুন" else "Reset All Guide Popups")
                }
            }
        }

        // App Updates Card
        val info = state.updateInfo
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (info?.hasUpdate == true)
                    MaterialTheme.colorScheme.primaryContainer
                else
                    MaterialTheme.colorScheme.surface
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (bn) "অ্যাপ আপডেট" else "App Updates",
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (bn) {
                        "বর্তমান ভার্সন: v${BuildConfig.VERSION_NAME} (বিল্ড ${BuildConfig.VERSION_CODE})"
                    } else {
                        "Current version: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (info != null && !state.checkingUpdate) {
                    Text(
                        text = when {
                            info.error.isNotBlank() -> if (bn) "আপডেট চেক করা যায়নি: ${info.error}" else "Check failed: ${info.error}"
                            info.hasUpdate -> if (bn) "নতুন আপডেট পাওয়া গেছে: v${info.latestVersion}" else "New update available: v${info.latestVersion}"
                            else -> if (bn) "আপনি সর্বশেষ ভার্সন ব্যবহার করছেন (v${info.latestVersion})" else "You are on the latest version (v${info.latestVersion})"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (info.hasUpdate) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (info.hasUpdate) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onCheckForUpdates,
                        enabled = !state.checkingUpdate,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (state.checkingUpdate) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (bn) "চেক হচ্ছে…" else "Checking…")
                        } else {
                            Text(if (bn) "আপডেট চেক করুন" else "Check for Updates")
                        }
                    }

                    if (info?.hasUpdate == true) {
                        Button(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(info.downloadUrl))
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (bn) "নতুন APK" else "Download")
                        }
                    }
                }
            }
        }

        // Language selector
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.language_label), fontWeight = FontWeight.SemiBold)
                val langs = listOf("bn" to "বাংলা", "en" to "English")
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    langs.forEachIndexed { idx, pair ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(idx, langs.size),
                            selected = state.language == pair.first,
                            onClick = { onLanguageChange(pair.first) }
                        ) {
                            Text(pair.second)
                        }
                    }
                }
            }
        }

        // Theme selector
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.theme_label), fontWeight = FontWeight.SemiBold)
                val modes = listOf(
                    "light" to if (bn) "সাদা" else "White",
                    "dark" to if (bn) "কালো" else "Black",
                    "blue" to if (bn) "নীল" else "Blue"
                )
                val activeThemeKey = when (state.themeMode) {
                    "light" -> "light"
                    "dark" -> "dark"
                    else -> "blue"
                }
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { idx, pair ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                            selected = activeThemeKey == pair.first,
                            onClick = { onThemeChange(pair.first) }
                        ) {
                            Text(pair.second)
                        }
                    }
                }
            }
        }

        // Trusted PCs
        Text(
            text = stringResource(R.string.trusted_pcs_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        if (state.trustedPcs.isEmpty()) {
            Text(
                text = stringResource(R.string.no_trusted_pcs),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            state.trustedPcs.forEach { pc ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(pc.pcName, fontWeight = FontWeight.Medium)
                            Text(
                                text = pc.lastIp,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = pc.fingerprint.take(29) + "…",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { onForgetPc(pc.pcId) }) {
                            Text(if (bn) "বাতিল" else "Cancel")
                        }
                    }
                }
            }
        }

        // All 15 modules status
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (bn) "সকল ফিচার (আইটেম ১–১৫) যুক্ত করা হয়েছে" else "All Features Implemented (Items 1–15)",
                    fontWeight = FontWeight.SemiBold
                )
                Text("✓ 1–6. Discovery, TLS Security, Mouse/Bangla Keyboard, Files & Bubble Drop", style = MaterialTheme.typography.bodySmall)
                Text("✓ 7–10. Gyro, Voice, Clipboard, Media/Slides, Power & Guest QR (10m)", style = MaterialTheme.typography.bodySmall)
                Text("✓ 11–12. PC Sound (WASAPI), Live Remote Screen & CPU/RAM/Disk Stats", style = MaterialTheme.typography.bodySmall)
                Text("✓ 13–15. Webcam/Mic guide (OBS), Game Controller, Virtual Displays & Tablet", style = MaterialTheme.typography.bodySmall)
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}
