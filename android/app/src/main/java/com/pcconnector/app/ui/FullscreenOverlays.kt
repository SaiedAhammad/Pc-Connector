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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pcconnector.app.core.ConnectorClient
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
fun FullscreenRemoteOverlay(
    state: MainUiState,
    client: ConnectorClient,
    onStopStream: () -> Unit,
    onExit: () -> Unit
) {
    val bn = state.language == "bn"
    var menuOpen by remember { mutableStateOf(false) }

    val pulseTransition = rememberInfiniteTransition(label = "blueArrowPulse")
    val handleAlpha by pulseTransition.animateFloat(
        initialValue = 0.28f,
        targetValue = 0.58f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Reverse),
        label = "handleAlpha"
    )

    val bmp = remember(state.screenFrameBytes) {
        state.screenFrameBytes?.let { bytes ->
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Edge-to-edge interactive PC screen
        Box(
            modifier = Modifier
                .fillMaxSize()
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
                    text = if (bn) "PC স্ক্রিন লোড হচ্ছে…" else "Waiting for PC screen…",
                    color = Color(0xFF94A3B8),
                    fontSize = 15.sp
                )
            }
        }

        // Subtle translucent glowing blue arrow handle on the right edge
        Row(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(visible = menuOpen) {
                Row(
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xD90B1A33))
                        .border(1.dp, Color(0xFF38BDF8).copy(alpha = 0.6f), RoundedCornerShape(18.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { client.sendMouseButton("right", "click") },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFE0F2FE))
                    ) {
                        Text(if (bn) "রাইট ক্লিক" else "Right Click", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            onStopStream()
                            menuOpen = false
                            onExit()
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFCA5A5))
                    ) {
                        Text(if (bn) "বন্ধ করুন" else "Stop", fontSize = 12.sp)
                    }
                    Button(
                        onClick = onExit,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0EA5E9))
                    ) {
                        Text(if (bn) "বের হন" else "Exit", fontSize = 12.sp, color = Color.White)
                    }
                }
            }

            Box(
                modifier = Modifier
                    .size(width = 34.dp, height = 68.dp)
                    .alpha(if (menuOpen) 0.9f else handleAlpha)
                    .clip(RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp, topEnd = 8.dp, bottomEnd = 8.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF0EA5E9), Color(0xFF2563EB))
                        )
                    )
                    .border(
                        1.dp,
                        Color(0xFFBAE6FD).copy(alpha = 0.8f),
                        RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp, topEnd = 8.dp, bottomEnd = 8.dp)
                    )
                    .clickable { menuOpen = !menuOpen },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (menuOpen) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "Controls",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
fun FullscreenGamepadOverlay(
    state: MainUiState,
    client: ConnectorClient,
    onExit: () -> Unit
) {
    val bn = state.language == "bn"
    val context = LocalContext.current

    var lx by remember { mutableFloatStateOf(0f) }
    var ly by remember { mutableFloatStateOf(0f) }
    var btnA by remember { mutableStateOf(false) }
    var btnB by remember { mutableStateOf(false) }
    var btnX by remember { mutableStateOf(false) }
    var btnY by remember { mutableStateOf(false) }
    var btnL1 by remember { mutableStateOf(false) }
    var btnR1 by remember { mutableStateOf(false) }
    var btnUp by remember { mutableStateOf(false) }
    var btnDown by remember { mutableStateOf(false) }
    var btnLeft by remember { mutableStateOf(false) }
    var btnRight by remember { mutableStateOf(false) }
    var gyroEnabled by remember { mutableStateOf(false) }

    fun pushState() {
        client.sendGamepadState(
            lx = lx.toDouble(),
            ly = ly.toDouble(),
            up = btnUp,
            down = btnDown,
            left = btnLeft,
            right = btnRight,
            a = btnA,
            b = btnB,
            x = btnX,
            y = btnY,
            l1 = btnL1,
            r1 = btnR1
        )
    }

    DisposableEffect(gyroEnabled) {
        if (!gyroEnabled) {
            onDispose { }
        } else {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
            val sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val tilt = (event.values[1] / 6.0f).coerceIn(-1f, 1f)
                    lx = tilt
                    pushState()
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            if (sensor != null) {
                sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
            }
            onDispose {
                sm.unregisterListener(listener)
                lx = 0f
                pushState()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { client.sendGamepadState() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF061124), Color(0xFF0B1F3A), Color(0xFF061124))
                )
            )
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        // Subtle blue exit arrow button at top-center
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left shoulder L1 / Shift
            HoldPadButton(
                label = "L1 · Shift",
                width = 112.dp,
                height = 40.dp,
                active = btnL1,
                accentColor = Color(0xFF38BDF8),
                onPressChange = { pressed ->
                    btnL1 = pressed
                    if (pressed) vibrateGamepad(context)
                    pushState()
                }
            )

            // Center utility strip: Select / Gyro / Start / Exit
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SmallConsolePill(
                    label = "SELECT",
                    active = false,
                    onClick = {
                        vibrateGamepad(context)
                        client.sendGamepadState(select = true)
                        pushState()
                    }
                )
                SmallConsolePill(
                    label = if (gyroEnabled) (if (bn) "জাইরো চালু" else "GYRO ON") else (if (bn) "জাইরো" else "GYRO"),
                    active = gyroEnabled,
                    onClick = { gyroEnabled = !gyroEnabled }
                )
                SmallConsolePill(
                    label = "START",
                    active = false,
                    onClick = {
                        vibrateGamepad(context)
                        client.sendGamepadState(start = true)
                        pushState()
                    }
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0x660EA5E9))
                        .border(1.dp, Color(0xFF7DD3FC).copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                        .clickable { onExit() }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (bn) "← বের হন" else "← Exit",
                        color = Color(0xFFE0F2FE),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Right shoulder R1 / Ctrl
            HoldPadButton(
                label = "R1 · Ctrl",
                width = 112.dp,
                height = 40.dp,
                active = btnR1,
                accentColor = Color(0xFF38BDF8),
                onPressChange = { pressed ->
                    btnR1 = pressed
                    if (pressed) vibrateGamepad(context)
                    pushState()
                }
            )
        }

        // Main left & right controls
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 50.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // LEFT: Analog Virtual Thumbstick + compact D-Pad
            Row(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VirtualJoystick(
                    onMove = { nx, ny ->
                        lx = nx
                        ly = ny
                        pushState()
                    },
                    onRelease = {
                        lx = 0f
                        ly = 0f
                        pushState()
                    }
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HoldPadButton("▲", 46.dp, 42.dp, btnUp, Color(0xFF60A5FA)) {
                        btnUp = it; if (it) vibrateGamepad(context); pushState()
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        HoldPadButton("◀", 46.dp, 42.dp, btnLeft, Color(0xFF60A5FA)) {
                            btnLeft = it; if (it) vibrateGamepad(context); pushState()
                        }
                        Spacer(modifier = Modifier.width(46.dp))
                        HoldPadButton("▶", 46.dp, 42.dp, btnRight, Color(0xFF60A5FA)) {
                            btnRight = it; if (it) vibrateGamepad(context); pushState()
                        }
                    }
                    HoldPadButton("▼", 46.dp, 42.dp, btnDown, Color(0xFF60A5FA)) {
                        btnDown = it; if (it) vibrateGamepad(context); pushState()
                    }
                }
            }

            // RIGHT: Classic Diamond ABXY Console Buttons
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HoldCircleButton("Y", Color(0xFFF59E0B), btnY) {
                    btnY = it; if (it) vibrateGamepad(context); pushState()
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(56.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HoldCircleButton("X", Color(0xFF38BDF8), btnX) {
                        btnX = it; if (it) vibrateGamepad(context); pushState()
                    }
                    HoldCircleButton("B", Color(0xFFEF4444), btnB) {
                        btnB = it; if (it) vibrateGamepad(context); pushState()
                    }
                }
                HoldCircleButton("A", Color(0xFF22C55E), btnA) {
                    btnA = it; if (it) vibrateGamepad(context); pushState()
                }
            }
        }
    }
}

