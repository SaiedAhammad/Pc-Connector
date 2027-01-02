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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pcconnector.app.core.ConnectorClient
import com.pcconnector.app.core.SecurityStore
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

fun bindingShortLabel(code: String): String = when (code.uppercase()) {
    "MOUSE_LEFT" -> "L-CLK"
    "MOUSE_RIGHT" -> "R-CLK"
    "MOUSE_MIDDLE" -> "M-CLK"
    "BACKSPACE" -> "BKSP"
    "DELETE" -> "DEL"
    "ARROW_UP" -> "UP"
    "ARROW_DOWN" -> "DOWN"
    "ARROW_LEFT" -> "LEFT"
    "ARROW_RIGHT" -> "RIGHT"
    "NONE" -> "—"
    else -> code.uppercase()
}

private val KEY_PICKER_OPTIONS: List<Pair<String, String>> = listOf(
    "MOUSE_LEFT" to "মাউস লেফট (Fire)",
    "MOUSE_RIGHT" to "মাউস রাইট (Aim)",
    "MOUSE_MIDDLE" to "মাউস মিডল",
    "SPACE" to "SPACE",
    "SHIFT" to "SHIFT",
    "CTRL" to "CTRL",
    "ALT" to "ALT",
    "ENTER" to "ENTER",
    "ESC" to "ESC",
    "TAB" to "TAB",
    "W" to "W", "A" to "A", "S" to "S", "D" to "D",
    "Q" to "Q", "E" to "E", "R" to "R", "F" to "F", "G" to "G",
    "C" to "C", "V" to "V", "X" to "X", "Z" to "Z", "B" to "B",
    "I" to "I", "M" to "M", "N" to "N", "T" to "T", "Y" to "Y",
    "1" to "1", "2" to "2", "3" to "3", "4" to "4", "5" to "5",
    "UP" to "Arrow ▲", "DOWN" to "Arrow ▼", "LEFT" to "Arrow ◀", "RIGHT" to "Arrow ▶",
    "F1" to "F1", "F2" to "F2", "F3" to "F3", "F4" to "F4", "F5" to "F5",
    "NONE" to "খালি (None)"
)

