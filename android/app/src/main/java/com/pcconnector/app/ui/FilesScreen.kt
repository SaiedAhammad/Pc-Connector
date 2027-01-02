package com.pcconnector.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PictureAsPdf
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pcconnector.app.R
import com.pcconnector.app.core.PcFileEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

private val EmeraldGreen = Color(0xFF10B981)
private val EmeraldBright = Color(0xFF34D399)

@Composable
fun FilesScreen(
    state: MainUiState,
    onPickFiles: () -> Unit,
    onRemoveStaged: (String) -> Unit,
    onClearAllStaged: () -> Unit,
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
    val bn = state.language == "bn"
    var noteText by remember { mutableStateOf("") }
    var activeDragFileId by remember { mutableStateOf<String?>(null) }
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

    val isFocusDragging = activeDragFileId != null

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState(), enabled = !isFocusDragging)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Hide header during focus drag so ONLY the held file & emerald progress bar stay on screen
            if (!isFocusDragging) {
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
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onPickFiles) {
                                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.add_file))
                            }
                            if (state.stagedFiles.isNotEmpty()) {
                                OutlinedButton(onClick = onClearAllStaged) {
                                    Text(if (bn) "সব মুছুন" else "Clear All")
                                }
                            }
                        }
                    }
                }
            }

            // Staged Bubble Drop cards
            if (state.stagedFiles.isEmpty()) {
                if (!isFocusDragging) {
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
                }
            } else {
                state.stagedFiles.forEach { file ->
                    val showThisCard = !isFocusDragging || activeDragFileId == file.id
                    if (showThisCard) {
                        BubbleDropCard(
                            file = file,
                            bn = bn,
                            isFocused = activeDragFileId == file.id,
                            onRemove = { onRemoveStaged(file.id) },
                            onSendNow = { onSendFileNow(file) },
                            onPreview = { edge, progress ->
                                activeDragFileId = file.id
                                activeDragEdge = edge
                                activeDragProgress = progress
                                onBubblePreview(file, edge, progress)
                            },
                            onCommit = {
                                activeDragFileId = null
                                activeDragProgress = 0f
                                onBubbleCommit(file)
                            },
                            onCancel = {
                                activeDragFileId = null
                                activeDragProgress = 0f
                                onBubbleCancel(file)
                            }
                        )
                    }
                }
            }

            // Hide all other cards while dragging a file for a crisp, uncluttered Bubble Drop experience
            if (!isFocusDragging) {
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
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (item.status == "done") EmeraldGreen else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                if (item.status == "active") {
                                    LinearProgressIndicator(
                                        progress = { item.progress },
                                        color = EmeraldGreen,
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

                // Laptop file browser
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
                            Text(if (pcFilesExpanded) (if (bn) "লুকান" else "Hide") else (if (bn) "দেখান" else "Show"))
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
                                text = if (bn) "গেস্ট লিংক (১০ মিনিট মেয়াদি)" else "Guest Link (10-min expiry)",
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "${state.guestLinkFileName}\n${state.guestLinkUrl}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            OutlinedButton(onClick = onRevokeGuestLink) {
                                Text(if (bn) "লিংক বন্ধ করুন" else "Revoke Link")
                            }
                        }
                    }
                }
                if (pcFilesExpanded) {
                    if (state.pcFiles.isEmpty()) {
                        Text(
                            text = if (bn) "রিফ্রেশ বাটনে চাপ দিলে ল্যাপটপের ফোল্ডার দেখা যাবে।" else "Tap Refresh to browse your laptop folders.",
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
            }

            Spacer(modifier = Modifier.height(16.dp))
        }

        // LIQUID WATER-WAVE GLOW OVERLAY along the dragging edge
        if (smoothWaveProgress > 0.02f) {
            val ready = smoothWaveProgress >= 0.85f
            val wavePrimary = if (ready) EmeraldBright else Color(0xFF38BDF8)
            val waveSecondary = if (ready) EmeraldGreen else Color(0xFF818CF8)

            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val depth = (115.dp.toPx() * smoothWaveProgress).coerceAtLeast(18f)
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
                            colors = listOf(wavePrimary.copy(alpha = 0.88f), waveSecondary.copy(alpha = 0.25f)),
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
                            colors = listOf(waveSecondary.copy(alpha = 0.22f), wavePrimary.copy(alpha = 0.90f)),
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
    bn: Boolean,
    isFocused: Boolean,
    onRemove: () -> Unit,
    onSendNow: () -> Unit,
    onPreview: (edge: String, progress: Float) -> Unit,
    onCommit: () -> Unit,
    onCancel: () -> Unit
) {
    val view = LocalView.current
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var dragProgress by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var readyToSend by remember { mutableStateOf(false) }

    val scale by animateFloatAsState(targetValue = if (isDragging) 1.05f else 1f, label = "bubble_scale")
    val commitThreshold = 185f
    val percentInt = (dragProgress * 100f).roundToInt().coerceIn(0, 100)

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (readyToSend)
                EmeraldGreen.copy(alpha = 0.16f)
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
                        dragProgress = 0.05f
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        onPreview("right", 0.05f)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dragX += dragAmount.x
                        dragY += dragAmount.y
                        val edgeProgressRight = (dragX / commitThreshold).coerceIn(0f, 1f)
                        val edgeProgressTop = (-dragY / commitThreshold).coerceIn(0f, 1f)
                        val progress = max(edgeProgressRight, edgeProgressTop)
                        dragProgress = progress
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
                        dragProgress = 0f
                        dragX = 0f
                        dragY = 0f
                    },
                    onDragCancel = {
                        onCancel()
                        isDragging = false
                        readyToSend = false
                        dragProgress = 0f
                        dragX = 0f
                        dragY = 0f
                    }
                )
            }
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Bright emerald green progress bar ABOVE the preview (1% -> 100%)
            if (isDragging || isFocused) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (readyToSend) {
                                if (bn) "ছেড়ে দিন — ল্যাপটপে যাবে!" else "Release to send!"
                            } else {
                                if (bn) "ডান/উপরের দিকে টানুন…" else "Drag toward edge…"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = EmeraldGreen
                        )
                        Text(
                            text = "${percentInt.coerceAtLeast(1)}%",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = EmeraldGreen
                        )
                    }
                    LinearProgressIndicator(
                        progress = { dragProgress.coerceIn(0.01f, 1f) },
                        color = if (readyToSend) EmeraldBright else EmeraldGreen,
                        trackColor = EmeraldGreen.copy(alpha = 0.22f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                }
            }

            // Real rich preview thumbnail + file details
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilePreviewThumbnail(
                    file = file,
                    modifier = Modifier.size(if (isDragging || isFocused) 92.dp else 56.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = file.name,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${formatFileSize(file.size)} · ${if (bn) "চেপে ধরে টানুন" else "Hold & drag to edge"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (readyToSend) EmeraldGreen else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!isDragging && !isFocused && !file.isSending) {
                    IconButton(onClick = onRemove) {
                        Icon(Icons.Default.Close, contentDescription = "Remove")
                    }
                }
            }
            if (!isDragging && !isFocused) {
                if (file.isSending) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (bn) "পাঠানো হচ্ছে… ${(file.sendProgress * 100).roundToInt()}%"
                            else "Sending… ${(file.sendProgress * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = EmeraldGreen
                        )
                        LinearProgressIndicator(
                            progress = { file.sendProgress.coerceIn(0.02f, 1f) },
                            color = EmeraldBright,
                            trackColor = EmeraldGreen.copy(alpha = 0.22f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(6.dp))
                        )
                    }
                } else {
                    OutlinedButton(onClick = onSendNow) {
                        Text(stringResource(R.string.send_now))
                    }
                }
            }
        }
    }
}

