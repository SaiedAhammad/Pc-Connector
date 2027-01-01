package com.pcconnector.app.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pcconnector.app.R
import com.pcconnector.app.core.ConnectorClient

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RemoteScreen(
    state: MainUiState,
    client: ConnectorClient,
    onAddCustomShortcut: (String, List<String>) -> Unit,
    onRemoveCustomShortcut: (Int) -> Unit,
    onPowerConfirmed: (String) -> Unit
) {
    val context = LocalContext.current
    val bn = state.language == "bn"

    if (state.phase != ConnectionPhase.AUTHENTICATED) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.need_connection),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        return
    }

    var gyroEnabled by remember { mutableStateOf(false) }
    val sensorManager = remember { context.getSystemService(Context.SENSOR_SERVICE) as SensorManager }
    val gyroSensor = remember { sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) }

    DisposableEffect(gyroEnabled) {
        if (!gyroEnabled || gyroSensor == null) {
            onDispose { }
        } else {
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent?) {
                    if (event == null) return
                    val dx = -event.values[2] * 18f
                    val dy = -event.values[0] * 18f
                    if (kotlin.math.abs(dx) > 0.6f || kotlin.math.abs(dy) > 0.6f) {
                        client.sendMouseMove(dx, dy, "gyro")
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            sensorManager.registerListener(listener, gyroSensor, SensorManager.SENSOR_DELAY_GAME)
            onDispose { sensorManager.unregisterListener(listener) }
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                client.sendText(spoken)
            }
        }
    }

    var newLabel by remember { mutableStateOf("") }
    var newKeys by remember { mutableStateOf("") }
    var pendingPowerAction by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Item 7: Gyro Mouse + Bangla/English Voice Typing
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (bn) "জাইরো মাউস ও ভয়েস টাইপিং" else "Gyro Mouse & Voice Typing",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (gyroSensor == null) {
                            if (bn) "এই ফোনে জাইরোস্কোপ সেন্সর নেই" else "No gyroscope sensor on this phone"
                        } else {
                            if (bn) "ফোন ঘুরিয়ে মাউস চালান (Gyro)" else "Tilt/move phone to steer mouse"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                    Switch(
                        checked = gyroEnabled,
                        enabled = gyroSensor != null,
                        onCheckedChange = { gyroEnabled = it }
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "বাংলায় বলুন…")
                            }
                            runCatching { voiceLauncher.launch(intent) }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (bn) "বাংলা ভয়েস" else "Bangla Voice")
                    }
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak English…")
                            }
                            runCatching { voiceLauncher.launch(intent) }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (bn) "ইংরেজি ভয়েস" else "English Voice")
                    }
                }
            }
        }

        // Item 7: Clipboard Sync
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (bn) "ক্লিপবোর্ড সিঙ্ক (Phone ↔ PC)" else "Clipboard Sync (Phone ↔ PC)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                            if (!clip.isNullOrEmpty()) client.sendClipboard(clip)
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (bn) "PC-তে পাঠান" else "Send to PC")
                    }
                    OutlinedButton(
                        enabled = state.lastPcClipboard.isNotBlank(),
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("PC Connector", state.lastPcClipboard))
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (bn) "PC কপি নিন" else "Copy from PC")
                    }
                }
                if (state.lastPcClipboard.isNotBlank()) {
                    Text(
                        text = state.lastPcClipboard.take(120),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Item 8: Media & Browser Remote
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (bn) "মিডিয়া ও ভলিউম (ফোনের ভলিউম বাটনেও কাজ করে)" else "Media & Volume (phone volume buttons work too)",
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
                    OutlinedButton(onClick = { client.sendVolumeDelta(-2) }, modifier = Modifier.weight(1f)) { Text("Vol -") }
                    OutlinedButton(onClick = { client.sendVolumeDelta(2) }, modifier = Modifier.weight(1f)) { Text("Vol +") }
                    OutlinedButton(onClick = { client.sendMediaAction("seek_back") }, modifier = Modifier.weight(1f)) { Text("⏪") }
                    OutlinedButton(onClick = { client.sendMediaAction("seek_forward") }, modifier = Modifier.weight(1f)) { Text("⏩") }
                    OutlinedButton(onClick = { client.sendMediaAction("fullscreen") }, modifier = Modifier.weight(1f)) { Text("⛶") }
                }
                Text(
                    text = if (bn) "অ্যাপ লঞ্চার" else "Quick App Launcher",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("youtube" to "YouTube", "netflix" to "Netflix", "vlc" to "VLC", "spotify" to "Spotify", "explorer" to "Files", "notepad" to "Notepad", "calc" to "Calc").forEach { (id, label) ->
                        OutlinedButton(onClick = { client.launchApp(id) }) { Text(label) }
                    }
                }
                Text(
                    text = if (bn) "ব্রাউজার ও অ্যাপ সুইচার" else "Browser & App Switcher",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { client.appSwitch("alt_tab") }) { Text("Alt+Tab") }
                    OutlinedButton(onClick = { client.appSwitch("task_view") }) { Text("Windows") }
                    OutlinedButton(onClick = { client.appSwitch("show_desktop") }) { Text("Desktop") }
                    OutlinedButton(onClick = { client.appSwitch("prev_tab") }) { Text("Prev Tab") }
                    OutlinedButton(onClick = { client.appSwitch("next_tab") }) { Text("Next Tab") }
                    OutlinedButton(onClick = { client.appSwitch("new_tab") }) { Text("New Tab") }
                    OutlinedButton(onClick = { client.appSwitch("close_tab") }) { Text("Close Tab") }
                    OutlinedButton(onClick = { client.appSwitch("back") }) { Text("Back") }
                    OutlinedButton(onClick = { client.appSwitch("refresh") }) { Text("Refresh") }
                }
                Text(
                    text = if (bn) "প্রেজেন্টেশন স্লাইড" else "Presentation Slides",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { client.sendSlideAction("prev") }, modifier = Modifier.weight(1f)) { Text(if (bn) "আগে" else "Prev") }
                    Button(onClick = { client.sendSlideAction("next") }, modifier = Modifier.weight(1f)) { Text(if (bn) "পরবর্তী" else "Next") }
                    OutlinedButton(onClick = { client.sendSlideAction("start") }, modifier = Modifier.weight(1f)) { Text("Start") }
                    OutlinedButton(onClick = { client.sendSlideAction("end") }, modifier = Modifier.weight(1f)) { Text("End") }
                }
            }
        }

        // Item 7: Custom Remote Shortcut Buttons
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (bn) "কাস্টম রিমোট শর্টকাট" else "Custom Remote Shortcuts",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.customShortcuts.forEachIndexed { idx, (label, keys) ->
                        OutlinedButton(onClick = { client.sendKeyCombo(keys) }) {
                            Text("$label (${keys.joinToString("+")})")
                        }
                        TextButton(onClick = { onRemoveCustomShortcut(idx) }) { Text(if (bn) "বাতিল" else "Cancel") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = newLabel,
                        onValueChange = { newLabel = it },
                        placeholder = { Text(if (bn) "নাম (যেমন Save)" else "Label") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = newKeys,
                        onValueChange = { newKeys = it },
                        placeholder = { Text("CTRL+S") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Button(
                    enabled = newLabel.isNotBlank() && newKeys.isNotBlank(),
                    onClick = {
                        val parsed = newKeys.split("+").map { it.trim().uppercase() }.filter { it.isNotEmpty() }
                        if (parsed.isNotEmpty()) {
                            onAddCustomShortcut(newLabel.trim(), parsed)
                            newLabel = ""
                            newKeys = ""
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (bn) "শর্টকাট যোগ করুন" else "Add Shortcut")
                }
            }
        }

        // Item 9: Power Controls with mandatory confirmation
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (bn) "পাওয়ার কন্ট্রোল (কনফার্মেশনসহ)" else "Power Controls (with confirmation)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { pendingPowerAction = "sleep" }, modifier = Modifier.weight(1f)) { Text(if (bn) "স্লিপ" else "Sleep") }
                    OutlinedButton(onClick = { pendingPowerAction = "logoff" }, modifier = Modifier.weight(1f)) { Text(if (bn) "লগঅফ" else "Logoff") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { pendingPowerAction = "restart" }, modifier = Modifier.weight(1f)) { Text(if (bn) "রিস্টার্ট" else "Restart") }
                    Button(
                        onClick = { pendingPowerAction = "shutdown" },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (bn) "শাটডাউন" else "Shutdown")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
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
}
