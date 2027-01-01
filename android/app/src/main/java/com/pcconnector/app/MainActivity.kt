package com.pcconnector.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Laptop
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.pcconnector.app.ui.ConnectScreen
import com.pcconnector.app.ui.ConnectionPhase
import com.pcconnector.app.ui.FilesScreen
import com.pcconnector.app.ui.InputScreen
import com.pcconnector.app.ui.MainViewModel
import com.pcconnector.app.ui.MoreScreen
import com.pcconnector.app.ui.RemoteScreen
import com.pcconnector.app.ui.theme.PcConnectorTheme
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
        handleIncomingShareIntent(intent)

        setContent {
            val state by viewModel.state.collectAsState()

            val localizedContext = remember(state.language) {
                val locale = Locale(state.language)
                Locale.setDefault(locale)
                val config = Configuration(resources.configuration)
                config.setLocale(locale)
                createConfigurationContext(config)
            }

            CompositionLocalProvider(LocalContext provides localizedContext) {
                PcConnectorTheme(themeMode = state.themeMode) {
                    Scaffold(
                        bottomBar = {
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
                                    onClick = { viewModel.selectTab(3) },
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
                    ) { innerPadding ->
                        Box(modifier = Modifier.padding(innerPadding)) {
                            when (state.activeTab) {
                                0 -> ConnectScreen(
                                    state = state,
                                    onScan = viewModel::scanNetwork,
                                    onManualIpChange = viewModel::updateManualIp,
                                    onConnectManual = viewModel::connectToManualIp,
                                    onConnectDiscovered = viewModel::connectToDiscovered,
                                    onConnectTrusted = viewModel::connectToTrusted,
                                    onSubmitPairing = viewModel::submitPairing,
                                    onDisconnect = viewModel::disconnect
                                )

                                1 -> InputScreen(
                                    state = state,
                                    client = viewModel.client,
                                    onLeftHandedChange = viewModel::setLeftHandedMouse,
                                    onSensitivityChange = viewModel::setPointerSensitivity
                                )

                                2 -> FilesScreen(
                                    state = state,
                                    onStageFile = { uri -> viewModel.stageFile(uri, fromShare = false) },
                                    onRemoveStaged = viewModel::removeStagedFile,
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

                                3 -> RemoteScreen(
                                    state = state,
                                    client = viewModel.client,
                                    onAddCustomShortcut = viewModel::addCustomShortcut,
                                    onRemoveCustomShortcut = viewModel::removeCustomShortcut,
                                    onPowerConfirmed = viewModel::sendPowerConfirmed
                                )

                                else -> MoreScreen(
                                    state = state,
                                    onLanguageChange = viewModel::setLanguage,
                                    onThemeChange = viewModel::setThemeMode,
                                    onForgetPc = viewModel::forgetPc,
                                    onCheckForUpdates = { viewModel.checkForUpdates(notifyIfFound = true) }
                                )
                            }
                        }
                    }
                }
            }
        }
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
