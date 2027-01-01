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
    onLanguageChange: (String) -> Unit,
    onThemeChange: (String) -> Unit,
    onForgetPc: (String) -> Unit,
    onCheckForUpdates: () -> Unit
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
                    "light" to stringResource(R.string.theme_light),
                    "dark" to stringResource(R.string.theme_dark),
                    "system" to stringResource(R.string.theme_system)
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { idx, pair ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                            selected = state.themeMode == pair.first,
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
                            Text(stringResource(R.string.forget))
                        }
                    }
                }
            }
        }

        // Honest status of upcoming modules
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.roadmap_title), fontWeight = FontWeight.SemiBold)
                Text("7. Gyro mouse, voice typing, clipboard sync, custom layouts", style = MaterialTheme.typography.bodySmall)
                Text("8. Media/browser remote, app launcher, slides, volume buttons", style = MaterialTheme.typography.bodySmall)
                Text("9. Power controls (shutdown, sleep, restart, logoff)", style = MaterialTheme.typography.bodySmall)
                Text("10. Guest QR download link (10-minute expiry)", style = MaterialTheme.typography.bodySmall)
                Text("11. PC sound on phone (WASAPI loopback)", style = MaterialTheme.typography.bodySmall)
                Text("12. Remote desktop, PC camera, CPU/RAM/GPU info", style = MaterialTheme.typography.bodySmall)
                Text("13. Phone as Windows 10 webcam + mic (OBS/softcam)", style = MaterialTheme.typography.bodySmall)
                Text("14. Game controller (ViGEmBus, gyro, rumble)", style = MaterialTheme.typography.bodySmall)
                Text("15. Virtual displays (up to 4) & graphics tablet mode", style = MaterialTheme.typography.bodySmall)
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}
