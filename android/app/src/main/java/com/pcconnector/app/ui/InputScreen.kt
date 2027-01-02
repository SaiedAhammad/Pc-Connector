package com.pcconnector.app.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.aspectRatio
import com.pcconnector.app.R
import com.pcconnector.app.core.ConnectorClient
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InputScreen(
    state: MainUiState,
    client: ConnectorClient,
    onLeftHandedChange: (Boolean) -> Unit,
    onSensitivityChange: (Float) -> Unit,
    onOpenGuide: () -> Unit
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

    val context = LocalContext.current
    val bn = state.language == "bn"
    var modeTab by remember { mutableIntStateOf(0) } // 0 = Mouse Pad, 1 = Graphics Tablet
    var menuExpanded by remember { mutableStateOf(false) }
    var liveText by remember { mutableStateOf("") }
    var gyroEnabled by remember { mutableStateOf(false) }
    var tabletWideAspect by remember { mutableStateOf(true) }
    var lastNormX by remember { mutableFloatStateOf(0.5f) }
    var lastNormY by remember { mutableFloatStateOf(0.5f) }
    val strokePaths = remember { mutableStateListOf<List<Offset>>() }
    var activeStroke by remember { mutableStateOf<List<Offset>>(emptyList()) }

    val sensorManager = remember { context.getSystemService(Context.SENSOR_SERVICE) as SensorManager }
    val gyroSensor = remember { sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) }

    DisposableEffect(gyroEnabled) {
        if (!gyroEnabled || gyroSensor == null) {
            onDispose { }
        } else {
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent?) {
                    if (event == null) return
                    val dx = -event.values[2] * 18f * state.pointerSensitivity
                    val dy = -event.values[0] * 18f * state.pointerSensitivity
                    if (abs(dx) > 0.6f || abs(dy) > 0.6f) {
                        client.sendMouseMove(dx, dy, "gyro")
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            sensorManager.registerListener(listener, gyroSensor, SensorManager.SENSOR_DELAY_GAME)
            onDispose { sensorManager.unregisterListener(listener) }
        }
    }

    var activeVoiceLang by remember { mutableStateOf<String?>(null) } // null = off, "bn-BD", "en-US"
    var pendingVoiceLang by remember { mutableStateOf<String?>(null) }
    var voiceStatusText by remember { mutableStateOf("") }
    var lastVoiceHeard by remember { mutableStateOf("") }
    val voiceHandler = remember { Handler(Looper.getMainLooper()) }

    val voiceFallbackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                client.sendText("$spoken ")
                lastVoiceHeard = spoken
            }
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val target = pendingVoiceLang
        pendingVoiceLang = null
        if (granted && target != null) {
            activeVoiceLang = target
        } else if (!granted) {
            Toast.makeText(
                context,
                if (bn) "ভয়েস টাইপিংয়ের জন্য মাইক্রোফোন অনুমতি দিন।" else "Please allow Microphone permission for voice typing.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun toggleContinuousVoice(lang: String) {
        if (activeVoiceLang == lang) {
            activeVoiceLang = null
            voiceStatusText = ""
            return
        }
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            pendingVoiceLang = lang
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                putExtra(RecognizerIntent.EXTRA_PROMPT, if (lang == "bn-BD") "বাংলায় বলুন…" else "Speak English…")
            }
            runCatching { voiceFallbackLauncher.launch(intent) }
            return
        }
        lastVoiceHeard = ""
        activeVoiceLang = lang
    }

    // Continuous Voice Typing: automatically restarts after every sentence or pause until user explicitly stops it.
    DisposableEffect(activeVoiceLang) {
        val lang = activeVoiceLang
        if (lang == null) {
            onDispose { }
        } else {
            var disposed = false
            var consecutiveNetErrors = 0
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            val recogIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 6000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 5000L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 15000L)
            }

            fun scheduleRestart(delayMs: Long) {
                if (disposed) return
                voiceHandler.removeCallbacksAndMessages(null)
                voiceHandler.postDelayed({
                    if (disposed) return@postDelayed
                    runCatching { sr.cancel() }
                    runCatching { sr.startListening(recogIntent) }
                }, delayMs)
            }

            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    consecutiveNetErrors = 0
                    voiceStatusText = if (bn) {
                        if (lang == "bn-BD") "বাংলা শুনছি… থামলেও বন্ধ হবে না"
                        else "English শুনছি… থামলেও বন্ধ হবে না"
                    } else {
                        if (lang == "bn-BD") "Listening (Bangla)… stays on until stopped"
                        else "Listening (English)… stays on until stopped"
                    }
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    if (!disposed) {
                        voiceStatusText = if (bn) "প্রসেস হচ্ছে… পরের কথার জন্য প্রস্তুত" else "Sending… ready for next phrase"
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    if (!partial.isNullOrBlank()) {
                        lastVoiceHeard = partial
                    }
                }

                override fun onResults(results: Bundle?) {
                    consecutiveNetErrors = 0
                    val spoken = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                    if (!spoken.isNullOrBlank()) {
                        client.sendText("$spoken ")
                        lastVoiceHeard = spoken
                    }
                    // Immediately re-arm recognizer so pausing never closes voice typing
                    scheduleRestart(140L)
                }

                override fun onError(error: Int) {
                    if (disposed) return
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                        SpeechRecognizer.ERROR_CLIENT -> scheduleRestart(220L)

                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> scheduleRestart(450L)

                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                            consecutiveNetErrors++
                            if (consecutiveNetErrors <= 5) {
                                voiceStatusText = if (bn) "নেটওয়ার্ক ধীর — আবার চেষ্টা করছি…" else "Network slow — retrying…"
                                scheduleRestart(900L)
                            } else {
                                activeVoiceLang = null
                                voiceStatusText = ""
                                Toast.makeText(
                                    context,
                                    if (bn) "ভয়েস সার্ভারে সমস্যা — ইন্টারনেট চেক করুন।" else "Voice service unreachable — check internet.",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }

                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                        SpeechRecognizer.ERROR_AUDIO -> {
                            activeVoiceLang = null
                            voiceStatusText = ""
                            Toast.makeText(
                                context,
                                if (bn) "মাইক্রোফোন ব্যবহার করা যায়নি।" else "Microphone unavailable.",
                                Toast.LENGTH_SHORT
                            ).show()
                        }

                        else -> scheduleRestart(500L)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            voiceStatusText = if (bn) "মাইক চালু হচ্ছে…" else "Starting microphone…"
            runCatching { sr.startListening(recogIntent) }

            onDispose {
                disposed = true
                voiceHandler.removeCallbacksAndMessages(null)
                runCatching { sr.stopListening() }
                runCatching { sr.cancel() }
                runCatching { sr.destroy() }
            }
        }
    }

    val padSurfaceColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.11f)
    val padBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
    val dotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)

    // Helper: compute live diff between previous text and new text for native phone keyboard typing
    fun handleLiveKeyboardChange(newValue: String) {
        val oldValue = liveText
        var prefixLen = 0
        val minLen = minOf(oldValue.length, newValue.length)
        while (prefixLen < minLen && oldValue[prefixLen] == newValue[prefixLen]) {
            prefixLen++
        }
        val deletedCount = oldValue.length - prefixLen
        repeat(deletedCount) {
            client.sendKeyEvent("BACKSPACE")
        }
        if (newValue.length > prefixLen) {
            val added = newValue.substring(prefixLen)
            val lines = added.split("\n")
            lines.forEachIndexed { idx, segment ->
                if (segment.isNotEmpty()) {
                    client.sendText(segment)
                }
                if (idx < lines.lastIndex) {
                    client.sendKeyEvent("ENTER")
                }
            }
        }
        liveText = newValue
    }

    val columnMod = if (modeTab == 0) {
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp)
    } else {
        Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    }

    Column(
        modifier = columnMod,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Top Header: Title | Info button | 3-dot settings menu (Left-Handed, Speed, Mouse/Tablet switch)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (modeTab == 0) (if (bn) "মাউস ও কীবোর্ড" else "Mouse & Keyboard")
                else (if (bn) "গ্রাফিক্স ট্যাবলেট" else "Graphics Tablet"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onOpenGuide) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "Info",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Options"
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        Column(
                            modifier = Modifier
                                .width(250.dp)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = if (bn) "ইনপুট অপশন" else "Input Options",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )

                            // Mode Switch: Mouse Pad <-> Graphics Tablet
                            Button(
                                onClick = {
                                    modeTab = if (modeTab == 0) 1 else 0
                                    menuExpanded = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    if (modeTab == 0) {
                                        if (bn) "গ্রাফিক্স ট্যাবে যান" else "Switch to Graphics Tablet"
                                    } else {
                                        if (bn) "মাউস প্যাডে ফিরুন" else "Switch to Mouse Pad"
                                    }
                                )
                            }

                            HorizontalDivider()

                            // Left-Handed Mouse (swaps Left/Right click buttons ONLY — never X/Y movement!)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (bn) "বাম হাতি মাউস" else "Left-Handed Mouse",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = if (bn) "শুধু লেফট/রাইট ক্লিক বদলায়" else "Swaps click buttons only",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = state.leftHandedMouse,
                                    onCheckedChange = onLeftHandedChange
                                )
                            }

                            // Pointer Speed Slider
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (bn) "মাউস স্পিড" else "Pointer Speed",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "${String.format("%.1f", state.pointerSensitivity)}x",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Slider(
                                    value = state.pointerSensitivity,
                                    onValueChange = onSensitivityChange,
                                    valueRange = 0.6f..3.5f,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }

        if (modeTab == 0) {
            // 1. Quick Keys Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { client.sendKeyCombo(listOf("CTRL", "C")) },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) { Text("Ctrl+C", maxLines = 1, fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { client.sendKeyCombo(listOf("CTRL", "V")) },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) { Text("Ctrl+V", maxLines = 1, fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { client.sendKeyCombo(listOf("ALT", "TAB")) },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) { Text("Alt+Tab", maxLines = 1, fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { client.sendKeyEvent("ESC") },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) { Text("Esc", maxLines = 1, fontSize = 12.sp) }
            }

            // 2. Direct LIVE Phone Keyboard Typing (no Send / Enter / Backspace buttons!)
            OutlinedTextField(
                value = liveText,
                onValueChange = ::handleLiveKeyboardChange,
                placeholder = {
                    Text(
                        if (bn) "এখানে ট্যাপ করে লিখুন — সরাসরি PC-তে টাইপ হবে…"
                        else "Tap to type live straight to your PC…"
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 2
            )

            // 3. Compact Input Utilities: Voice (BN/EN), Gyro, Clipboard, On-Screen Keyboard, Screenshot
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (activeVoiceLang == "bn-BD") {
                    Button(
                        onClick = { toggleContinuousVoice("bn-BD") },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFDC2626),
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (bn) "বাংলা বন্ধ" else "Stop BN", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    OutlinedButton(
                        onClick = { toggleContinuousVoice("bn-BD") },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (bn) "বাংলা" else "BN Voice", fontSize = 12.sp)
                    }
                }

                if (activeVoiceLang == "en-US") {
                    Button(
                        onClick = { toggleContinuousVoice("en-US") },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFDC2626),
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (bn) "EN বন্ধ" else "Stop EN", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    OutlinedButton(
                        onClick = { toggleContinuousVoice("en-US") },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("EN", fontSize = 12.sp)
                    }
                }

                if (gyroEnabled) {
                    Button(
                        onClick = { gyroEnabled = false },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.ScreenRotation, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (bn) "জাইরো ON" else "Gyro ON", fontSize = 12.sp)
                    }
                } else {
                    OutlinedButton(
                        enabled = gyroSensor != null,
                        onClick = { gyroEnabled = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.ScreenRotation, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (bn) "জাইরো" else "Gyro", fontSize = 12.sp)
                    }
                }

                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                        if (!clip.isNullOrEmpty()) client.sendClipboard(clip)
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (bn) "ক্লিপ → PC" else "Paste→PC", fontSize = 12.sp)
                }

                OutlinedButton(
                    onClick = { client.sendKeyCombo(listOf("WIN", "CTRL", "O")) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Keyboard, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (bn) "OSK" else "OSK", fontSize = 12.sp)
                }

                OutlinedButton(
                    onClick = { client.sendKeyCombo(listOf("WIN", "SHIFT", "S")) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Screenshot, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (bn) "স্ক্রিনশট" else "Snip", fontSize = 12.sp)
                }
            }

            if (activeVoiceLang != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFFDC2626).copy(alpha = 0.14f)
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "● $voiceStatusText",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFEF4444),
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (lastVoiceHeard.isNotBlank()) lastVoiceHeard
                                else if (bn) "কথা বললেই সরাসরি ল্যাপটপে টাইপ হবে…"
                                else "Speak naturally — phrases go straight to PC…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2
                            )
                        }
                        Button(
                            onClick = {
                                activeVoiceLang = null
                                voiceStatusText = ""
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFDC2626),
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(if (bn) "বন্ধ করুন" else "Stop", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (state.lastPcClipboard.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = state.lastPcClipboard.take(45),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.weight(1f),
                        maxLines = 1
                    )
                    TextButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("PC Connector", state.lastPcClipboard))
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(if (bn) "কপি নিন" else "Copy", fontSize = 11.sp)
                    }
                }
            }

            // 4. Big Translucent Touchpad (pointer X/Y NEVER reversed by left-handed mode!)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(355.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(padSurfaceColor)
                    .border(1.5.dp, padBorderColor, RoundedCornerShape(20.dp))
                    .pointerInput(state.pointerSensitivity) {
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

            // Physical Left / Right click buttons (Left-Handed mode ONLY swaps these two buttons!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val firstButton = if (state.leftHandedMouse) "right" else "left"
                val secondButton = if (state.leftHandedMouse) "left" else "right"
                val firstLabel = if (state.leftHandedMouse) stringResource(R.string.right_click) else stringResource(R.string.left_click)
                val secondLabel = if (state.leftHandedMouse) stringResource(R.string.left_click) else stringResource(R.string.right_click)

                OutlinedButton(
                    onClick = { client.sendMouseButton(firstButton, "click") },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Text(firstLabel, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = { client.sendMouseButton(secondButton, "click") },
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Text(secondLabel, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            // FIXED GRAPHICS TABLET PAD (no parent scroll conflict, exact aspect ratio, NO jump-to-center on pen lift!)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = {
                        if (strokePaths.isNotEmpty()) strokePaths.removeAt(strokePaths.lastIndex)
                        client.sendKeyCombo(listOf("CTRL", "Z"))
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) { Text(if (bn) "Undo" else "Undo", fontSize = 12.sp, maxLines = 1) }
                OutlinedButton(
                    onClick = { client.sendKeyCombo(listOf("CTRL", "Y")) },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) { Text(if (bn) "Redo" else "Redo", fontSize = 12.sp, maxLines = 1) }
                OutlinedButton(
                    onClick = { client.sendKeyEvent("B") },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) { Text(if (bn) "ব্রাশ" else "Brush", fontSize = 12.sp, maxLines = 1) }
                OutlinedButton(
                    onClick = { client.sendKeyEvent("E") },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) { Text(if (bn) "ইরেজার" else "Erase", fontSize = 12.sp, maxLines = 1) }
                OutlinedButton(
                    onClick = {
                        strokePaths.clear()
                        activeStroke = emptyList()
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) { Text(if (bn) "মুছুন" else "Clear", fontSize = 12.sp, maxLines = 1) }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (tabletWideAspect) {
                        if (bn) "ম্যাপ: ১৬:৯ (ল্যাপটপের মতো সঠিক মাপ)" else "Map: 16:9 (accurate laptop ratio)"
                    } else {
                        if (bn) "ম্যাপ: বড় পুরো প্যাড" else "Map: Full Tall Pad"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = {
                        tabletWideAspect = !tabletWideAspect
                        strokePaths.clear()
                        activeStroke = emptyList()
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        if (tabletWideAspect) (if (bn) "বড় করুন" else "Tall Pad") else "16:9 Fit",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            val glowLine = Color(0xFF38BDF8)
            val coreLine = MaterialTheme.colorScheme.primary
            val tabletBoxMod = if (tabletWideAspect) {
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
            } else {
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
            }
            Box(
                modifier = tabletBoxMod
                    .clip(RoundedCornerShape(20.dp))
                    .background(padSurfaceColor)
                    .border(1.5.dp, padBorderColor, RoundedCornerShape(20.dp))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            val startPos = down.position
                            val startX = (startPos.x / size.width).coerceIn(0f, 1f)
                            val startY = (startPos.y / size.height).coerceIn(0f, 1f)
                            lastNormX = startX
                            lastNormY = startY
                            val current = mutableListOf(startPos)
                            activeStroke = current.toList()
                            client.sendTabletPointer(startX, startY, "down")

                            val pointerId = down.id
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    val endPos = change.position
                                    val endX = (endPos.x / size.width).coerceIn(0f, 1f)
                                    val endY = (endPos.y / size.height).coerceIn(0f, 1f)
                                    lastNormX = endX
                                    lastNormY = endY
                                    break
                                }
                                change.consume()
                                val pos = change.position
                                val nx = (pos.x / size.width).coerceIn(0f, 1f)
                                val ny = (pos.y / size.height).coerceIn(0f, 1f)
                                lastNormX = nx
                                lastNormY = ny
                                current.add(pos)
                                activeStroke = current.toList()
                                client.sendTabletPointer(nx, ny, "move")
                            }

                            if (current.isNotEmpty()) {
                                strokePaths.add(current.toList())
                            }
                            activeStroke = emptyList()
                            // Release RIGHT where the pen lifted (never teleport to 0.5, 0.5!)
                            client.sendTabletPointer(lastNormX, lastNormY, "up")
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val step = 36.dp.toPx()
                    var gx = step
                    while (gx < size.width) {
                        var gy = step
                        while (gy < size.height) {
                            drawCircle(color = dotColor, radius = 1.4.dp.toPx(), center = Offset(gx, gy))
                            gy += step
                        }
                        gx += step
                    }
                    fun drawPathStroke(pts: List<Offset>) {
                        if (pts.size == 1) {
                            drawCircle(coreLine, radius = 3.2f, center = pts[0])
                            return
                        }
                        for (i in 1 until pts.size) {
                            val a = pts[i - 1]
                            val b = pts[i]
                            drawLine(glowLine.copy(alpha = 0.25f), a, b, strokeWidth = 10f, cap = StrokeCap.Round)
                            drawLine(coreLine, a, b, strokeWidth = 4.6f, cap = StrokeCap.Round)
                        }
                    }
                    strokePaths.forEach { drawPathStroke(it) }
                    if (activeStroke.isNotEmpty()) drawPathStroke(activeStroke)
                }
                if (strokePaths.isEmpty() && activeStroke.isEmpty()) {
                    Text(
                        text = if (bn) "এখানে আঁকুন — সরাসরি PC-তে Paint / Photoshop / Krita-তে আঁকা হবে"
                        else "Draw here — maps accurately to your PC screen",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(16.dp)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { client.sendMouseButton("right", "click") },
                    modifier = Modifier.weight(1f)
                ) { Text(if (bn) "রাইট ক্লিক" else "Right Click", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { client.sendKeyCombo(listOf("CTRL", "S")) },
                    modifier = Modifier.weight(1f)
                ) { Text(if (bn) "সেভ (Ctrl+S)" else "Save (Ctrl+S)", fontSize = 12.sp) }
            }
            Text(
                text = if (bn) "মাউস প্যাডে ফিরতে উপরের (⋮) মেনুতে চাপ দিন।"
                else "Tap the top-right (⋮) menu to switch back to Mouse Pad.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}
