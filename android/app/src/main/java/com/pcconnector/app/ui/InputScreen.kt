package com.pcconnector.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pcconnector.app.R
import com.pcconnector.app.core.ConnectorClient
import kotlin.math.abs

@Composable
fun InputScreen(
    state: MainUiState,
    client: ConnectorClient,
    onLeftHandedChange: (Boolean) -> Unit,
    onSensitivityChange: (Float) -> Unit
) {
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

    val bn = state.language == "bn"
    var modeTab by remember { mutableIntStateOf(0) } // 0 = Mouse Pad, 1 = Graphics Tablet
    var textToSend by remember { mutableStateOf("") }
    val strokePoints = remember { mutableStateListOf<Offset>() }

    val padSurfaceColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.11f)
    val padBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
    val dotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Sleek 2-tab switcher: Mouse Pad | Graphics Tablet
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val mouseSelected = modeTab == 0
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (mouseSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable { modeTab = 0 }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (bn) "মাউস প্যাড" else "Mouse Pad",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (mouseSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (!mouseSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable { modeTab = 1 }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (bn) "গ্রাফিক্স ট্যাব" else "Graphics Tablet",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (!mouseSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (modeTab == 0) {
            // 1. TOP: Compact Left-Handed mode + Pointer speed
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.left_handed_mode),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Switch(checked = state.leftHandedMouse, onCheckedChange = onLeftHandedChange)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "${String.format("%.1f", state.pointerSensitivity)}x",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Slider(
                            value = state.pointerSensitivity,
                            onValueChange = onSensitivityChange,
                            valueRange = 0.6f..3.5f,
                            modifier = Modifier
                                .weight(1f)
                                .height(28.dp)
                        )
                    }
                }
            }

            // 2. UPPER: Quick Keys row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { client.sendKeyCombo(listOf("CTRL", "C")) },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Ctrl+C", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { client.sendKeyCombo(listOf("CTRL", "V")) },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Ctrl+V", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { client.sendKeyCombo(listOf("ALT", "TAB")) },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Alt+Tab", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { client.sendKeyEvent("ESC") },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Esc", maxLines = 1)
                }
            }

            // 3. MIDDLE: Bangla / English text box
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = textToSend,
                        onValueChange = { textToSend = it },
                        placeholder = { Text(stringResource(R.string.type_text_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 2
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = {
                                if (textToSend.isNotEmpty()) {
                                    client.sendText(textToSend)
                                    textToSend = ""
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.send))
                        }
                        OutlinedButton(onClick = { client.sendKeyEvent("ENTER") }) {
                            Text("Enter")
                        }
                        OutlinedButton(onClick = { client.sendKeyEvent("BACKSPACE") }) {
                            Text("⌫")
                        }
                    }
                }
            }

            // 4. BOTTOM: Larger Translucent Frosted Touchpad
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(355.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(padSurfaceColor)
                    .border(1.5.dp, padBorderColor, RoundedCornerShape(20.dp))
                    .pointerInput(state.pointerSensitivity, state.leftHandedMouse) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            val downTime = System.currentTimeMillis()
                            var maxPointers = 1
                            var totalMoved = 0f
                            var threeFingerDeltaY = 0f
                            var gestureCommitted = false

                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.size > maxPointers) {
                                    maxPointers = pressed.size
                                }

                                when (pressed.size) {
                                    1 -> {
                                        val delta = pressed[0].positionChange()
                                        if (delta.x != 0f || delta.y != 0f) {
                                            totalMoved += abs(delta.x) + abs(delta.y)
                                            client.sendMouseMove(
                                                delta.x * state.pointerSensitivity,
                                                delta.y * state.pointerSensitivity,
                                                "touchpad"
                                            )
                                            pressed[0].consume()
                                        }
                                    }

                                    2 -> {
                                        val avgDy = pressed.map { it.positionChange().y }.average().toFloat()
                                        val avgDx = pressed.map { it.positionChange().x }.average().toFloat()
                                        if (abs(avgDy) > 0.5f || abs(avgDx) > 0.5f) {
                                            totalMoved += abs(avgDy) + abs(avgDx)
                                            client.sendMouseScroll(avgDx * 1.4f, avgDy * 3.0f)
                                            pressed.forEach { it.consume() }
                                        }
                                    }

                                    3 -> {
                                        val avgDy = pressed.map { it.positionChange().y }.average().toFloat()
                                        threeFingerDeltaY += avgDy
                                        totalMoved += abs(avgDy)
                                        if (!gestureCommitted && abs(threeFingerDeltaY) > 90f) {
                                            gestureCommitted = true
                                            if (threeFingerDeltaY < 0f) {
                                                client.sendKeyCombo(listOf("WIN", "TAB"))
                                            } else {
                                                client.sendKeyCombo(listOf("WIN", "D"))
                                            }
                                        }
                                        pressed.forEach { it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })

                            val elapsed = System.currentTimeMillis() - downTime
                            if (elapsed < 260 && totalMoved < 18f) {
                                when (maxPointers) {
                                    1 -> client.sendMouseButton("left", "click")
                                    2 -> client.sendMouseButton("right", "click")
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val step = 36.dp.toPx()
                    var x = step
                    while (x < size.width) {
                        var y = step
                        while (y < size.height) {
                            drawCircle(color = dotColor, radius = 1.6.dp.toPx(), center = Offset(x, y))
                            y += step
                        }
                        x += step
                    }
                }
                Text(
                    text = stringResource(R.string.touchpad_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(18.dp)
                )
            }

            // Physical Left / Right click buttons directly beneath the big pad
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val leftLabel = if (state.leftHandedMouse) stringResource(R.string.right_click) else stringResource(R.string.left_click)
                val rightLabel = if (state.leftHandedMouse) stringResource(R.string.left_click) else stringResource(R.string.right_click)

                OutlinedButton(
                    onClick = { client.sendMouseButton("left", "click") },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Text(leftLabel, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = { client.sendMouseButton("right", "click") },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Text(rightLabel, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            // FULL-SIZE GRAPHICS TABLET PAD (430.dp)
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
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
                                text = if (bn) "বড় গ্রাফিক্স ট্যাবলেট প্যাড" else "Large Graphics Tablet Pad",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (bn) "আঙুল বা স্টাইলাস দিয়ে আঁকুন — সরাসরি PC-তে Paint/Photoshop/Krita-তে আঁকা হবে।" else "Draw with finger or stylus — maps directly to your PC screen.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(onClick = { strokePoints.clear() }) {
                            Text(if (bn) "মুছুন" else "Clear")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { client.sendKeyCombo(listOf("CTRL", "Z")) },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (bn) "Undo (Ctrl+Z)" else "Undo") }
                        OutlinedButton(
                            onClick = { client.sendKeyCombo(listOf("CTRL", "Y")) },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (bn) "Redo (Ctrl+Y)" else "Redo") }
                    }

                    val glowLine = Color(0xFF38BDF8)
                    val coreLine = MaterialTheme.colorScheme.primary
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(430.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(padSurfaceColor)
                            .border(1.5.dp, padBorderColor, RoundedCornerShape(20.dp))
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
                            val step = 40.dp.toPx()
                            var gx = step
                            while (gx < size.width) {
                                var gy = step
                                while (gy < size.height) {
                                    drawCircle(color = dotColor, radius = 1.4.dp.toPx(), center = Offset(gx, gy))
                                    gy += step
                                }
                                gx += step
                            }
                            for (i in 1 until strokePoints.size) {
                                val a = strokePoints[i - 1]
                                val b = strokePoints[i]
                                if ((b - a).getDistance() < 90f) {
                                    drawLine(glowLine.copy(alpha = 0.28f), a, b, strokeWidth = 11f, cap = StrokeCap.Round)
                                    drawLine(coreLine, a, b, strokeWidth = 5f, cap = StrokeCap.Round)
                                }
                            }
                        }
                        if (strokePoints.isEmpty()) {
                            Text(
                                text = if (bn) "এখানে আঁকুন\n(পুরো স্ক্রিনের অনুপাতে PC-তে যাবে)" else "Draw here\n(Full-screen absolute mapping to PC)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
