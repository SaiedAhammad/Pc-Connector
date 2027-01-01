package com.pcconnector.app.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pcconnector.app.R
import com.pcconnector.app.core.ConnectorClient
import kotlinx.coroutines.delay

@Composable
fun ToolsScreen(
    state: MainUiState,
    client: ConnectorClient,
    onToggleAudio: (Boolean) -> Unit,
    onToggleScreen: (Boolean) -> Unit,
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

    // Periodically refresh PC hardware stats while on Tools screen
    LaunchedEffect(state.phase) {
        while (state.phase == ConnectionPhase.AUTHENTICATED) {
            onRefreshStats()
            delay(3000)
        }
    }

    var gyroSteering by remember { mutableStateOf(false) }
    var steeringLx by remember { mutableStateOf(0f) }

    // Safe gyro listener for Steering mode (Item 14)
    DisposableEffect(gyroSteering) {
        if (!gyroSteering) {
            steeringLx = 0f
            onDispose { }
        } else {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
            val sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val tilt = (-event.values[0] / 6.0f).coerceIn(-1f, 1f)
                    steeringLx = tilt
                    client.sendGamepadState(lx = tilt.toDouble())
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            if (sensor != null) {
                sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
            }
            onDispose {
                sm.unregisterListener(listener)
                client.sendGamepadState()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ITEM 12: Live PC CPU / RAM / Disk Stats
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
                        text = if (bn) "PC সিস্টেম তথ্য (লাইভ)" else "Live PC Stats",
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
                    StatMiniBox("Disk", "${state.pcDiskFreeGb.toInt()}G", Modifier.weight(1f))
                }
            }
        }

        // ITEM 11: PC Sound on Phone (WASAPI Loopback)
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (state.audioStreaming)
                    MaterialTheme.colorScheme.primaryContainer
                else
                    MaterialTheme.colorScheme.surface
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (bn) "ফোনে PC-এর সাউন্ড (Item 11)" else "PC Sound on Phone (Item 11)",
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (bn) {
                            "ফোন স্পিকার বা ব্লুটুথে সরাসরি ল্যাপটপের অডিও শুনুন (ড্রাইভার লাগে না)।"
                        } else {
                            "Live Windows WASAPI loopback audio to phone speaker or Bluetooth."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Switch(checked = state.audioStreaming, onCheckedChange = onToggleAudio)
            }
        }

        // ITEM 12: Live Remote Desktop Viewer & Touch Control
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
                        text = if (bn) "রিমোট ডেস্কটপ (Item 12)" else "Remote Desktop (Item 12)",
                        fontWeight = FontWeight.Bold
                    )
                    Button(onClick = { onToggleScreen(!state.screenStreaming) }) {
                        Text(
                            if (state.screenStreaming) (if (bn) "বন্ধ করুন" else "Stop")
                            else (if (bn) "চালু করুন" else "Start")
                        )
                    }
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

        // ITEM 14: Game Controller (Keyboard/WASD instant mode + Tilt Gyro Steering + Rumble)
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
                        text = if (bn) "গেম কন্ট্রোলার (Item 14)" else "Game Controller (Item 14)",
                        fontWeight = FontWeight.Bold
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (bn) "জাইরো" else "Gyro", style = MaterialTheme.typography.labelSmall)
                        Spacer(modifier = Modifier.width(6.dp))
                        Switch(checked = gyroSteering, onCheckedChange = { gyroSteering = it })
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // D-pad (WASD)
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        PadKeyButton("▲", context) { client.sendGamepadState(up = true); vibrateShort(context) }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            PadKeyButton("◀", context) { client.sendGamepadState(left = true); vibrateShort(context) }
                            PadKeyButton("▼", context) { client.sendGamepadState(down = true); vibrateShort(context) }
                            PadKeyButton("▶", context) { client.sendGamepadState(right = true); vibrateShort(context) }
                        }
                    }
                    // Action buttons
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PadKeyButton("Y", context) { client.sendGamepadState(y = true); vibrateShort(context) }
                            PadKeyButton("X", context) { client.sendGamepadState(x = true); vibrateShort(context) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PadKeyButton("A", context) { client.sendGamepadState(a = true); vibrateShort(context) }
                            PadKeyButton("B", context) { client.sendGamepadState(b = true); vibrateShort(context) }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { client.sendGamepadState(select = true); client.sendGamepadState() }, modifier = Modifier.weight(1f)) {
                        Text("Tab")
                    }
                    OutlinedButton(onClick = { client.sendGamepadState(l1 = true); client.sendGamepadState() }, modifier = Modifier.weight(1f)) {
                        Text("Shift")
                    }
                    OutlinedButton(onClick = { client.sendGamepadState(start = true); client.sendGamepadState() }, modifier = Modifier.weight(1f)) {
                        Text("Enter")
                    }
                    OutlinedButton(onClick = { client.sendGamepadState() }, modifier = Modifier.weight(1f)) {
                        Text(if (bn) "রিলিজ" else "Reset")
                    }
                }
            }
        }

        // ITEM 15: Graphics Tablet Drawing Pad
        val strokePoints = remember { mutableStateListOf<Offset>() }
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
                        text = if (bn) "গ্রাফিক্স ট্যাবলেট প্যাড (Item 15)" else "Graphics Tablet Pad (Item 15)",
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedButton(onClick = { strokePoints.clear() }) {
                        Text(if (bn) "মুছুন" else "Clear")
                    }
                }
                val padColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                val lineColor = MaterialTheme.colorScheme.primary
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(padColor)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { pos ->
                                    strokePoints.add(pos)
                                    client.sendTabletPointer(
                                        (pos.x / size.width).coerceIn(0f, 1f),
                                        (pos.y / size.height).coerceIn(0f, 1f),
                                        "down"
                                    )
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val pos = change.position
                                    strokePoints.add(pos)
                                    client.sendTabletPointer(
                                        (pos.x / size.width).coerceIn(0f, 1f),
                                        (pos.y / size.height).coerceIn(0f, 1f),
                                        "move"
                                    )
                                },
                                onDragEnd = {
                                    client.sendTabletPointer(0.5f, 0.5f, "up")
                                },
                                onDragCancel = {
                                    client.sendTabletPointer(0.5f, 0.5f, "up")
                                }
                            )
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        for (i in 1 until strokePoints.size) {
                            val a = strokePoints[i - 1]
                            val b = strokePoints[i]
                            if ((b - a).getDistance() < 80f) {
                                drawLine(lineColor, a, b, strokeWidth = 5f, cap = StrokeCap.Round)
                            }
                        }
                    }
                    if (strokePoints.isEmpty()) {
                        Text(
                            text = if (bn) "আঙুল বা স্টাইলাস দিয়ে আঁকুন — সরাসরি PC-তে আঁকা হবে" else "Draw here — mirrors directly onto Paint/Krita/Photoshop on PC",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(12.dp)
                        )
                    }
                }
            }
        }

        // ITEM 13 & 15 Honest Virtual Driver Info
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (bn) "ওয়েবক্যাম, মাইক ও ভার্চুয়াল ডিসপ্লে (Windows 10/11)" else "Webcam, Mic & Virtual Displays (Windows 10/11)",
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (bn) {
                        "Windows অ্যাপের ‘অডিও ও টুলস’ ট্যাবে OBS Virtual Camera, VB-Cable, ViGEmBus ও Virtual-Display-Driver (সর্বোচ্চ ৪টি ডিসপ্লে) ডাউনলোডের ফ্রি লিংক দেওয়া আছে।"
                    } else {
                        "Open the ‘Audio & Tools’ tab inside the Windows app for free links to OBS Virtual Camera, VB-Cable, ViGEmBus, and Virtual-Display-Driver (up to 4 virtual displays)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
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
private fun PadKeyButton(label: String, context: Context, onPress: () -> Unit) {
    Box(
        modifier = Modifier
            .width(50.dp)
            .height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
            .clickable { onPress() },
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Suppress("DEPRECATION")
private fun vibrateShort(context: Context) {
    runCatching {
        val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            v.vibrate(25)
        }
    }
}
