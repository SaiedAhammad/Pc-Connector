package com.pcconnector.app

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Laptop
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.pcconnector.app.core.PhoneCameraMicStreamer
import com.pcconnector.app.ui.AccountLoginDialog
import com.pcconnector.app.ui.AppGuides
import com.pcconnector.app.ui.BannedAccessScreen
import com.pcconnector.app.ui.ConnectScreen
import com.pcconnector.app.ui.ConnectionPhase
import com.pcconnector.app.ui.FilesScreen
import com.pcconnector.app.ui.FullscreenGamepadOverlay
import com.pcconnector.app.ui.FullscreenRemoteOverlay
import com.pcconnector.app.ui.InputScreen
import com.pcconnector.app.ui.MainViewModel
import com.pcconnector.app.ui.MoreScreen
import com.pcconnector.app.ui.SectionGuideDialog
import com.pcconnector.app.ui.TabInfoBar
import com.pcconnector.app.ui.ToolsScreen
import com.pcconnector.app.ui.WelcomeGuideDialog
import com.pcconnector.app.ui.theme.PcConnectorTheme
import java.util.Locale

class MainActivity : FragmentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private lateinit var camMicStreamer: PhoneCameraMicStreamer
    private var pendingMediaPermissionAction: (() -> Unit)? = null

    // Launched directly on MainActivity so localized Context never breaks ActivityResultRegistry!
    private val filePickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        uris.forEach { uri -> viewModel.stageFile(uri, fromShare = false) }
    }

    private val qrScannerLauncher = registerForActivityResult(ScanContract()) { result ->
        val contents = result.contents
        if (!contents.isNullOrBlank()) {
            viewModel.connectFromQrScan(contents)
        }
    }

    private val mediaPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val allOk = grants.values.all { it }
        if (allOk) {
            pendingMediaPermissionAction?.invoke()
        }
        pendingMediaPermissionAction = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        camMicStreamer = PhoneCameraMicStreamer(applicationContext)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
        handleIncomingShareIntent(intent)

        setContent {
            val state by viewModel.state.collectAsState()
            var selectedTool by remember { mutableStateOf<String?>(null) }
            var showWelcomeGuide by remember { mutableStateOf(!viewModel.store.hasSeenWelcomeGuide) }
            var activeGuideKey by remember { mutableStateOf<String?>(null) }
            var showLoginDialog by remember { mutableStateOf(false) }
            var loginDismissedThisSession by remember { mutableStateOf(false) }
            var savedUserEmail by remember { mutableStateOf(viewModel.store.userEmail) }
            var savedUserName by remember { mutableStateOf(viewModel.store.userName) }

            // Auto-prompt Login Confirmation when phone connects to PC if not yet registered
            LaunchedEffect(state.phase, showWelcomeGuide) {
                if (state.phase == ConnectionPhase.AUTHENTICATED &&
                    !viewModel.store.userAccountConfirmed &&
                    !loginDismissedThisSession &&
                    !showWelcomeGuide
                ) {
                    showLoginDialog = true
                }
            }

            val localizedContext = remember(state.language) {
                val locale = Locale(state.language)
                Locale.setDefault(locale)
                val config = Configuration(resources.configuration)
                config.setLocale(locale)
                createConfigurationContext(config)
            }

            // Show each tab's Bangla instruction popup once the first time user enters it
            val currentGuideKey = when (state.activeTab) {
                0 -> "connect"
                1 -> "input"
                2 -> "files"
                3 -> "tools"
                else -> "settings"
            }

            LaunchedEffect(currentGuideKey, showWelcomeGuide) {
                if (!showWelcomeGuide && !viewModel.store.hasSeenTabGuide(currentGuideKey)) {
                    activeGuideKey = currentGuideKey
                }
            }

            // Show the Fingerprint Wake guide popup once automatically right after pairing/connecting (same style as all other tab guides)
            LaunchedEffect(state.phase, showWelcomeGuide, showLoginDialog, activeGuideKey) {
                if (state.phase == ConnectionPhase.AUTHENTICATED &&
                    !showWelcomeGuide &&
                    !showLoginDialog &&
                    activeGuideKey == null &&
                    !viewModel.store.hasSeenTabGuide("fingerprint_wake") &&
                    (viewModel.store.userAccountConfirmed || loginDismissedThisSession)
                ) {
                    activeGuideKey = "fingerprint_wake"
                }
            }

            // Auto-rotate to landscape and hide system bars for fullscreen remote / gamepad
            LaunchedEffect(state.fullscreenMode) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                if (state.fullscreenMode.isNotEmpty()) {
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }

            // Hierarchical Android Back button handling (minimizes to background when connected — NEVER drops LAN!)
            val keepInBackgroundOnBack = state.activeTab == 0 && (
                state.phase == ConnectionPhase.AUTHENTICATED ||
                    state.phase == ConnectionPhase.CONNECTING ||
                    state.phase == ConnectionPhase.WAITING_ACCEPT
                )
            BackHandler(
                enabled = state.fullscreenMode.isNotEmpty() ||
                    showWelcomeGuide ||
                    activeGuideKey != null ||
                    showLoginDialog ||
                    (state.activeTab == 3 && selectedTool != null) ||
                    state.activeTab != 0 ||
                    keepInBackgroundOnBack
            ) {
                when {
                    state.fullscreenMode.isNotEmpty() -> viewModel.setFullscreenMode("")
                    showWelcomeGuide -> {
                        viewModel.store.hasSeenWelcomeGuide = true
                        showWelcomeGuide = false
                    }
                    activeGuideKey != null -> {
                        val key = activeGuideKey
                        if (key != null) viewModel.store.markTabGuideSeen(key)
                        activeGuideKey = null
                    }
                    showLoginDialog -> {
                        loginDismissedThisSession = true
                        showLoginDialog = false
                    }
                    state.activeTab == 3 && selectedTool != null -> selectedTool = null
                    state.activeTab != 0 -> viewModel.selectTab(0)
                    keepInBackgroundOnBack -> moveTaskToBack(true)
                }
            }

            // Explicitly keep ActivityResultRegistry & BackPressedDispatcher intact under localizedContext
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalActivityResultRegistryOwner provides this@MainActivity,
                LocalOnBackPressedDispatcherOwner provides this@MainActivity
            ) {
                PcConnectorTheme(themeMode = state.themeMode) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Scaffold(
                            bottomBar = {
                                if (state.fullscreenMode.isEmpty()) {
                                    NavigationBar {
                                        NavigationBarItem(
                                            selected = state.activeTab == 0,
                                            onClick = { viewModel.selectTab(0) },
                                            icon = { Icon(Icons.Default.Laptop, contentDescription = null) },
                                            label = { Text(stringResource(R.string.tab_connect)) }
                                        )
                                        NavigationBarItem(
                                            selected = state.activeTab == 1,
                                            onClick = { viewModel.selectTab(1) },
                                            icon = { Icon(Icons.Default.Mouse, contentDescription = null) },
                                            label = { Text(stringResource(R.string.tab_input)) }
                                        )
                                        NavigationBarItem(
                                            selected = state.activeTab == 2,
                                            onClick = { viewModel.selectTab(2) },
                                            icon = { Icon(Icons.Default.Folder, contentDescription = null) },
                                            label = { Text(stringResource(R.string.tab_files)) }
                                        )
                                        NavigationBarItem(
                                            selected = state.activeTab == 3,
                                            onClick = {
                                                if (state.activeTab == 3) {
                                                    selectedTool = null
                                                } else {
                                                    viewModel.selectTab(3)
                                                }
                                            },
                                            icon = { Icon(Icons.Default.Tv, contentDescription = null) },
                                            label = { Text(stringResource(R.string.tab_remote)) }
                                        )
                                        NavigationBarItem(
                                            selected = state.activeTab == 4,
                                            onClick = { viewModel.selectTab(4) },
                                            icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                                            label = { Text(stringResource(R.string.tab_more)) }
                                        )
                                    }
                                }
                            }
                        ) { innerPadding ->
                            val bn = state.language == "bn"
                            val currentBarTitle = when (currentGuideKey) {
                                "connect" -> if (bn) "কানেক্ট" else "Connect"
                                "files" -> if (bn) "ফাইলস ও Bubble Drop" else "Files & Bubble Drop"
                                "tools" -> if (bn) "টুলস ও স্ট্রিম" else "Tools & Streams"
                                else -> if (bn) "সেটিংস ও নির্মাতা" else "Settings & Creator"
                            }

                            Column(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
                                // InputScreen renders its own integrated Header + Info + 3-dot Menu
                                if (state.activeTab != 1) {
                                    TabInfoBar(
                                        title = currentBarTitle,
                                        bn = bn,
                                        onInfoClick = { activeGuideKey = currentGuideKey }
                                    )
                                }
                                Box(modifier = Modifier.weight(1f)) {
                                    when (state.activeTab) {
                                        0 -> ConnectScreen(
                                            state = state,
                                            client = viewModel.client,
                                            onScan = { viewModel.scanNetwork(autoConnectIfTrusted = false) },
                                            onScanQr = ::launchQrScanner,
                                            onManualIpChange = viewModel::updateManualIp,
                                            onConnectManual = viewModel::connectToManualIp,
                                            onConnectDiscovered = viewModel::connectToDiscovered,
                                            onConnectTrusted = viewModel::connectToTrusted,
                                            onSubmitPairing = viewModel::submitPairing,
                                            onAddCustomShortcut = viewModel::addCustomShortcut,
                                            onRemoveCustomShortcut = viewModel::removeCustomShortcut,
                                            onPowerConfirmed = viewModel::sendPowerConfirmed,
                                            onWakeTrusted = viewModel::wakePcWithLan,
                                            onUpdateTrustedMac = viewModel::updateTrustedPcMac,
                                            hasSeenWakeGuide = { viewModel.store.hasSeenTabGuide("fingerprint_wake") },
                                            onOpenWakeGuide = { activeGuideKey = "fingerprint_wake" },
                                            onDisconnect = viewModel::disconnect
                                        )

                                        1 -> InputScreen(
                                            state = state,
                                            client = viewModel.client,
                                            onLeftHandedChange = viewModel::setLeftHandedMouse,
                                            onSensitivityChange = viewModel::setPointerSensitivity,
                                            onOpenGuide = { activeGuideKey = "input" }
                                        )

                                        2 -> FilesScreen(
                                            state = state,
                                            onPickFiles = {
                                                runCatching { filePickerLauncher.launch(arrayOf("*/*")) }
                                            },
                                            onRemoveStaged = viewModel::removeStagedFile,
                                            onClearAllStaged = viewModel::clearAllStagedFiles,
                                            onSendFileNow = { file -> viewModel.sendStagedFile(file, "manual") },
                                            onBubblePreview = viewModel::sendBubblePreview,
                                            onBubbleCommit = viewModel::commitBubbleDrop,
                                            onBubbleCancel = viewModel::cancelBubbleDrop,
                                            onSendNote = viewModel::sendNote,
                                            onRefreshPcFiles = { viewModel.refreshPcFiles() },
                                            onPullPcFile = viewModel::pullPcFile,
                                            onCreateGuestLink = viewModel::createGuestLinkForPcFile,
                                            onRevokeGuestLink = viewModel::revokeGuestLink
                                        )

                                        3 -> ToolsScreen(
                                            state = state,
                                            client = viewModel.client,
                                            store = viewModel.store,
                                            camMicStreamer = camMicStreamer,
                                            selectedTool = selectedTool,
                                            onSelectTool = { selectedTool = it },
                                            onRequestMediaPermissions = ::ensureCameraAndMicPermissions,
                                            onToggleAudio = viewModel::toggleAudioStream,
                                            onMutePcChange = viewModel::setMutePcWhileStreaming,
                                            onToggleScreen = viewModel::toggleScreenStream,
                                            onEnterFullscreen = viewModel::setFullscreenMode,
                                            onRefreshStats = viewModel::refreshSysStats
                                        )

                                        else -> MoreScreen(
                                            state = state,
                                            userEmail = savedUserEmail,
                                            userName = savedUserName,
                                            onEditAccount = { showLoginDialog = true },
                                            onLanguageChange = viewModel::setLanguage,
                                            onThemeChange = viewModel::setThemeMode,
                                            onForgetPc = viewModel::forgetPc,
                                            onCheckForUpdates = { viewModel.checkForUpdates(notifyIfFound = true) },
                                            onOpenGuide = { key -> activeGuideKey = key },
                                            onResetGuides = {
                                                viewModel.store.resetAllGuides()
                                                showWelcomeGuide = true
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Account Login Confirmation Modal (auto-opens on connect; syncs live to Admin Panel)
                        if (showLoginDialog && !showWelcomeGuide && state.fullscreenMode.isEmpty() && !state.isBanned) {
                            AccountLoginDialog(
                                bn = state.language == "bn",
                                initialEmail = savedUserEmail,
                                initialName = savedUserName,
                                onConfirm = { email, fullName, _ ->
                                    savedUserEmail = email
                                    savedUserName = fullName
                                    showLoginDialog = false
                                    viewModel.confirmAccount(email, fullName)
                                },
                                onDismiss = {
                                    loginDismissedThisSession = true
                                    showLoginDialog = false
                                }
                            )
                        }

                        // First-launch Welcome Guide (with Saied Ahammad circular photo + Dua request)
                        if (showWelcomeGuide && state.fullscreenMode.isEmpty()) {
                            WelcomeGuideDialog(
                                bn = state.language == "bn",
                                onDismiss = {
                                    viewModel.store.hasSeenWelcomeGuide = true
                                    showWelcomeGuide = false
                                }
                            )
                        }

                        // Per-tab / Info-button Bangla Instruction Popup
                        val guideToShow = activeGuideKey
                        if (!showWelcomeGuide && guideToShow != null && state.fullscreenMode.isEmpty()) {
                            SectionGuideDialog(
                                section = AppGuides.byKey(guideToShow),
                                bn = state.language == "bn",
                                onDismiss = {
                                    viewModel.store.markTabGuideSeen(guideToShow)
                                    activeGuideKey = null
                                }
                            )
                        }

                        // Fullscreen Landscape Overlays
                        when (state.fullscreenMode) {
                            "screen" -> FullscreenRemoteOverlay(
                                state = state,
                                client = viewModel.client,
                                onStopStream = { viewModel.toggleScreenStream(false) },
                                onExit = { viewModel.setFullscreenMode("") }
                            )

                            "gamepad" -> FullscreenGamepadOverlay(
                                state = state,
                                client = viewModel.client,
                                store = viewModel.store,
                                onExit = { viewModel.setFullscreenMode("") }
                            )
                        }

                        // Floating animated Bubble Drop banner for incoming files from laptop
                        val bubble = state.incomingBubble
                        AnimatedVisibility(
                            visible = bubble != null && !state.isBanned,
                            enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
                            exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .statusBarsPadding()
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            if (bubble != null) {
                                val bn = state.language == "bn"
                                val accent = if (bubble.error) Color(0xFFEF4444) else if (bubble.done) Color(0xFF10B981) else Color(0xFF38BDF8)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(Color(0xF5071A33), Color(0xF50B2F59))
                                            )
                                        )
                                        .border(1.8.dp, accent, RoundedCornerShape(18.dp))
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CloudDownload,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = when {
                                                bubble.error -> if (bn) "ফাইল রিসিভ ব্যর্থ হয়েছে" else "File receive failed"
                                                bubble.done -> if (bn) "ল্যাপটপ থেকে ফাইল চলে এসেছে ✓" else "File received from laptop ✓"
                                                else -> if (bn) "ল্যাপটপ থেকে ফাইল আসছে…" else "Receiving from laptop…"
                                            },
                                            color = accent,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = bubble.fileName,
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(5.dp))
                                        LinearProgressIndicator(
                                            progress = { bubble.progress.coerceIn(0f, 1f) },
                                            color = accent,
                                            trackColor = Color(0x33FFFFFF),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(5.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                        )
                                        if (bubble.destination.isNotBlank()) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = bubble.destination,
                                                color = Color(0xFFBAE6FD),
                                                fontSize = 10.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Full-screen Ban Lock overlay (immediately blocks app when admin bans this Gmail)
                        if (state.isBanned) {
                            BannedAccessScreen(
                                bn = state.language == "bn",
                                bannedEmail = state.bannedEmail.ifBlank { viewModel.store.userEmail },
                                checking = state.checkingBan,
                                onRetryCheck = { viewModel.checkBanStatus() }
                            )
                        }
                    }
                }
            }
        }
    }

    private fun ensureCameraAndMicPermissions(onGranted: () -> Unit) {
        val needed = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            .filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isEmpty()) {
            onGranted()
        } else {
            pendingMediaPermissionAction = onGranted
            mediaPermissionLauncher.launch(needed.toTypedArray())
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.checkBanStatus()
        viewModel.tryAutoReconnectIfNeeded()
    }

    override fun onDestroy() {
        if (isFinishing && ::camMicStreamer.isInitialized) {
            camMicStreamer.stopAll()
        }
        super.onDestroy()
    }

    private fun launchQrScanner() {
        val options = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt(
                if (viewModel.state.value.language == "bn")
                    "ল্যাপটপের QR কোডের ওপর ক্যামেরা ধরুন"
                else
                    "Point camera at the QR code on your PC"
            )
            setBeepEnabled(true)
            setOrientationLocked(true)
        }
        runCatching { qrScannerLauncher.launch(options) }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (viewModel.state.value.phase == ConnectionPhase.AUTHENTICATED) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    viewModel.client.sendVolumeDelta(1)
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    viewModel.client.sendVolumeDelta(-1)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    @Suppress("DEPRECATION")
    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (streamUri != null) {
                    viewModel.stageFile(streamUri, fromShare = true)
                } else {
                    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                    if (!sharedText.isNullOrBlank()) {
                        viewModel.sendNote(sharedText)
                        viewModel.selectTab(2)
                    }
                }
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                uris?.forEach { uri -> viewModel.stageFile(uri, fromShare = true) }
            }
        }
    }
}