private val BUTTON_SLOT_LABELS: List<Pair<String, Pair<String, String>>> = listOf(
    "r2" to ("R2 ট্রিগার (Fire)" to "R2 Trigger"),
    "l2" to ("L2 ট্রিগার (Aim)" to "L2 Trigger"),
    "r1" to ("R1 বাটন" to "R1 Shoulder"),
    "l1" to ("L1 বাটন" to "L1 Shoulder"),
    "a" to ("A বাটন" to "Button A"),
    "b" to ("B বাটন" to "Button B"),
    "x" to ("X বাটন" to "Button X"),
    "y" to ("Y বাটন" to "Button Y"),
    "up" to ("D-Pad ▲" to "D-Pad Up"),
    "down" to ("D-Pad ▼" to "D-Pad Down"),
    "left" to ("D-Pad ◀" to "D-Pad Left"),
    "right" to ("D-Pad ▶" to "D-Pad Right"),
    "start" to ("START" to "START"),
    "select" to ("SELECT" to "SELECT"),
    "stick_up" to ("জয়স্টিক ▲" to "Stick Up"),
    "stick_down" to ("জয়স্টিক ▼" to "Stick Down"),
    "stick_left" to ("জয়স্টিক ◀" to "Stick Left"),
    "stick_right" to ("জয়স্টিক ▶" to "Stick Right")
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GamepadMappingDialog(
    bn: Boolean,
    bindings: Map<String, String>,
    onSave: (Map<String, String>) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(bindings) { mutableStateOf(bindings.toMutableMap()) }
    var editingSlot by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (bn) "বাটন কাস্টমাইজ করুন" else "Customize Gamepad Buttons",
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.SansSerif
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (bn) {
                        "যেকোনো বাটনে চাপ দিয়ে কিবোর্ডের কী অথবা মাউসের লেফট/রাইট ক্লিক সিলেক্ট করুন:"
                    } else {
                        "Tap any button below to assign a keyboard key or mouse Left/Right click:"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Quick presets
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { draft = SecurityStore.FPS_GAMEPAD_BINDINGS.toMutableMap() },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text(if (bn) "FPS শ্যুটার" else "FPS", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    OutlinedButton(
                        onClick = { draft = SecurityStore.RACING_GAMEPAD_BINDINGS.toMutableMap() },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text(if (bn) "রেসিং" else "Racing", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    OutlinedButton(
                        onClick = { draft = SecurityStore.DEFAULT_GAMEPAD_BINDINGS.toMutableMap() },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text(if (bn) "ডিফল্ট" else "Default", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                }

                HorizontalDivider()

                BUTTON_SLOT_LABELS.forEach { (slot, names) ->
                    val current = draft[slot] ?: SecurityStore.DEFAULT_GAMEPAD_BINDINGS[slot] ?: "NONE"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                            .clickable { editingSlot = if (editingSlot == slot) null else slot }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (bn) names.first else names.second,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (current.startsWith("MOUSE_")) Color(0xFF0EA5E9)
                                    else MaterialTheme.colorScheme.primary
                                )
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = bindingShortLabel(current),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = FontFamily.Monospace,
                                color = Color.White
                            )
                        }
                    }

                    if (editingSlot == slot) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        ) {
                            KEY_PICKER_OPTIONS.forEach { (code, label) ->
                                val selected = current.equals(code, ignoreCase = true)
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            when {
                                                selected -> Color(0xFF0EA5E9)
                                                code.startsWith("MOUSE_") -> Color(0xFF0EA5E9).copy(alpha = 0.16f)
                                                else -> MaterialTheme.colorScheme.surface
                                            }
                                        )
                                        .border(
                                            1.dp,
                                            if (selected) Color(0xFF7DD3FC) else MaterialTheme.colorScheme.outlineVariant,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable {
                                            val updated = draft.toMutableMap()
                                            updated[slot] = code
                                            draft = updated
                                            editingSlot = null
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = if (code.startsWith("MOUSE_") || code == "NONE") label else code,
                                        fontSize = 11.sp,
                                        fontWeight = if (selected || code.startsWith("MOUSE_")) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(draft.toMap()) }) {
                Text(if (bn) "সেভ করুন" else "Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (bn) "বাতিল" else "Cancel")
            }
        }
    )
}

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
                    .background(Brush.verticalGradient(listOf(Color(0xFF0EA5E9), Color(0xFF2563EB))))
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
    store: SecurityStore,
    onExit: () -> Unit
) {
    val bn = state.language == "bn"
    val context = LocalContext.current

    var bindings by remember { mutableStateOf(store.getGamepadBindings()) }
    var showMapper by remember { mutableStateOf(false) }

    var lx by remember { mutableFloatStateOf(0f) }
    var ly by remember { mutableFloatStateOf(0f) }
    var rx by remember { mutableFloatStateOf(0f) }
    var ry by remember { mutableFloatStateOf(0f) }
    var btnA by remember { mutableStateOf(false) }
    var btnB by remember { mutableStateOf(false) }
    var btnX by remember { mutableStateOf(false) }
    var btnY by remember { mutableStateOf(false) }
    var btnL1 by remember { mutableStateOf(false) }
    var btnR1 by remember { mutableStateOf(false) }
    var btnL2 by remember { mutableStateOf(false) }
    var btnR2 by remember { mutableStateOf(false) }
    var btnStart by remember { mutableStateOf(false) }
    var btnSelect by remember { mutableStateOf(false) }
    var btnUp by remember { mutableStateOf(false) }
    var btnDown by remember { mutableStateOf(false) }
    var btnLeft by remember { mutableStateOf(false) }
    var btnRight by remember { mutableStateOf(false) }
    var gyroEnabled by remember { mutableStateOf(false) }

    // Smooth ~60Hz camera look loop driven by the Right Analog Stick (works like a real dual-stick gamepad!)
    LaunchedEffect(Unit) {
        while (true) {
            val ax = rx
            val ay = ry
            if (hypot(ax, ay) > 0.14f) {
                val speed = 15.0f * state.pointerSensitivity.coerceIn(0.6f, 3.0f)
                val dx = ax * kotlin.math.abs(ax) * speed
                val dy = ay * kotlin.math.abs(ay) * speed
                client.sendMouseMove(dx, dy, "joystick")
            }
            delay(16L)
        }
    }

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
            r1 = btnR1,
            l2 = btnL2,
            r2 = btnR2,
            start = btnStart,
            select = btnSelect,
            bindings = bindings
        )
    }

    fun badge(slot: String): String = bindingShortLabel(bindings[slot] ?: "")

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
        onDispose { client.sendGamepadState(bindings = bindings) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF0E2342), Color(0xFF071120), Color(0xFF040812)),
                    radius = 1200f
                )
            )
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        // Subtle carbon grid backdrop glow
        Canvas(modifier = Modifier.fillMaxSize()) {
            val step = 34.dp.toPx()
            val c = Color(0xFF38BDF8).copy(alpha = 0.045f)
            var x = 0f
            while (x < size.width) {
                var y = 0f
                while (y < size.height) {
                    drawCircle(c, radius = 1.4.dp.toPx(), center = Offset(x, y))
                    y += step
                }
                x += step
            }
        }

        // Top shoulder & trigger strip (L2 / L1 | SELECT · GYRO · KEYMAP · START · EXIT | R1 / R2)
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShoulderTriggerButton(
                    title = "L2",
                    sub = badge("l2"),
                    width = 90.dp,
                    height = 44.dp,
                    active = btnL2,
                    accent = Color(0xFF06B6D4)
                ) { btnL2 = it; if (it) vibrateGamepad(context); pushState() }
                ShoulderTriggerButton(
                    title = "L1",
                    sub = badge("l1"),
                    width = 82.dp,
                    height = 44.dp,
                    active = btnL1,
                    accent = Color(0xFF38BDF8)
                ) { btnL1 = it; if (it) vibrateGamepad(context); pushState() }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HoldPillButton("SELECT", badge("select"), btnSelect) {
                    btnSelect = it; if (it) vibrateGamepad(context); pushState()
                }
                ToggleConsoleChip(
                    label = if (gyroEnabled) (if (bn) "জাইরো ON" else "GYRO ON") else (if (bn) "জাইরো" else "GYRO"),
                    active = gyroEnabled,
                    onClick = { gyroEnabled = !gyroEnabled }
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF1E3A5F))
                        .border(1.dp, Color(0xFF38BDF8).copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                        .clickable { showMapper = true }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Default.Tune, contentDescription = null, tint = Color(0xFF7DD3FC), modifier = Modifier.size(14.dp))
                        Text(
                            text = if (bn) "কী" else "Keys",
                            color = Color(0xFFE0F2FE),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.6.sp
                        )
                    }
                }
                HoldPillButton("START", badge("start"), btnStart) {
                    btnStart = it; if (it) vibrateGamepad(context); pushState()
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF0EA5E9).copy(alpha = 0.25f))
                        .border(1.dp, Color(0xFF7DD3FC).copy(alpha = 0.8f), RoundedCornerShape(14.dp))
                        .clickable { onExit() }
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (bn) "← বের" else "← Exit",
                        color = Color(0xFFE0F2FE),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShoulderTriggerButton(
                    title = "R1",
                    sub = badge("r1"),
                    width = 82.dp,
                    height = 44.dp,
                    active = btnR1,
                    accent = Color(0xFF38BDF8)
                ) { btnR1 = it; if (it) vibrateGamepad(context); pushState() }
                ShoulderTriggerButton(
                    title = "R2",
                    sub = badge("r2"),
                    width = 90.dp,
                    height = 44.dp,
                    active = btnR2,
                    accent = Color(0xFFF43F5E)
                ) { btnR2 = it; if (it) vibrateGamepad(context); pushState() }
            }
        }

        // Main left & right ergonomic deck
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 56.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // LEFT DECK: Glowing Pro Analog Stick + Tactile D-Pad
            Row(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProAnalogJoystick(
                    topLabel = badge("stick_up"),
                    bottomLabel = badge("stick_down"),
                    leftLabel = badge("stick_left"),
                    rightLabel = badge("stick_right"),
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

                // Sleek recessed D-Pad cluster
                Box(
                    modifier = Modifier
                        .size(146.dp)
                        .clip(CircleShape)
                        .background(Color(0x660B172A))
                        .border(1.5.dp, Color(0xFF38BDF8).copy(alpha = 0.25f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        DpadButton("▲", badge("up"), 44.dp, 42.dp, btnUp) {
                            btnUp = it; if (it) vibrateGamepad(context); pushState()
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                            DpadButton("◀", badge("left"), 42.dp, 44.dp, btnLeft) {
                                btnLeft = it; if (it) vibrateGamepad(context); pushState()
                            }
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF0A1424))
                                    .border(1.dp, Color(0x3338BDF8), CircleShape)
                            )
                            DpadButton("▶", badge("right"), 42.dp, 44.dp, btnRight) {
                                btnRight = it; if (it) vibrateGamepad(context); pushState()
                            }
                        }
                        DpadButton("▼", badge("down"), 44.dp, 42.dp, btnDown) {
                            btnDown = it; if (it) vibrateGamepad(context); pushState()
                        }
                    }
                }
            }

            // RIGHT DECK: Right Camera/Look Analog Stick + Beveled Diamond ABXY Console Cluster
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProAnalogJoystick(
                    topLabel = "▲",
                    bottomLabel = "▼",
                    leftLabel = "◀",
                    rightLabel = "▶",
                    sizeDp = 128.dp,
                    onMove = { nx, ny ->
                        rx = nx
                        ry = ny
                    },
                    onRelease = {
                        rx = 0f
                        ry = 0f
                    }
                )

                Box(
                    modifier = Modifier
                        .size(204.dp)
                        .clip(CircleShape)
                        .background(Color(0x550B172A))
                        .border(1.5.dp, Color(0xFF38BDF8).copy(alpha = 0.22f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ConsoleFaceButton("Y", badge("y"), Color(0xFFF59E0B), btnY) {
                            btnY = it; if (it) vibrateGamepad(context); pushState()
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(48.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ConsoleFaceButton("X", badge("x"), Color(0xFF38BDF8), btnX) {
                                btnX = it; if (it) vibrateGamepad(context); pushState()
                            }
                            ConsoleFaceButton("B", badge("b"), Color(0xFFEF4444), btnB) {
                                btnB = it; if (it) vibrateGamepad(context); pushState()
                            }
                        }
                        ConsoleFaceButton("A", badge("a"), Color(0xFF22C55E), btnA) {
                            btnA = it; if (it) vibrateGamepad(context); pushState()
                        }
                    }
                }
            }
        }
    }

    if (showMapper) {
        GamepadMappingDialog(
            bn = bn,
            bindings = bindings,
            onSave = { updated ->
                bindings = updated
                store.saveGamepadBindings(updated)
                showMapper = false
                pushState()
            },
            onDismiss = { showMapper = false }
        )
    }
}

