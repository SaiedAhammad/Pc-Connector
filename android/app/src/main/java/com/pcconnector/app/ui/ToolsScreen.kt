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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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

    LaunchedEffect(state.phase) {
        while (state.phase == ConnectionPhase.AUTHENTICATED) {
            onRefreshStats()
            delay(3000)
        }
    }

    var gyroSteering by remember { mutableStateOf(false) }

    DisposableEffect(gyroSteering) {
        if (!gyroSteering) {
            onDispose { }
        } else {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
            val sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val tilt = (-event.values[0] / 6.0f).coerceIn(-1f, 1f)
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
        // Live PC CPU / RAM / Disk Stats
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

        // ITEM 11: PC Sound on Phone (WASAPI Loopback + Auto Mute PC + Bluetooth routing)
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (state.audioStreaming)
                    MaterialTheme.colorScheme.primaryContainer
                else
                    MaterialTheme.colorScheme.surface
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (bn) "ফোনে PC-এর সাউন্ড" else "PC Sound on Phone",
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

                // Auto-mute laptop speaker toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (bn) "ল্যাপটপের স্পিকার বন্ধ রাখুন (Mute PC)" else "Mute laptop speakers while streaming",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = state.mutePcWhileStreaming, onCheckedChange = onMutePcChange)
                }

                if (state.bluetoothAudioActive) {
                    Text(
                        text = if (bn) "ব্লুটুথ হেডফোন/স্পিকার যুক্ত — সাউন্ড সরাসরি সেখানে যাচ্ছে" else "Bluetooth audio connected — routing automatically",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF0EA5E9),
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (state.audioError.isNotBlank()) {
                    Text(
                        text = state.audioError,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        // ITEM 12: Live Remote Desktop Viewer & Fullscreen Landscape Mode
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
                        text = if (bn) "রিমোট ডেস্কটপ" else "Remote Desktop",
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

        // ITEM 14: Game Controller (Compact + Fullscreen Landscape Console Controller)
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
                        text = if (bn) "গেম কন্ট্রোলার" else "Game Controller",
                        fontWeight = FontWeight.Bold
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (bn) "জাইরো" else "Gyro", style = MaterialTheme.typography.labelSmall)
                        Spacer(modifier = Modifier.width(6.dp))
                        Switch(checked = gyroSteering, onCheckedChange = { gyroSteering = it })
                    }
                }

                Button(
                    onClick = { onEnterFullscreen("gamepad") },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (bn) "ফুলস্ক্রিন কন্ট্রোলার খুলুন (আড়াআড়ি)" else "Open Fullscreen Controller (Landscape)")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        PadKeyButton("▲") { client.sendGamepadState(up = true); vibrateShort(context) }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            PadKeyButton("◀") { client.sendGamepadState(left = true); vibrateShort(context) }
                            PadKeyButton("▼") { client.sendGamepadState(down = true); vibrateShort(context) }
                            PadKeyButton("▶") { client.sendGamepadState(right = true); vibrateShort(context) }
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PadKeyButton("Y") { client.sendGamepadState(y = true); vibrateShort(context) }
                            PadKeyButton("X") { client.sendGamepadState(x = true); vibrateShort(context) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PadKeyButton("A") { client.sendGamepadState(a = true); vibrateShort(context) }
                            PadKeyButton("B") { client.sendGamepadState(b = true); vibrateShort(context) }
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

        // Pointer note: Graphics Tablet moved to Mouse tab for larger drawing area
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (bn) "গ্রাফিক্স ট্যাবলেট এখন বড় সাইজে ‘মাউস’ ট্যাবে!" else "Graphics Tablet moved to the ‘Mouse’ tab",
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (bn) {
                        "নিচের ‘মাউস’ ট্যাবে গিয়ে উপরের ‘গ্রাফিক্স ট্যাব’ সুইচে চাপ দিলেই বড় ক্যানভাসে আঁকতে পারবেন। আর মূল ফিচারগুলো ব্যবহার করতে আলাদা কোনো ড্রাইভার ইনস্টল করতে হয় না।"
                    } else {
                        "Open the ‘Mouse’ tab and switch to ‘Graphics Tablet’ for the large drawing canvas. Core features work without installing any extra Windows drivers."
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
private fun PadKeyButton(label: String, onPress: () -> Unit) {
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