@Composable
private fun VirtualJoystick(
    onMove: (Float, Float) -> Unit,
    onRelease: () -> Unit
) {
    var knobOffset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .size(168.dp)
            .clip(CircleShape)
            .background(Color(0x330EA5E9))
            .border(2.dp, Color(0xFF38BDF8).copy(alpha = 0.55f), CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val maxRadius = size.width * 0.34f

                    fun update(pos: Offset) {
                        val dx = pos.x - center.x
                        val dy = pos.y - center.y
                        val dist = hypot(dx, dy)
                        val clamped = if (dist > maxRadius && dist > 0f) {
                            Offset(dx / dist * maxRadius, dy / dist * maxRadius)
                        } else {
                            Offset(dx, dy)
                        }
                        knobOffset = clamped
                        onMove((clamped.x / maxRadius).coerceIn(-1f, 1f), (clamped.y / maxRadius).coerceIn(-1f, 1f))
                    }

                    update(down.position)
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.pressed }
                        if (change != null) {
                            change.consume()
                            update(change.position)
                        }
                    } while (event.changes.any { it.pressed })

                    knobOffset = Offset.Zero
                    onRelease()
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                color = Color(0xFF38BDF8).copy(alpha = 0.16f),
                radius = size.minDimension * 0.28f
            )
        }
        Box(
            modifier = Modifier
                .offset { IntOffset(knobOffset.x.roundToInt(), knobOffset.y.roundToInt()) }
                .size(66.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(Color(0xFF38BDF8), Color(0xFF1D4ED8))
                    )
                )
                .border(2.dp, Color(0xFFE0F2FE).copy(alpha = 0.85f), CircleShape)
        )
    }
}

@Composable
private fun HoldCircleButton(
    label: String,
    color: Color,
    active: Boolean,
    onPressChange: (Boolean) -> Unit
) {
    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(if (active) color else color.copy(alpha = 0.24f))
            .border(2.dp, color, CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    onPressChange(true)
                    do {
                        val event = awaitPointerEvent()
                    } while (event.changes.any { it.pressed })
                    onPressChange(false)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (active) Color.White else color
        )
    }
}

@Composable
private fun HoldPadButton(
    label: String,
    width: androidx.compose.ui.unit.Dp,
    height: androidx.compose.ui.unit.Dp,
    active: Boolean,
    accentColor: Color,
    onPressChange: (Boolean) -> Unit
) {
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) accentColor else accentColor.copy(alpha = 0.18f))
            .border(1.5.dp, accentColor.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    onPressChange(true)
                    do {
                        val event = awaitPointerEvent()
                    } while (event.changes.any { it.pressed })
                    onPressChange(false)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = if (active) Color.White else Color(0xFFE0F2FE)
        )
    }
}

@Composable
private fun SmallConsolePill(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) Color(0xFF0EA5E9) else Color(0x28FFFFFF))
            .border(1.dp, if (active) Color(0xFFBAE6FD) else Color(0x44FFFFFF), RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
    }
}

@Suppress("DEPRECATION")
private fun vibrateGamepad(context: Context) {
    runCatching {
        val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createOneShot(22, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            v.vibrate(22)
        }
    }
}