@Composable
private fun FilePreviewThumbnail(
    file: StagedFile,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lowerName = file.name.lowercase()
    val lowerMime = file.mimeType.lowercase()

    val isImage = lowerMime.startsWith("image/") ||
        lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") ||
        lowerName.endsWith(".png") || lowerName.endsWith(".webp") || lowerName.endsWith(".gif")
    val isVideo = lowerMime.startsWith("video/") ||
        lowerName.endsWith(".mp4") || lowerName.endsWith(".mkv") ||
        lowerName.endsWith(".mov") || lowerName.endsWith(".avi") || lowerName.endsWith(".3gp")
    val isPdf = lowerMime == "application/pdf" || lowerName.endsWith(".pdf")
    val isAudio = lowerMime.startsWith("audio/") ||
        lowerName.endsWith(".mp3") || lowerName.endsWith(".wav") || lowerName.endsWith(".m4a")

    var thumbBitmap by remember(file.uri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(file.uri, isImage, isVideo) {
        if (!isImage && !isVideo) return@LaunchedEffect
        thumbBitmap = withContext(Dispatchers.IO) {
            runCatching {
                if (isImage) {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(file.uri)?.use {
                        BitmapFactory.decodeStream(it, null, opts)
                    }
                    var sample = 1
                    while (opts.outWidth / sample > 256 || opts.outHeight / sample > 256) {
                        sample *= 2
                    }
                    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                    context.contentResolver.openInputStream(file.uri)?.use {
                        BitmapFactory.decodeStream(it, null, decodeOpts)
                    }
                } else {
                    val mmr = MediaMetadataRetriever()
                    try {
                        mmr.setDataSource(context, file.uri)
                        mmr.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } finally {
                        runCatching { mmr.release() }
                    }
                }
            }.getOrNull()
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    isPdf -> Color(0xFFDC2626)
                    isVideo -> Color(0xFF1E293B)
                    isAudio -> Color(0xFF7C3AED)
                    else -> MaterialTheme.colorScheme.primaryContainer
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        val bmp = thumbBitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = file.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (isVideo) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Movie,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        } else if (isPdf) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Default.PictureAsPdf,
                    contentDescription = "PDF",
                    tint = Color.White,
                    modifier = Modifier.size(26.dp)
                )
                Text(
                    text = "PDF",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        } else if (isVideo) {
            Icon(Icons.Default.Movie, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        } else if (isAudio) {
            Icon(Icons.Default.AudioFile, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
        } else {
            Icon(
                imageVector = Icons.Default.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(28.dp)
            )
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
