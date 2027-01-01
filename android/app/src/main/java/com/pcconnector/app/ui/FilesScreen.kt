package com.pcconnector.app.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.pcconnector.app.R
import com.pcconnector.app.core.PcFileEntry
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun FilesScreen(
    state: MainUiState,
    onPickFiles: () -> Unit,
    onRemoveStaged: (String) -> Unit,
    onSendFileNow: (StagedFile) -> Unit,
    onBubblePreview: (StagedFile, String, Float) -> Unit,
    onBubbleCommit: (StagedFile) -> Unit,
    onBubbleCancel: (StagedFile) -> Unit,
    onSendNote: (String) -> Unit,
    onRefreshPcFiles: () -> Unit,
    onPullPcFile: (PcFileEntry) -> Unit,
    onCreateGuestLink: (PcFileEntry) -> Unit,
    onRevokeGuestLink: () -> Unit
) {
    var noteText by remember { mutableStateOf("") }
    var activeDragEdge by remember { mutableStateOf("right") }
    var activeDragProgress by remember { mutableFloatStateOf(0f) }
    var pcFilesExpanded by remember { mutableStateOf(true) }

    val smoothWaveProgress by animateFloatAsState(targetValue = activeDragProgress, label = "wave_prog")
    val waveClock by rememberInfiniteTransition(label = "liquid_wave").animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
        label = "wave_phase"
    )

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

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Bubble Drop section header
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.bubble_drop_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = stringResource(R.string.bubble_drop_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Button(onClick = onPickFiles) {
                        Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.add_file))
                    }
                }
            }

            // Staged Bubble Drop cards (hold & drag toward right or top edge for liquid wave glow!)
            if (state.stagedFiles.isEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.no_staged_files),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                state.stagedFiles.forEach { file ->
                    BubbleDropCard(
                        file = file,
                        onRemove = { onRemoveStaged(file.id) },
                        onSendNow = { onSendFileNow(file) },
                        onPreview = { edge, progress ->
                            activeDragEdge = edge
                            activeDragProgress = progress
                            onBubblePreview(file, edge, progress)
                        },
                        onCommit = {
                            activeDragProgress = 0f
                            onBubbleCommit(file)
                        },
                        onCancel = {
                            activeDragProgress = 0f
                            onBubbleCancel(file)
                        }
                    )
                }
            }

            // Send Notes
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.send_note_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        placeholder = { Text(stringResource(R.string.note_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3
                    )
                    Button(
                        onClick = {
                            onSendNote(noteText)
                            noteText = ""
                        },
                        enabled = noteText.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.send))
                    }
                }
            }

            // Recent transfers
            if (state.transfers.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.recent_transfers),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                state.transfers.take(8).forEach { item ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${if (item.direction == "send") "↑" else "↓"} ${item.fileName}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = when (item.status) {
                                        "done" -> "Done"
                                        "error" -> "Error"
                                        else -> "${(item.progress * 100).roundToInt()}%"
                                    },
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            if (item.status == "active") {
                                LinearProgressIndicator(
                                    progress = { item.progress },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (item.detail.isNotBlank()) {
                                Text(
                                    text = item.detail,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Laptop file browser (collapsible so user can keep it neat & clean)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.pc_files_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { pcFilesExpanded = !pcFilesExpanded }) {
                        Text(if (pcFilesExpanded) (if (state.language == "bn") "লুকান" else "Hide") else (if (state.language == "bn") "দেখান" else "Show"))
                    }
                    OutlinedButton(onClick = onRefreshPcFiles) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            }
            if (state.guestLinkUrl.isNotBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (state.language == "bn") "গেস্ট লিংক (১০ মিনিট মেয়াদি)" else "Guest Link (10-min expiry)",
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "${state.guestLinkFileName}\n${state.guestLinkUrl}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        OutlinedButton(onClick = onRevokeGuestLink) {
                            Text(if (state.language == "bn") "লিংক বন্ধ করুন" else "Revoke Link")
                        }
                    }
                }
            }
            if (pcFilesExpanded) {
                if (state.pcFiles.isEmpty()) {
                    Text(
                        text = if (state.language == "bn") "রিফ্রেশ বাটনে চাপ দিলে ল্যাপটপের ফোল্ডার দেখা যাবে।" else "Tap Refresh to browse your laptop folders.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    state.pcFiles.forEach { entry ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    if (entry.isDir) Icons.Default.Folder else Icons.Default.Description,
                                    contentDescription = null,
                                    tint = if (entry.isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (!entry.isDir) {
                                        Text(
                                            text = formatFileSize(entry.size),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (!entry.isDir) {
                                    OutlinedButton(onClick = { onCreateGuestLink(entry) }) {
                                        Text("QR")
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                }
                                OutlinedButton(onClick = { onPullPcFile(entry) }) {
                                    Text(if (entry.isDir) "Open" else "Get")
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }

        // LIQUID WATER-WAVE GLOW OVERLAY along the dragging edge!
        if (smoothWaveProgress > 0.02f) {
            val ready = smoothWaveProgress >= 0.85f
            val wavePrimary = if (ready) Color(0xFF4ADE80) else Color(0xFF38BDF8)
            val waveSecondary = if (ready) Color(0xFF22D3EE) else Color(0xFF818CF8)

            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val depth = (110.dp.toPx() * smoothWaveProgress).coerceAtLeast(18f)
                val path = Path()

                if (activeDragEdge == "top") {
                    path.moveTo(0f, 0f)
                    path.lineTo(w, 0f)
                    val steps = 28
                    for (i in steps downTo 0) {
                        val t = i / steps.toFloat()
                        val x = t * w
                        val ripple = sin(t * 9f + waveClock) * 14f * smoothWaveProgress
                        val arch = sin(t * PI).toFloat() * depth
                        path.lineTo(x, (arch + ripple).coerceAtLeast(4f))
                    }
                    path.close()
                    drawPath(
                        path = path,
                        brush = Brush.verticalGradient(
                            colors = listOf(wavePrimary.copy(alpha = 0.85f), waveSecondary.copy(alpha = 0.25f)),
                            startY = 0f,
                            endY = depth * 1.25f
                        )
                    )
                } else {
                    path.moveTo(w, 0f)
                    path.lineTo(w, h)
                    val steps = 32
                    for (i in steps downTo 0) {
                        val t = i / steps.toFloat()
                        val y = t * h
                        val ripple = sin(t * 11f + waveClock) * 16f * smoothWaveProgress
                        val arch = sin(t * PI).toFloat() * depth
                        path.lineTo((w - arch - ripple).coerceAtMost(w - 4f), y)
                    }
                    path.close()
                    drawPath(
                        path = path,
                        brush = Brush.horizontalGradient(
                            colors = listOf(waveSecondary.copy(alpha = 0.22f), wavePrimary.copy(alpha = 0.88f)),
                            startX = w - depth * 1.3f,
                            endX = w
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun BubbleDropCard(
    file: StagedFile,
    onRemove: () -> Unit,
    onSendNow: () -> Unit,
    onPreview: (edge: String, progress: Float) -> Unit,
    onCommit: () -> Unit,
    onCancel: () -> Unit
) {
    val view = LocalView.current
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var readyToSend by remember { mutableStateOf(false) }

    val scale by animateFloatAsState(targetValue = if (isDragging) 1.05f else 1f, label = "bubble_scale")
    val commitThreshold = 185f

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (readyToSend)
                MaterialTheme.colorScheme.primaryContainer
            else
                MaterialTheme.colorScheme.surface
        ),
        modifier = Modifier
            .fillMaxWidth()
            .offset { IntOffset(dragX.roundToInt(), dragY.roundToInt()) }
            .scale(scale)
            .pointerInput(file.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        isDragging = true
                        readyToSend = false
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        onPreview("right", 0.10f)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dragX += dragAmount.x
                        dragY += dragAmount.y
                        val edgeProgressRight = (dragX / commitThreshold).coerceIn(0f, 1f)
                        val edgeProgressTop = (-dragY / commitThreshold).coerceIn(0f, 1f)
                        val progress = max(edgeProgressRight, edgeProgressTop)
                        val edge = if (edgeProgressTop > edgeProgressRight) "top" else "right"
                        val crossed = progress >= 0.85f
                        if (crossed && !readyToSend) {
                            val haptic = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                HapticFeedbackConstants.CONFIRM
                            } else {
                                HapticFeedbackConstants.VIRTUAL_KEY
                            }
                            view.performHapticFeedback(haptic)
                        }
                        readyToSend = crossed
                        onPreview(edge, progress)
                    },
                    onDragEnd = {
                        if (readyToSend) {
                            onCommit()
                        } else {
                            onCancel()
                        }
                        isDragging = false
                        readyToSend = false
                        dragX = 0f
                        dragY = 0f
                    },
                    onDragCancel = {
                        onCancel()
                        isDragging = false
                        readyToSend = false
                        dragX = 0f
                        dragY = 0f
                    }
                )
            }
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = file.name,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isDragging) {
                            if (readyToSend) stringResource(R.string.bubble_release_to_send)
                            else stringResource(R.string.bubble_pull_back_cancel)
                        } else {
                            "${formatFileSize(file.size)} · Hold & drag to edge"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (readyToSend) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onRemove) {
                    Icon(Icons.Default.Close, contentDescription = "Remove")
                }
            }
            if (!isDragging) {
                OutlinedButton(onClick = onSendNow) {
                    Text(stringResource(R.string.send_now))
                }
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format("%.1f MB", mb)
    return String.format("%.2f GB", mb / 1024.0)
}
