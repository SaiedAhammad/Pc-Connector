package com.pcconnector.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pcconnector.app.R
import com.pcconnector.app.core.ConnectorClient
import com.pcconnector.app.core.PhoneCameraMicStreamer
import com.pcconnector.app.core.SecurityStore
import kotlinx.coroutines.delay

@Composable
fun ToolsScreen(
    state: MainUiState,
    client: ConnectorClient,
    store: SecurityStore,
    camMicStreamer: PhoneCameraMicStreamer,
    selectedTool: String?,
    onSelectTool: (String?) -> Unit,
    onRequestMediaPermissions: (onGranted: () -> Unit) -> Unit,
    onToggleAudio: (Boolean) -> Unit,
    onMutePcChange: (Boolean) -> Unit,
    onToggleScreen: (Boolean) -> Unit,
    onEnterFullscreen: (String) -> Unit,
    onRefreshStats: () -> Unit
) {
    val bn = state.language == "bn"
    val context = LocalContext.current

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

    var cameraRunning by remember { mutableStateOf(camMicStreamer.isCameraRunning) }
    var micRunning by remember { mutableStateOf(camMicStreamer.isMicRunning) }
    var frontCamera by remember { mutableStateOf(camMicStreamer.useFrontCamera) }
    var camMicError by remember { mutableStateOf(camMicStreamer.lastError) }
    var camFrames by remember { mutableLongStateOf(0L) }
    var micChunks by remember { mutableLongStateOf(0L) }
    var camViewers by remember { mutableStateOf(0) }
    var micListeners by remember { mutableStateOf(0) }

    var gyroSteering by remember { mutableStateOf(false) }
    var audioPacketCount by remember { mutableLongStateOf(0L) }
    var audioRoute by remember { mutableStateOf(client.audioRoute) }
    var phoneMediaMuted by remember { mutableStateOf(client.isPhoneMediaVolumeZero()) }
    var localAudioError by remember { mutableStateOf(client.audioLastError) }
    var bindings by remember { mutableStateOf(store.getGamepadBindings()) }
    var showMapper by remember { mutableStateOf(false) }

    LaunchedEffect(state.phase, selectedTool, state.audioStreaming, cameraRunning, micRunning) {
        while (state.phase == ConnectionPhase.AUTHENTICATED) {
            when (selectedTool) {
                "audio" -> {
                    audioPacketCount = client.audioFramesReceived
                    audioRoute = client.audioRoute
                    phoneMediaMuted = client.isPhoneMediaVolumeZero()
                    localAudioError = client.audioLastError
                    delay(400)
                }
                "camera", "mic" -> {
                    camFrames = camMicStreamer.videoFramesSent
                    micChunks = camMicStreamer.audioChunksSent
                    camViewers = camMicStreamer.videoViewerCount
                    micListeners = camMicStreamer.audioListenerCount
                    cameraRunning = camMicStreamer.isCameraRunning
                    micRunning = camMicStreamer.isMicRunning
                    if (camMicStreamer.lastError.isNotBlank()) camMicError = camMicStreamer.lastError
                    delay(600)
                }
                "stats" -> {
                    onRefreshStats()
                    delay(2500)
                }
                else -> break
            }
        }
    }

    DisposableEffect(gyroSteering) {
        if (!gyroSteering) {
            onDispose { }
        } else {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
            val sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val tilt = (-event.values[0] / 6.0f).coerceIn(-1f, 1f)
                    client.sendGamepadState(lx = tilt.toDouble(), bindings = bindings)
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            if (sensor != null) {
                sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
            }
            onDispose {
                sm.unregisterListener(listener)
                client.sendGamepadState(bindings = bindings)
            }
        }
    }

    fun copyUrl(label: String, url: String) {
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(label, url))
            Toast.makeText(
                context,
                if (bn) "কপি হয়েছে: $url" else "Copied: $url",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (selectedTool == null) {
            // COMPACT 3x2 APP-ICON GRID (exact 6 tools: PC Sound, Camera & Mic, Mic Only, Screen, Gamepad, PC Stats)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolGridTile(
                    title = if (bn) "PC সাউন্ড" else "PC Sound",
                    subtitle = if (state.audioStreaming) (if (bn) "চালু" else "On") else (if (bn) "স্পিকার/BT" else "Speaker"),
                    icon = Icons.Default.Headphones,
                    accent = Color(0xFF0EA5E9),
                    active = state.audioStreaming,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectTool("audio") }
                )
                ToolGridTile(
                    title = if (bn) "ক্যামেরা ও মাইক" else "Cam & Mic",
                    subtitle = if (cameraRunning) (if (bn) "লাইভ" else "Live") else (if (bn) "নিজস্ব ক্যামেরা" else "Live Cam"),
                    icon = Icons.Default.Videocam,
                    accent = Color(0xFF10B981),
                    active = cameraRunning,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectTool("camera") }
                )
                ToolGridTile(
                    title = if (bn) "শুধু মাইক" else "Mic Only",
                    subtitle = if (micRunning && !cameraRunning) (if (bn) "লাইভ" else "Live") else "BT / Mic",
                    icon = Icons.Default.Mic,
                    accent = Color(0xFF8B5CF6),
                    active = micRunning && !cameraRunning,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectTool("mic") }
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolGridTile(
                    title = if (bn) "স্ক্রিন" else "Screen",
                    subtitle = if (state.screenStreaming) (if (bn) "লাইভ" else "Live") else (if (bn) "রিমোট" else "Remote"),
                    icon = Icons.Default.DesktopWindows,
                    accent = Color(0xFF3B82F6),
                    active = state.screenStreaming,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectTool("screen") }
                )
                ToolGridTile(
                    title = if (bn) "গেমপ্যাড" else "Gamepad",
                    subtitle = if (bn) "কন্ট্রোলার" else "Console",
                    icon = Icons.Default.SportsEsports,
                    accent = Color(0xFFF59E0B),
                    active = false,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        bindings = store.getGamepadBindings()
                        onSelectTool("gamepad")
                    }
                )
                ToolGridTile(
                    title = if (bn) "PC তথ্য" else "PC Stats",
                    subtitle = "CPU ${state.pcCpuPercent.toInt()}%",
                    icon = Icons.Default.Memory,
                    accent = Color(0xFFEC4899),
                    active = false,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelectTool("stats") }
                )
            }

            // Compact shortcut for the built-in zero-driver PC Screen Recorder (keeps 3x2 grid intact)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (bn) "PC স্ক্রিন রেকর্ডার (ড্রাইভার ছাড়াই)" else "PC Screen Recorder (No Drivers)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (bn) "ফ্লোটিং প্যানেল রেকর্ডের ভিতরে উঠবে না — বিরতি/চালু করে একই ভিডিও সেভ করুন"
                                else "Floating panel stays hidden from video — pause/resume and end to save",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = { client.sendRecorderCommand("start") },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFDC2626),
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (bn) "● শুরু" else "● Start", fontSize = 11.5.sp, maxLines = 1, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = { client.sendRecorderCommand("toggle_pause") },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFD97706),
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1.2f)
                        ) {
                            Text(if (bn) "❚❚/▶ বিরতি" else "❚❚/▶ Pause", fontSize = 11.5.sp, maxLines = 1, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = { client.sendRecorderCommand("end") },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF991B1B),
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (bn) "■ শেষ" else "■ End", fontSize = 11.5.sp, maxLines = 1, fontWeight = FontWeight.Bold)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = { client.sendRecorderCommand("show_panel") },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (bn) "প্যানেল" else "Panel", fontSize = 11.5.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { client.sendRecorderCommand("toggle_mic") },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (bn) "মাইক" else "Mic", fontSize = 11.5.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { client.sendRecorderCommand("toggle_cam") },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (bn) "ক্যামেরা" else "Cam", fontSize = 11.5.sp, maxLines = 1)
                        }
                    }
                }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(onClick = { onSelectTool(null) }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = when (selectedTool) {
                        "audio" -> if (bn) "ফোনে PC-এর সাউন্ড" else "PC Sound on Phone"
                        "camera" -> if (bn) "নিজস্ব ক্যামেরা ও মাইক" else "Phone Camera & Mic"
                        "mic" -> if (bn) "শুধু মাইক্রোফোন" else "Microphone Stream"
                        "screen" -> if (bn) "রিমোট ডেস্কটপ" else "Remote Desktop"
                        "gamepad" -> if (bn) "গেম কন্ট্রোলার" else "Game Controller"
                        else -> if (bn) "লাইভ PC তথ্য" else "Live PC Stats"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            when (selectedTool) {
                "audio" -> {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (state.audioStreaming)
                                MaterialTheme.colorScheme.primaryContainer
                            else
                                MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (bn) "লাইভ PC অডিও স্ট্রিম" else "Live PC Audio Stream",
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = if (bn) {
                                            "ফোন স্পিকার বা ব্লুটুথে সরাসরি ল্যাপটপের অডিও শুনুন।"
                                        } else {
                                            "Stream Windows audio live to your phone speaker or Bluetooth headset."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Switch(checked = state.audioStreaming, onCheckedChange = onToggleAudio)
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (bn) "ল্যাপটপের স্পিকার বন্ধ রাখুন (Mute PC)" else "Mute laptop speakers (Mute PC)",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = if (bn) "সাউন্ড না এলে এটি বন্ধ রেখে চেষ্টা করুন।" else "Turn off if Realtek driver silences loopback.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(checked = state.mutePcWhileStreaming, onCheckedChange = onMutePcChange)
                            }

                            val activeRouteText = when (audioRoute) {
                                "bluetooth" -> if (bn) "আউটপুট: ব্লুটুথ হেডফোন / স্পিকার (অটো)" else "Output: Bluetooth headset / speaker (auto)"
                                "wired" -> if (bn) "আউটপুট: তারযুক্ত / USB হেডফোন" else "Output: Wired / USB headset"
                                else -> if (bn) "আউটপুট: ফোনের নিজস্ব স্পিকার" else "Output: Phone built-in speaker"
                            }
                            Text(
                                text = activeRouteText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (audioRoute == "bluetooth") Color(0xFF0EA5E9) else Color(0xFF10B981),
                                fontWeight = FontWeight.SemiBold
                            )

                            if (state.audioStreaming && phoneMediaMuted) {
                                Text(
                                    text = if (bn) "ফোনের মিডিয়া ভলিউম 0 — সাউন্ড শুনতে ফোনের ভলিউম বাড়ান!" else "Phone media volume is 0 — press volume up to hear audio!",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFF59E0B),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            if (state.audioStreaming) {
                                Text(
                                    text = if (bn) "লাইভ অডিও প্যাক (48kHz লো-লেটেন্সি): $audioPacketCount" else "Live audio packets (48kHz low-latency): $audioPacketCount",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (audioPacketCount > 0) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            val shownAudioError = localAudioError.ifBlank { state.audioError }
                            if (shownAudioError.isNotBlank()) {
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = shownAudioError,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                "camera" -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = if (bn) {
                                    "ফোনের নিজস্ব ক্যামেরা সরাসরি ল্যাপটপের Zoom, Google Meet, Messenger ও Discord-এ “PC Connector Camera” হিসেবে ব্যবহার করুন (কোনো OBS লাগবে না)।"
                                } else {
                                    "Use your phone camera directly inside Zoom, Google Meet, Messenger & Discord as \"PC Connector Camera\" (no OBS needed)."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        if (cameraRunning) {
                                            camMicStreamer.stopAll()
                                            cameraRunning = false
                                            micRunning = false
                                        } else {
                                            onRequestMediaPermissions {
                                                val ok = camMicStreamer.startCamera(front = frontCamera, withMic = true)
                                                cameraRunning = ok
                                                micRunning = camMicStreamer.isMicRunning
                                                camMicError = camMicStreamer.lastError
                                                if (ok) {
                                                    client.sendNote(
                                                        "[Phone Camera & Mic Live]\n" +
                                                            "Browser Preview: ${camMicStreamer.previewPageUrl}\n" +
                                                            "OBS/VLC Video: ${camMicStreamer.videoUrl}\n" +
                                                            "Mic Audio: ${camMicStreamer.audioUrl}"
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (cameraRunning) (if (bn) "বন্ধ করুন" else "Stop") else (if (bn) "ক্যামেরা ও মাইক চালু" else "Start Cam & Mic"))
                                }

                                OutlinedButton(
                                    onClick = {
                                        frontCamera = !frontCamera
                                        if (cameraRunning) {
                                            val ok = camMicStreamer.startCamera(front = frontCamera, withMic = true)
                                            cameraRunning = ok
                                            micRunning = camMicStreamer.isMicRunning
                                            camMicError = camMicStreamer.lastError
                                        }
                                    }
                                ) {
                                    Icon(Icons.Default.Cameraswitch, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (frontCamera) (if (bn) "সামনে" else "Front") else (if (bn) "পেছনে" else "Back"))
                                }
                            }

                            if (cameraRunning) {
                                Text(
                                    text = if (bn) {
                                        "লাইভ স্ট্যাটাস: ফ্রেম $camFrames · দর্শক $camViewers · মাইক প্যাক $micChunks (${camMicStreamer.micSourceLabel})"
                                    } else {
                                        "Live: $camFrames frames · $camViewers viewers · $micChunks mic chunks (${camMicStreamer.micSourceLabel})"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (camFrames > 0) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Bold
                                )

                                StreamUrlBox(
                                    label = if (bn) "১) ব্রাউজারে লাইভ দেখার লিংক (Chrome/Edge):" else "1) Browser Live Preview URL:",
                                    url = camMicStreamer.previewPageUrl,
                                    onCopy = { copyUrl("Preview URL", camMicStreamer.previewPageUrl) }
                                )
                                StreamUrlBox(
                                    label = if (bn) "২) OBS / VLC ভিডিও লিংক:" else "2) OBS / VLC Video URL:",
                                    url = camMicStreamer.videoUrl,
                                    onCopy = { copyUrl("Video URL", camMicStreamer.videoUrl) }
                                )
                                StreamUrlBox(
                                    label = if (bn) "৩) মাইক অডিও লিংক:" else "3) Mic Audio URL:",
                                    url = camMicStreamer.audioUrl,
                                    onCopy = { copyUrl("Audio URL", camMicStreamer.audioUrl) }
                                )
                            }

                            // Crystal clear Zoom / Meet device name explanation
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF0EA5E9).copy(alpha = 0.12f))
                                    .border(1.dp, Color(0xFF0EA5E9).copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (bn) "Zoom / Meet-এ কী নামে দেখাবে?" else "Device names in Zoom / Google Meet:",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF0EA5E9)
                                )
                                Text(
                                    text = if (bn) {
                                        "• ক্যামেরা (কোনো OBS লাগবে না): ল্যাপটপের PC Connector অ্যাপে লাইভ প্রিভিউ চালু রাখুন → Zoom, Google Meet বা Messenger-এ ক্যামেরা লিস্টে নাম উঠবে \"PC Connector Camera\"।\n" +
                                            "• মাইক্রোফোন (Zoom/Meet): শুধু বাইরের কল অ্যাপে ফোনের মাইক নিতে চাইলে VB-Cable লাগবে (Windows-এর নিজস্ব নিয়মের কারণে)।\n" +
                                            "• পরীক্ষা: ল্যাপটপ অ্যাপেই সরাসরি প্রিভিউ দেখতে পারবেন, অথবা ১ নম্বর লিংক ব্রাউজারে খুলুন!"
                                    } else {
                                        "• Camera (No OBS needed): Start Phone Camera preview in PC Connector on Windows → pick \"PC Connector Camera\" in Zoom, Google Meet, or Messenger.\n" +
                                            "• Mic (Zoom/Meet): Optional VB-Cable is only required by Windows for external call apps to list a virtual microphone.\n" +
                                            "• Quick test: View live video directly inside the Windows PC Connector app or open URL #1 in Chrome/Edge!"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    lineHeight = 16.sp
                                )
                            }

                            if (camMicError.isNotBlank()) {
                                Text(camMicError, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }

                "mic" -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = if (bn) {
                                    "ব্লুটুথ হেডসেট যুক্ত থাকলে তার মাইক, নাহলে ফোনের নিজস্ব মাইক্রোফোন সরাসরি ল্যাপটপে স্ট্রিম হবে।"
                                } else {
                                    "Automatically uses Bluetooth headset mic when connected, otherwise uses the phone microphone."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = {
                                    if (micRunning) {
                                        camMicStreamer.stopMicOnly()
                                        micRunning = false
                                    } else {
                                        onRequestMediaPermissions {
                                            val ok = camMicStreamer.startMicOnly()
                                            micRunning = ok
                                            camMicError = camMicStreamer.lastError
                                            if (ok) {
                                                client.sendNote("[Phone Mic Live]\nAudio: ${camMicStreamer.audioUrl}")
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (micRunning) (if (bn) "মাইক বন্ধ করুন" else "Stop Mic") else (if (bn) "মাইক চালু করুন" else "Start Mic"))
                            }

                            if (micRunning) {
                                Text(
                                    text = if (bn) {
                                        "চালু আছে: প্যাক $micChunks · শ্রোতা $micListeners · উৎস: ${camMicStreamer.micSourceLabel}"
                                    } else {
                                        "Active: $micChunks chunks · $micListeners listeners · Source: ${camMicStreamer.micSourceLabel}"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (micChunks > 0) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Bold
                                )
                                StreamUrlBox(
                                    label = if (bn) "মাইক অডিও লিংক (Zoom/Meet-এ VB-Cable এর নাম: CABLE Output):" else "Microphone Stream URL (Zoom/Meet: CABLE Output via VB-Cable):",
                                    url = camMicStreamer.audioUrl,
                                    onCopy = { copyUrl("Mic URL", camMicStreamer.audioUrl) }
                                )
                            }
                            if (camMicError.isNotBlank()) {
                                Text(camMicError, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }

                "screen" -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (bn) "স্ক্রিন শেয়ার" else "Screen Stream",
                                    fontWeight = FontWeight.Bold
                                )
                                Button(onClick = { onToggleScreen(!state.screenStreaming) }) {
                                    Text(
                                        if (state.screenStreaming) (if (bn) "বন্ধ করুন" else "Stop")
                                        else (if (bn) "চালু করুন" else "Start")
                                    )
                                }
                            }

                            Button(
                                onClick = { onEnterFullscreen("screen") },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (bn) "ফুলস্ক্রিন রিমোট খুলুন (আড়াআড়ি)" else "Open Fullscreen Remote (Landscape)")
                            }

                            if (state.screenStreaming) {
                                val bmp = remember(state.screenFrameBytes) {
                                    state.screenFrameBytes?.let { bytes ->
                                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.Black)
                                        .pointerInput(Unit) {
                                            detectTapGestures(
                                                onTap = { offset ->
                                                    val nx = (offset.x / size.width).coerceIn(0f, 1f)
                                                    val ny = (offset.y / size.height).coerceIn(0f, 1f)
                                                    client.sendScreenTouch(nx, ny, "click")
                                                },
                                                onLongPress = { offset ->
                                                    val nx = (offset.x / size.width).coerceIn(0f, 1f)
                                                    val ny = (offset.y / size.height).coerceIn(0f, 1f)
                                                    client.sendScreenTouch(nx, ny, "right")
                                                }
                                            )
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp,
                                            contentDescription = "PC Screen",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Text(
                                            text = if (bn) "স্ক্রিন লোড হচ্ছে…" else "Waiting for PC frame…",
                                            color = Color.LightGray,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                                Text(
                                    text = if (bn) "ট্যাপ = লেফট ক্লিক · চেপে ধরুন = রাইট ক্লিক" else "Tap = Left click · Long press = Right click",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                "gamepad" -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (bn) "প্রো গেম কন্ট্রোলার" else "Pro Game Controller",
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (bn) "জাইরো" else "Gyro", style = MaterialTheme.typography.labelSmall)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Switch(checked = gyroSteering, onCheckedChange = { gyroSteering = it })
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = { onEnterFullscreen("gamepad") },
                                    modifier = Modifier.weight(1.3f)
                                ) {
                                    Text(if (bn) "ফুলস্ক্রিন কন্ট্রোলার" else "Fullscreen Pad", fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = { showMapper = true },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(if (bn) "বাটন সেট" else "Key Map", fontWeight = FontWeight.Bold)
                                }
                            }

                            // Preserve all held buttons across multi-touch presses
                            var pL2 by remember { mutableStateOf(false) }
                            var pL1 by remember { mutableStateOf(false) }
                            var pR1 by remember { mutableStateOf(false) }
                            var pR2 by remember { mutableStateOf(false) }
                            var pUp by remember { mutableStateOf(false) }
                            var pDown by remember { mutableStateOf(false) }
                            var pLeft by remember { mutableStateOf(false) }
                            var pRight by remember { mutableStateOf(false) }
                            var pA by remember { mutableStateOf(false) }
                            var pB by remember { mutableStateOf(false) }
                            var pX by remember { mutableStateOf(false) }
                            var pY by remember { mutableStateOf(false) }
                            fun pushPortrait() {
                                client.sendGamepadState(
                                    up = pUp, down = pDown, left = pLeft, right = pRight,
                                    a = pA, b = pB, x = pX, y = pY,
                                    l1 = pL1, r1 = pR1, l2 = pL2, r2 = pR2,
                                    bindings = bindings
                                )
                            }

                            // Shoulder/Trigger hold buttons (L2/R2 default to Mouse Right / Left!)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                HoldPortraitPadButton("L2", bindingShortLabel(bindings["l2"] ?: ""), Color(0xFF06B6D4), Modifier.weight(1f)) { pressed ->
                                    if (pressed) vibrateShort(context); pL2 = pressed; pushPortrait()
                                }
                                HoldPortraitPadButton("L1", bindingShortLabel(bindings["l1"] ?: ""), Color(0xFF38BDF8), Modifier.weight(1f)) { pressed ->
                                    if (pressed) vibrateShort(context); pL1 = pressed; pushPortrait()
                                }
                                HoldPortraitPadButton("R1", bindingShortLabel(bindings["r1"] ?: ""), Color(0xFF38BDF8), Modifier.weight(1f)) { pressed ->
                                    if (pressed) vibrateShort(context); pR1 = pressed; pushPortrait()
                                }
                                HoldPortraitPadButton("R2", bindingShortLabel(bindings["r2"] ?: ""), Color(0xFFF43F5E), Modifier.weight(1f)) { pressed ->
                                    if (pressed) vibrateShort(context); pR2 = pressed; pushPortrait()
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    HoldPortraitPadButton("▲", bindingShortLabel(bindings["up"] ?: ""), Color(0xFF3B82F6), Modifier.width(54.dp)) {
                                        if (it) vibrateShort(context); pUp = it; pushPortrait()
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        HoldPortraitPadButton("◀", bindingShortLabel(bindings["left"] ?: ""), Color(0xFF3B82F6), Modifier.width(54.dp)) {
                                            if (it) vibrateShort(context); pLeft = it; pushPortrait()
                                        }
                                        HoldPortraitPadButton("▼", bindingShortLabel(bindings["down"] ?: ""), Color(0xFF3B82F6), Modifier.width(54.dp)) {
                                            if (it) vibrateShort(context); pDown = it; pushPortrait()
                                        }
                                        HoldPortraitPadButton("▶", bindingShortLabel(bindings["right"] ?: ""), Color(0xFF3B82F6), Modifier.width(54.dp)) {
                                            if (it) vibrateShort(context); pRight = it; pushPortrait()
                                        }
                                    }
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        HoldPortraitPadButton("Y", bindingShortLabel(bindings["y"] ?: ""), Color(0xFFF59E0B), Modifier.width(56.dp)) {
                                            if (it) vibrateShort(context); pY = it; pushPortrait()
                                        }
                                        HoldPortraitPadButton("X", bindingShortLabel(bindings["x"] ?: ""), Color(0xFF38BDF8), Modifier.width(56.dp)) {
                                            if (it) vibrateShort(context); pX = it; pushPortrait()
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        HoldPortraitPadButton("A", bindingShortLabel(bindings["a"] ?: ""), Color(0xFF22C55E), Modifier.width(56.dp)) {
                                            if (it) vibrateShort(context); pA = it; pushPortrait()
                                        }
                                        HoldPortraitPadButton("B", bindingShortLabel(bindings["b"] ?: ""), Color(0xFFEF4444), Modifier.width(56.dp)) {
                                            if (it) vibrateShort(context); pB = it; pushPortrait()
                                        }
                                    }
                                }
                            }
                            Text(
                                text = if (bn) {
                                    "টিপস: \"বাটন সেট\" থেকে যেকোনো বাটনে কিবোর্ড কী বা মাউসের লেফট/রাইট ক্লিক বসাতে পারবেন!"
                                } else {
                                    "Tip: Tap \"Key Map\" to bind any button to a keyboard key or Mouse Left/Right click!"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                "stats" -> {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (bn) "সিস্টেম পারফরম্যান্স" else "System Performance",
                                    fontWeight = FontWeight.Bold
                                )
                                OutlinedButton(onClick = onRefreshStats) {
                                    Text(if (bn) "রিফ্রেশ" else "Refresh")
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                StatMiniBox("CPU", "${state.pcCpuPercent.toInt()}%", Modifier.weight(1f))
                                StatMiniBox("RAM", "${String.format("%.1f", state.pcRamUsedGb)}/${String.format("%.0f", state.pcRamTotalGb)}G", Modifier.weight(1f))
                                StatMiniBox("Disk Free", "${state.pcDiskFreeGb.toInt()}G", Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }

    if (showMapper) {
        GamepadMappingDialog(
            bn = bn,
            bindings = bindings,
            onSave = { updated ->
                bindings = updated
                store.saveGamepadBindings(updated)
                showMapper = false
                client.sendGamepadState(bindings = updated)
            },
            onDismiss = { showMapper = false }
        )
    }
}

@Composable
private fun ToolGridTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (active) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface
        ),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .aspectRatio(0.95f)
            .border(
                width = if (active) 2.dp else 1.dp,
                color = if (active) accent else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.height(7.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun StreamUrlBox(label: String, url: String, onCopy: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = url,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onCopy) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun StatMiniBox(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun HoldPortraitPadButton(
    label: String,
    subLabel: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onPressChange: (Boolean) -> Unit
) {
    var active by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) accent else accent.copy(alpha = 0.16f))
            .border(1.5.dp, if (active) Color.White else accent.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val id = down.id
                    down.consume()
                    active = true
                    onPressChange(true)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == id } ?: break
                        if (!ch.pressed) {
                            ch.consume()
                            break
                        }
                    }
                    active = false
                    onPressChange(false)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                color = if (active) Color.White else accent
            )
            Text(
                text = subLabel,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Suppress("DEPRECATION")
private fun vibrateShort(context: Context) {
    runCatching {
        val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createOneShot(20, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            v.vibrate(20)
        }
    }
}
