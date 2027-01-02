package com.pcconnector.app.ui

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
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pcconnector.app.BuildConfig
import com.pcconnector.app.R
import com.pcconnector.app.core.CreatorAttribution
import com.pcconnector.app.core.UpdateChecker
import kotlinx.coroutines.launch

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
    val scope = rememberCoroutineScope()
    var downloadingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableIntStateOf(0) }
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

        // 1. TOP: Theme & Language
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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

                Spacer(modifier = Modifier.height(2.dp))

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

        // 2. TOP: App Updates Card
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
                            enabled = !downloadingUpdate,
                            onClick = {
                                downloadingUpdate = true
                                downloadProgress = 0
                                scope.launch {
                                    val err = UpdateChecker.downloadAndInstallUpdate(context, info) { pct ->
                                        downloadProgress = pct
                                    }
                                    downloadingUpdate = false
                                    if (err == "install_permission_required") {
                                        Toast.makeText(
                                            context,
                                            if (bn) "অনুগ্রহ করে এই অ্যাপের ‘Install unknown apps’ চালু করে আবার চাপ দিন।"
                                            else "Allow 'Install unknown apps' for PC Connector, then tap Update again.",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    } else if (err != null) {
                                        Toast.makeText(
                                            context,
                                            if (bn) "ইন-অ্যাপ ডাউনলোড হয়নি ($err) — ব্রাউজারে খুলছি…" else "In-app download failed ($err) — opening browser…",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        CreatorAttribution.openExternalUrl(context, info.downloadUrl)
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                if (downloadingUpdate) {
                                    if (bn) "আপডেট $downloadProgress%" else "Updating $downloadProgress%"
                                } else {
                                    if (bn) "আপডেট করুন" else "Update Now"
                                }
                            )
                        }
                    }
                }
            }
        }

        // 3. MIDDLE: Logged-in User Account Card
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

        // 4. MIDDLE: Saved / Trusted PCs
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

        // 5. BOTTOM: Instructions & Guides
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (bn) "ব্যবহার নির্দেশনা" else "Instructions & Guides",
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

        // 6. BOTTOM: Creator Profile Card (Circular Photo + Dua + Facebook ID/Page + Copyright)
        CreatorCreditCard(bn = bn)

        Spacer(modifier = Modifier.height(16.dp))
    }
}
