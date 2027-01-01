package com.pcconnector.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

    var textToSend by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Multi-touch Touchpad surface
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(310.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                .pointerInput(state.pointerSensitivity, state.leftHandedMouse) {
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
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
            Text(
                text = stringResource(R.string.touchpad_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(20.dp)
            )
        }

        // Physical Left / Right buttons respecting Left-Handed mode
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val leftLabel = if (state.leftHandedMouse) stringResource(R.string.right_click) else stringResource(R.string.left_click)
            val rightLabel = if (state.leftHandedMouse) stringResource(R.string.left_click) else stringResource(R.string.right_click)

            OutlinedButton(
                onClick = { client.sendMouseButton("left", "click") },
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
            ) {
                Text(leftLabel)
            }
            OutlinedButton(
                onClick = { client.sendMouseButton("right", "click") },
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
            ) {
                Text(rightLabel)
            }
        }

        // Keyboard / Bangla Unicode Text Sender
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = textToSend,
                    onValueChange = { textToSend = it },
                    placeholder = { Text(stringResource(R.string.type_text_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

        // Quick shortcuts
        Text(
            text = stringResource(R.string.shortcuts_label),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = { client.sendKeyCombo(listOf("CTRL", "C")) }, modifier = Modifier.weight(1f)) {
                Text("Ctrl+C")
            }
            OutlinedButton(onClick = { client.sendKeyCombo(listOf("CTRL", "V")) }, modifier = Modifier.weight(1f)) {
                Text("Ctrl+V")
            }
            OutlinedButton(onClick = { client.sendKeyCombo(listOf("ALT", "TAB")) }, modifier = Modifier.weight(1f)) {
                Text("Alt+Tab")
            }
            OutlinedButton(onClick = { client.sendKeyEvent("ESC") }, modifier = Modifier.weight(1f)) {
                Text("Esc")
            }
        }

        // Touchpad preferences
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
                    Text(stringResource(R.string.left_handed_mode))
                    Switch(checked = state.leftHandedMouse, onCheckedChange = onLeftHandedChange)
                }
                Text(
                    text = "${stringResource(R.string.sensitivity)}: ${String.format("%.1f", state.pointerSensitivity)}x",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = state.pointerSensitivity,
                    onValueChange = onSensitivityChange,
                    valueRange = 0.6f..3.5f
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}