@Composable
fun ProAnalogJoystick(
    topLabel: String,
    bottomLabel: String,
    leftLabel: String,
    rightLabel: String,
    sizeDp: Dp = 178.dp,
    onMove: (Float, Float) -> Unit,
    onRelease: () -> Unit
) {
    var knobOffset by remember { mutableStateOf(Offset.Zero) }
    var active by remember { mutableStateOf(false) }

    val glowColor = if (active) Color(0xFF38BDF8) else Color(0xFF0EA5E9)

    Box(
        modifier = Modifier
            .size(sizeDp)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    listOf(Color(0xFF0D1D36), Color(0xFF050B16))
                )
            )
            .border(
                width = if (active) 2.5.dp else 2.dp,
                brush = Brush.sweepGradient(
                    listOf(
                        glowColor.copy(alpha = 0.8f),
                        Color(0xFF1E3A8A).copy(alpha = 0.5f),
                        glowColor.copy(alpha = 0.8f),
                        Color(0xFF1E3A8A).copy(alpha = 0.5f),
                        glowColor.copy(alpha = 0.8f)
                    )
                ),
                shape = CircleShape
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val pointerId = down.id
                    active = true
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val maxRadius = size.width * 0.32f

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
                        onMove(
                            (clamped.x / maxRadius).coerceIn(-1f, 1f),
                            (clamped.y / maxRadius).coerceIn(-1f, 1f)
                        )
                    }

                    down.consume()
                    update(down.position)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        change.consume()
                        update(change.position)
                    }

                    active = false
                    knobOffset = Offset.Zero
                    onRelease()
                }
            },
        contentAlignment = Alignment.Center
    ) {
        // Outer recessed ring + 8-way compass tick marks
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            drawCircle(
                color = glowColor.copy(alpha = if (active) 0.25f else 0.12f),
                radius = r * 0.72f,
                style = Stroke(width = 2.dp.toPx())
            )
            drawCircle(
                color = glowColor.copy(alpha = 0.08f),
                radius = r * 0.48f
            )
            for (i in 0 until 8) {
                val angle = i * (PI / 4.0)
                val inner = r * 0.76f
                val outer = r * 0.86f
                drawLine(
                    color = glowColor.copy(alpha = if (i % 2 == 0) 0.7f else 0.3f),
                    start = Offset(
                        center.x + (cos(angle) * inner).toFloat(),
                        center.y + (sin(angle) * inner).toFloat()
                    ),
                    end = Offset(
                        center.x + (cos(angle) * outer).toFloat(),
                        center.y + (sin(angle) * outer).toFloat()
                    ),
                    strokeWidth = if (i % 2 == 0) 2.2.dp.toPx() else 1.2.dp.toPx()
                )
            }
            if (active && knobOffset != Offset.Zero) {
                drawLine(
                    color = Color(0xFF38BDF8).copy(alpha = 0.45f),
                    start = center,
                    end = center + knobOffset,
                    strokeWidth = 6.dp.toPx()
                )
            }
        }

        // Subtle directional key hints (e.g., W / A / S / D or Arrows)
        Text(
            topLabel, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace, color = Color(0xFF7DD3FC).copy(alpha = 0.8f),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 6.dp)
        )
        Text(
            bottomLabel, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace, color = Color(0xFF7DD3FC).copy(alpha = 0.8f),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)
        )
        Text(
            leftLabel, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace, color = Color(0xFF7DD3FC).copy(alpha = 0.8f),
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 7.dp)
        )
        Text(
            rightLabel, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace, color = Color(0xFF7DD3FC).copy(alpha = 0.8f),
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 7.dp)
        )

        // Thumbstick cap with beveled radial grip
        Box(
            modifier = Modifier
                .offset { IntOffset(knobOffset.x.roundToInt(), knobOffset.y.roundToInt()) }
                .size(sizeDp * 0.40f)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = if (active) {
                            listOf(Color(0xFF7DD3FC), Color(0xFF0284C7), Color(0xFF0C2A57))
                        } else {
                            listOf(Color(0xFF334155), Color(0xFF1E293B), Color(0xFF0F172A))
                        }
                    )
                )
                .border(
                    width = 2.dp,
                    color = if (active) Color(0xFFE0F2FE) else Color(0xFF38BDF8).copy(alpha = 0.65f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(sizeDp * 0.22f)
                    .clip(CircleShape)
                    .background(Color(0x28000000))
                    .border(1.dp, Color(0x44FFFFFF), CircleShape)
            )
        }
    }
}

