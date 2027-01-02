package com.pcconnector.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.pcconnector.app.core.BiometricHelper
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pcconnector.app.R
import com.pcconnector.app.core.ConnectorClient
import com.pcconnector.app.core.DiscoveredPc
import com.pcconnector.app.core.TrustedPc

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConnectScreen(
    state: MainUiState,
    client: ConnectorClient,
    onScan: () -> Unit,
    onScanQr: () -> Unit,
    onManualIpChange: (String) -> Unit,
    onConnectManual: (String) -> Unit,
    onConnectDiscovered: (DiscoveredPc) -> Unit,
    onConnectTrusted: (TrustedPc) -> Unit,
    onSubmitPairing: (pin: String, password: String, qrJson: String) -> Unit,
    onAddCustomShortcut: (String, List<String>) -> Unit,
    onRemoveCustomShortcut: (Int) -> Unit,
    onPowerConfirmed: (String) -> Unit,
    onWakeTrusted: (TrustedPc, (Boolean) -> Unit) -> Unit = { _, cb -> cb(false) },
    onUpdateTrustedMac: (String, String, (Boolean) -> Unit) -> Unit = { _, _, cb -> cb(false) },
    hasSeenWakeGuide: () -> Boolean = { true },
    onOpenWakeGuide: () -> Unit = {},
    onDisconnect: () -> Unit
) {
    val bn = state.language == "bn"
    val context = LocalContext.current
    val isConnected = state.phase == ConnectionPhase.AUTHENTICATED
    val scrollState = rememberScrollState()
    var bioStatus by remember { mutableStateOf("") }

    // Deduplicate PCs so the active or paired PC never repeats across multiple cards
    val visibleDiscovered = remember(state.discoveredPcs, state.trustedPcs, state.activePcId, state.activeIp, isConnected) {
        state.discoveredPcs.filter { pc ->
            val matchesActive = isConnected && (pc.pcId == state.activePcId || pc.ip == state.activeIp)
            val alreadyInTrusted = state.trustedPcs.any { it.pcId == pc.pcId }
            !matchesActive && !alreadyInTrusted
        }
    }
    val visibleTrusted = remember(state.trustedPcs, state.activePcId, state.activeIp, isConnected) {
        state.trustedPcs.filter { pc ->
            !(isConnected && (pc.pcId == state.activePcId || pc.lastIp == state.activeIp))
        }
    }

    var newLabel by remember { mutableStateOf("") }
    var newKeyInput by remember { mutableStateOf("") }
    var pendingPowerAction by remember { mutableStateOf<String?>(null) }
    var editingMacPc by remember { mutableStateOf<TrustedPc?>(null) }
    val selectedModifiers = remember { mutableStateListOf<String>() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Brand & single connection summary card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_pc_connector_logo),
                    contentDescription = stringResource(R.string.app_name),
                    modifier = Modifier.size(48.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = when (state.phase) {
                            ConnectionPhase.AUTHENTICATED -> "${stringResource(R.string.status_connected)}: ${state.activePcName}"
                            ConnectionPhase.WAITING_ACCEPT -> stringResource(R.string.waiting_accept)
                            ConnectionPhase.CONNECTING -> if (bn) "কানেক্ট হচ্ছে…" else "Connecting…"
                            else -> stringResource(R.string.status_disconnected)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isConnected) Color(0xFF22C55E) else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (isConnected) FontWeight.SemiBold else FontWeight.Normal
                    )
                    if (isConnected && state.activeIp.isNotBlank()) {
                        Text(
                            text = state.activeIp,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (isConnected || state.phase == ConnectionPhase.WAITING_ACCEPT || state.phase == ConnectionPhase.CONNECTING) {
                    OutlinedButton(onClick = onDisconnect) {
                        Text(
                            if (state.phase == ConnectionPhase.CONNECTING || state.phase == ConnectionPhase.WAITING_ACCEPT) {
                                stringResource(R.string.cancel)
                            } else {
                                stringResource(R.string.disconnect)
                            }
                        )
                    }
                }
            }
        }

        if (state.errorMessage.isNotBlank()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = state.errorMessage,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (state.phase == ConnectionPhase.WAITING_ACCEPT) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.waiting_accept),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        // Connection controls (only prominently shown when NOT connected to reduce clutter)
        if (!isConnected) {
            Button(
                onClick = onScanQr,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (bn) "QR কোড স্ক্যান করে কানেক্ট করুন" else "Scan QR Code to Connect")
            }

            // Saved / Trusted PCs (one clean Connect button each)
            if (visibleTrusted.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.trusted_pcs_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                visibleTrusted.forEach { pc ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pc.pcName, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = if (pc.macAddress.isNotBlank()) "${pc.lastIp} • ${pc.macAddress}" else pc.lastIp,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Button(onClick = { onConnectTrusted(pc) }) {
                                    Text(stringResource(R.string.connect))
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        if (!hasSeenWakeGuide()) {
                                            onOpenWakeGuide()
                                        } else if (pc.macAddress.isBlank()) {
                                            editingMacPc = pc
                                        } else {
                                            BiometricHelper.authenticate(
                                                context = context,
                                                title = if (bn) "ফিঙ্গারপ্রিন্ট Wake-on-LAN" else "Fingerprint Wake-on-LAN",
                                                subtitle = if (bn) "ল্যাপটপ চালু/জাগাতে ফিঙ্গারপ্রিন্ট দিন" else "Touch sensor to wake laptop",
                                                onSuccess = {
                                                    onWakeTrusted(pc) { sent ->
                                                        bioStatus = if (sent) {
                                                            if (bn) "Wake সিগন্যাল পাঠানো হয়েছে! ল্যাপটপ চালু হলে অটো-কানেক্ট হবে ✓"
                                                            else "Wake signal sent! Will auto-connect once laptop wakes ✓"
                                                        } else {
                                                            if (bn) "Wake সিগন্যাল পাঠানো যায়নি — MAC ঠিকানা চেক করুন"
                                                            else "Could not send Wake packet — check MAC address"
                                                        }
                                                    }
                                                },
                                                onError = { bioStatus = it }
                                            )
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    modifier = Modifier.weight(1.4f)
                                ) {
                                    Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (bn) "ফিঙ্গারপ্রিন্ট চালু / Wake" else "Fingerprint Wake PC",
                                        fontSize = 11.5.sp
                                    )
                                }
                                TextButton(
                                    onClick = { editingMacPc = pc },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = if (pc.macAddress.isBlank()) {
                                            if (bn) "MAC যোগ" else "Add MAC"
                                        } else {
                                            if (bn) "MAC" else "MAC"
                                        },
                                        fontSize = 11.5.sp
                                    )
                                }
                                TextButton(
                                    onClick = onOpenWakeGuide,
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = if (bn) "নিয়ম" else "Guide",
                                        fontSize = 11.5.sp
                                    )
                                }
                            }
                        }
                    }
                }
                if (bioStatus.isNotBlank()) {
                    Text(
                        text = bioStatus,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Auto-Discovery for NEW PCs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (bn) "নতুন কম্পিউটার খুঁজুন" else "Discover New PCs",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedButton(onClick = onScan, enabled = !state.isScanning) {
                    if (state.isScanning) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.scanning))
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.scan_pcs))
                    }
                }
            }

            if (visibleDiscovered.isEmpty() && visibleTrusted.isEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.no_pcs_found),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                visibleDiscovered.forEach { pc ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Computer,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pc.pcName, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = pc.ip,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Button(onClick = { onConnectDiscovered(pc) }) {
                                Text(stringResource(R.string.connect))
                            }
                        }
                    }
                }
            }

            // USB Tethering section
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Usb,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (bn) "USB ক্যাবল দিয়ে কানেক্ট (USB Tethering)" else "USB Cable Connection (USB Tethering)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (bn) {
                                "১. ফোন আর ল্যাপটপ USB ডাটা ক্যাবল দিয়ে লাগান।\n" +
                                    "২. ফোনের Settings → Hotspot & tethering → USB tethering চালু করুন।\n" +
                                    "৩. এরপর উপরের ‘স্ক্যান’ বাটনে চাপ দিন — সবচেয়ে দ্রুত ও ল্যাগ-মুক্ত কানেকশন পাবেন!"
                            } else {
                                "1. Plug your phone into the PC using a USB data cable.\n" +
                                    "2. Enable Settings → Hotspot & tethering → USB tethering.\n" +
                                    "3. Tap Scan above for the fastest, lag-free connection!"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Manual IP section
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.manual_ip_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedTextField(
                        value = state.manualIp,
                        onValueChange = onManualIpChange,
                        placeholder = { Text(stringResource(R.string.manual_ip_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { onConnectManual(state.manualIp) },
                        enabled = state.manualIp.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.connect))
                    }
                }
            }
        } else {
            // CONNECTED: Quick Media, Volume, App Launcher, Browser Switcher, Slides & Custom Shortcuts
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (bn) "মিডিয়া ও ভলিউম" else "Media & Volume",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { client.sendMediaAction("prev") }, modifier = Modifier.weight(1f)) { Text("⏮") }
                        Button(onClick = { client.sendMediaAction("play_pause") }, modifier = Modifier.weight(1f)) { Text("⏯") }
                        OutlinedButton(onClick = { client.sendMediaAction("next") }, modifier = Modifier.weight(1f)) { Text("⏭") }
                        OutlinedButton(onClick = { client.sendMediaAction("mute") }, modifier = Modifier.weight(1f)) { Text("🔇") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { client.sendVolumeDelta(-2) },
                            contentPadding = PaddingValues(horizontal = 4.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text("Vol-", fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = { client.sendVolumeDelta(2) },
                            contentPadding = PaddingValues(horizontal = 4.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text("Vol+", fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = { client.sendMediaAction("seek_back") },
                            contentPadding = PaddingValues(horizontal = 4.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text("⏪") }
                        OutlinedButton(
                            onClick = { client.sendMediaAction("seek_forward") },
                            contentPadding = PaddingValues(horizontal = 4.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text("⏩") }
                        OutlinedButton(
                            onClick = { client.sendMediaAction("fullscreen") },
                            contentPadding = PaddingValues(horizontal = 4.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text("⛶") }
                    }

                    Text(
                        text = if (bn) "অ্যাপ লঞ্চার" else "Quick App Launcher",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "youtube" to "YouTube",
                            "netflix" to "Netflix",
                            "vlc" to "VLC",
                            "spotify" to "Spotify",
                            "explorer" to "Files",
                            "notepad" to "Notepad",
                            "calc" to "Calc"
                        ).forEach { (id, label) ->
                            OutlinedButton(
                                onClick = { client.launchApp(id) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) { Text(label, fontSize = 12.sp) }
                        }
                    }

                    Text(
                        text = if (bn) "ব্রাউজার ও অ্যাপ সুইচার" else "Browser & App Switcher",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(onClick = { client.appSwitch("alt_tab") }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text("Alt+Tab", fontSize = 12.sp) }
                        OutlinedButton(onClick = { client.appSwitch("task_view") }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text("Windows", fontSize = 12.sp) }
                        OutlinedButton(onClick = { client.appSwitch("show_desktop") }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text("Desktop", fontSize = 12.sp) }
                        OutlinedButton(onClick = { client.appSwitch("prev_tab") }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text("Prev Tab", fontSize = 12.sp) }
                        OutlinedButton(onClick = { client.appSwitch("next_tab") }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text("Next Tab", fontSize = 12.sp) }
                        OutlinedButton(onClick = { client.appSwitch("new_tab") }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text("New Tab", fontSize = 12.sp) }
                        OutlinedButton(onClick = { client.appSwitch("close_tab") }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text("Close Tab", fontSize = 12.sp) }
                        OutlinedButton(onClick = { client.appSwitch("back") }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text("Back", fontSize = 12.sp) }
                        OutlinedButton(onClick = { client.appSwitch("refresh") }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text("Refresh", fontSize = 12.sp) }
                    }

                    Text(
                        text = if (bn) "প্রেজেন্টেশন স্লাইড" else "Presentation Slides",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { client.sendSlideAction("prev") }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) {
                            Text(if (bn) "আগে" else "Prev", fontSize = 12.sp)
                        }
                        Button(onClick = { client.sendSlideAction("next") }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) {
                            Text(if (bn) "পরবর্তী" else "Next", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = { client.sendSlideAction("start") }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) {
                            Text("Start", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = { client.sendSlideAction("end") }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) {
                            Text("End", fontSize = 12.sp)
                        }
                    }
                }
            }

            // Custom Shortcut Builder with 1-tap CTRL / WIN / ALT / SHIFT modifier chips
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (bn) "কাস্টম শর্টকাট" else "Custom Shortcuts",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (state.customShortcuts.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.customShortcuts.forEachIndexed { idx, (label, keys) ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedButton(
                                        onClick = { client.sendKeyCombo(keys) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text("$label (${keys.joinToString("+")})", fontSize = 12.sp)
                                    }
                                    TextButton(
                                        onClick = { onRemoveCustomShortcut(idx) },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text("✕", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        text = if (bn) "১-ট্যাপে বাটন বেছে নিন:" else "Tap modifiers to combine:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("CTRL", "WIN", "ALT", "SHIFT").forEach { mod ->
                            val selected = selectedModifiers.contains(mod)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = if (selected) 1f else 0.35f),
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable {
                                        if (selected) selectedModifiers.remove(mod)
                                        else selectedModifiers.add(mod)
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mod,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = newLabel,
                            onValueChange = { newLabel = it },
                            placeholder = { Text(if (bn) "নাম (Save)" else "Label") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = newKeyInput,
                            onValueChange = { newKeyInput = it.uppercase() },
                            placeholder = { Text(if (bn) "কী (S / D / TAB)" else "Key (S/D)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Button(
                        enabled = newLabel.isNotBlank() && (selectedModifiers.isNotEmpty() || newKeyInput.isNotBlank()),
                        onClick = {
                            val extra = newKeyInput.split("+").map { it.trim().uppercase() }.filter { it.isNotEmpty() }
                            val combined = (selectedModifiers.toList() + extra).distinct()
                            if (combined.isNotEmpty()) {
                                onAddCustomShortcut(newLabel.trim(), combined)
                                newLabel = ""
                                newKeyInput = ""
                                selectedModifiers.clear()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val preview = (selectedModifiers.toList() + newKeyInput.trim().uppercase().takeIf { it.isNotBlank() }.let { listOfNotNull(it) }).joinToString("+")
                        Text(
                            if (preview.isNotBlank()) (if (bn) "যোগ করুন ($preview)" else "Add ($preview)")
                            else (if (bn) "শর্টকাট যোগ করুন" else "Add Shortcut")
                        )
                    }
                }
            }

            // Remote Power Controls (below all Connect & Remote options, with mandatory confirmation)
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (bn) "রিমোট পাওয়ার কন্ট্রোল" else "Remote Power Controls",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = {
                                if (!hasSeenWakeGuide()) {
                                    onOpenWakeGuide()
                                } else {
                                    BiometricHelper.authenticate(
                                        context = context,
                                        title = if (bn) "ফিঙ্গারপ্রিন্ট যাচাই" else "Fingerprint Verification",
                                        subtitle = if (bn) "ল্যাপটপ স্ক্রিন জাগাতে ও Win+L আনলক করতে ফিঙ্গারপ্রিন্ট দিন" else "Touch sensor to wake & unlock laptop",
                                        onSuccess = {
                                            onPowerConfirmed("wake_unlock")
                                            bioStatus = if (bn) "Wake ও আনলক সিগন্যাল পাঠানো হয়েছে ✓" else "Wake & unlock signal sent ✓"
                                        },
                                        onError = { bioStatus = it }
                                    )
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1.25f)
                        ) {
                            Icon(Icons.Default.Fingerprint, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (bn) "ফিঙ্গারপ্রিন্ট Wake / Unlock" else "Wake / Unlock", fontSize = 11.5.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                BiometricHelper.authenticate(
                                    context = context,
                                    title = if (bn) "ফিঙ্গারপ্রিন্ট যাচাই" else "Fingerprint Verification",
                                    subtitle = if (bn) "ল্যাপটপ লক করতে ফিঙ্গারপ্রিন্ট দিন" else "Touch sensor to lock laptop",
                                    onSuccess = {
                                        onPowerConfirmed("lock")
                                        bioStatus = if (bn) "ল্যাপটপ লক করা হয়েছে ✓" else "Laptop locked ✓"
                                    },
                                    onError = { bioStatus = it }
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (bn) "লক করুন" else "Lock PC", fontSize = 11.5.sp)
                        }
                    }
                    if (bioStatus.isNotBlank()) {
                        Text(
                            text = bioStatus,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { pendingPowerAction = "sleep" },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text(if (bn) "স্লিপ" else "Sleep", fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = { pendingPowerAction = "logoff" },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text(if (bn) "লগঅফ" else "Sign Out", fontSize = 12.sp) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { pendingPowerAction = "restart" },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text(if (bn) "রিস্টার্ট" else "Restart", fontSize = 12.sp) }
                        Button(
                            onClick = { pendingPowerAction = "shutdown" },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text(if (bn) "শাটডাউন" else "Shutdown", fontSize = 12.sp) }
                    }
                }
            }
        }

        // Network tips (compact)
        if (!isConnected) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.network_tips_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.network_tips_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }

    // Pairing Modal
    if (state.phase == ConnectionPhase.NEEDS_PAIRING) {
        var pin by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var qrJson by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = onDisconnect,
            title = { Text(stringResource(R.string.pair_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${state.activePcName} (${state.activeIp})",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (state.activeFingerprint.isNotBlank()) {
                        Text(
                            text = "${stringResource(R.string.fingerprint_label)}:\n${state.activeFingerprint.take(35)}…",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { if (it.length <= 6) pin = it.filter { c -> c.isDigit() } },
                        label = { Text(stringResource(R.string.pin_label)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (state.requiresPassword) {
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text(stringResource(R.string.password_label)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = qrJson,
                        onValueChange = { qrJson = it },
                        label = { Text(stringResource(R.string.qr_payload_label)) },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { onSubmitPairing(pin, password, qrJson) },
                    enabled = pin.length == 6 || password.isNotBlank() || qrJson.isNotBlank()
                ) {
                    Text(stringResource(R.string.pair_and_connect))
                }
            },
            dismissButton = {
                TextButton(onClick = onDisconnect) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    pendingPowerAction?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingPowerAction = null },
            title = { Text(if (bn) "নিশ্চিত করুন" else "Confirm Power Action") },
            text = {
                Text(
                    if (bn) "আপনি কি সত্যিই ল্যাপটপ '$action' করতে চান?"
                    else "Are you sure you want to '$action' your laptop?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onPowerConfirmed(action)
                        pendingPowerAction = null
                    }
                ) {
                    Text(if (bn) "হ্যাঁ, নিশ্চিত" else "Confirm")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPowerAction = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    editingMacPc?.let { pc ->
        var macInput by remember(pc.pcId) { mutableStateOf(pc.macAddress) }
        var macError by remember(pc.pcId) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { editingMacPc = null },
            title = { Text(if (bn) "ল্যাপটপের MAC ঠিকানা (Wake-on-LAN)" else "Laptop MAC Address (Wake-on-LAN)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (bn) {
                            "ল্যাপটপ বন্ধ বা স্লিপ থাকা অবস্থায় চালু করতে MAC ঠিকানা দরকার। কানেক্ট থাকা অবস্থায় এটি অটো-সেভ হয়, অথবা CMD-তে getmac লিখে দেখুন।"
                        } else {
                            "Required to send Wake-on-LAN packets while your laptop sleeps or is shut down. Auto-saved when connected, or run 'getmac' in CMD."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = macInput,
                        onValueChange = {
                            macInput = it
                            macError = ""
                        },
                        placeholder = { Text("AA:BB:CC:DD:EE:FF") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (macError.isNotBlank()) {
                        Text(macError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateTrustedMac(pc.pcId, macInput) { ok ->
                            if (ok) {
                                bioStatus = if (bn) "MAC ঠিকানা সেভ হয়েছে ✓" else "MAC address saved ✓"
                                editingMacPc = null
                            } else {
                                macError = if (bn) "সঠিক MAC ঠিকানা দিন (যেমন AA:BB:CC:DD:EE:FF)" else "Enter a valid MAC (e.g. AA:BB:CC:DD:EE:FF)"
                            }
                        }
                    }
                ) {
                    Text(if (bn) "সেভ করুন" else "Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingMacPc = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}