@Composable
private fun ConsoleFaceButton(
    label: String,
    subLabel: String,
    color: Color,
    active: Boolean,
    onPressChange: (Boolean) -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (active) 0.88f else 1f,
        animationSpec = spring(stiffness = 700f),
        label = "btnScale"
    )
    Box(
        modifier = Modifier
            .size(64.dp)
            .scale(scale)
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(
                    if (active) listOf(color, color.copy(alpha = 0.78f))
                    else listOf(Color(0xFF17253B), Color(0xFF0B1424))
                )
            )
            .border(
                width = if (active) 2.5.dp else 2.dp,
                color = if (active) Color.White else color.copy(alpha = 0.9f),
                shape = CircleShape
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val pointerId = down.id
                    down.consume()
                    onPressChange(true)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                    }
                    onPressChange(false)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = label,
                fontSize = 19.sp,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.SansSerif,
                color = if (active) Color.White else color
            )
            Text(
                text = subLabel,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = if (active) Color.White else Color(0xFFCBD5E1),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun DpadButton(
    arrow: String,
    subLabel: String,
    width: Dp,
    height: Dp,
    active: Boolean,
    onPressChange: (Boolean) -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (active) 0.90f else 1f,
        animationSpec = spring(stiffness = 700f),
        label = "dpadScale"
    )
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .scale(scale)
            .clip(RoundedCornerShape(10.dp))
            .background(
                Brush.verticalGradient(
                    if (active) listOf(Color(0xFF0EA5E9), Color(0xFF2563EB))
                    else listOf(Color(0xFF1E293B), Color(0xFF0F172A))
                )
            )
            .border(
                1.5.dp,
                if (active) Color(0xFFE0F2FE) else Color(0xFF38BDF8).copy(alpha = 0.45f),
                RoundedCornerShape(10.dp)
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val pointerId = down.id
                    down.consume()
                    onPressChange(true)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                    }
                    onPressChange(false)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(arrow, fontSize = 14.sp, fontWeight = FontWeight.Black, color = Color.White)
            Text(
                subLabel,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = if (active) Color.White else Color(0xFF94A3B8),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ShoulderTriggerButton(
    title: String,
    sub: String,
    width: Dp,
    height: Dp,
    active: Boolean,
    accent: Color,
    onPressChange: (Boolean) -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (active) 0.92f else 1f,
        animationSpec = spring(stiffness = 700f),
        label = "trigScale"
    )
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .scale(scale)
            .clip(RoundedCornerShape(13.dp))
            .background(
                Brush.verticalGradient(
                    if (active) listOf(accent, accent.copy(alpha = 0.72f))
                    else listOf(Color(0xFF17253B), Color(0xFF0A1424))
                )
            )
            .border(
                width = if (active) 2.dp else 1.5.dp,
                color = if (active) Color.White else accent.copy(alpha = 0.78f),
                shape = RoundedCornerShape(13.dp)
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val pointerId = down.id
                    down.consume()
                    onPressChange(true)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                    }
                    onPressChange(false)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.8.sp,
                color = if (active) Color.White else accent
            )
            Text(
                text = sub,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = if (active) Color.White else Color(0xFFCBD5E1),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun HoldPillButton(
    title: String,
    sub: String,
    active: Boolean,
    onPressChange: (Boolean) -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) Color(0xFF0EA5E9) else Color(0x28FFFFFF))
            .border(1.dp, if (active) Color(0xFFBAE6FD) else Color(0x44FFFFFF), RoundedCornerShape(14.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val pointerId = down.id
                    down.consume()
                    onPressChange(true)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                    }
                    onPressChange(false)
                }
            }
            .padding(horizontal = 9.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, fontSize = 9.5.sp, fontWeight = FontWeight.Black, color = Color.White, letterSpacing = 0.6.sp)
            Text(sub, fontSize = 8.sp, fontFamily = FontFamily.Monospace, color = Color(0xFFBAE6FD), maxLines = 1)
        }
    }
}

@Composable
private fun ToggleConsoleChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) Color(0xFF10B981) else Color(0x28FFFFFF))
            .border(1.dp, if (active) Color(0xFF6EE7B7) else Color(0x44FFFFFF), RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            letterSpacing = 0.4.sp
        )
    }
}

@Suppress("DEPRECATION")
private fun vibrateGamepad(context: Context) {
    runCatching {
        val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createOneShot(18, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            v.vibrate(18)
        }
    }
}
