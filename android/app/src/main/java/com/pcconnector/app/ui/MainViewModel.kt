package com.pcconnector.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import com.pcconnector.app.core.CloudAccessManager
import com.pcconnector.app.core.ConnectionEvent
import com.pcconnector.app.core.ConnectionKeepAliveService
import com.pcconnector.app.core.ConnectorClient
import com.pcconnector.app.core.DiscoveredPc
import com.pcconnector.app.core.DiscoveryClient
import com.pcconnector.app.core.PcFileEntry
import com.pcconnector.app.core.Protocol
import com.pcconnector.app.core.SecurityStore
import com.pcconnector.app.core.TransferItem
import com.pcconnector.app.core.TrustedPc
import com.pcconnector.app.core.UpdateChecker
import com.pcconnector.app.core.UpdateInfo
import com.pcconnector.app.core.WakeOnLanHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

data class IncomingBubbleUi(
    val id: String,
    val fileName: String,
    val progress: Float,
    val done: Boolean,
    val error: Boolean = false,
    val destination: String = ""
)

data class StagedFile(
    val id: String,
    val uri: Uri,
    val name: String,
    val size: Long,
    val mimeType: String,
    val fromShare: Boolean = false,
    val isSending: Boolean = false,
    val sendProgress: Float = 0f
)

enum class ConnectionPhase {
    DISCONNECTED,
    CONNECTING,
    NEEDS_PAIRING,
    WAITING_ACCEPT,
    AUTHENTICATED
}

data class MainUiState(
    val phase: ConnectionPhase = ConnectionPhase.DISCONNECTED,
    val isScanning: Boolean = false,
    val discoveredPcs: List<DiscoveredPc> = emptyList(),
    val trustedPcs: List<TrustedPc> = emptyList(),
    val manualIp: String = "",
    val activePcName: String = "",
    val activePcId: String = "",
    val activeIp: String = "",
    val activeFingerprint: String = "",
    val requiresPassword: Boolean = false,
    val statusMessage: String = "",
    val errorMessage: String = "",
    val leftHandedMouse: Boolean = false,
    val pointerSensitivity: Float = 1.5f,
    val language: String = "bn",
    val themeMode: String = "blue",
    val stagedFiles: List<StagedFile> = emptyList(),
    val transfers: List<TransferItem> = emptyList(),
    val pcPath: String = "",
    val pcFiles: List<PcFileEntry> = emptyList(),
    val receivedNotes: List<String> = emptyList(),
    val lastPcClipboard: String = "",
    val customShortcuts: List<Pair<String, List<String>>> = emptyList(),
    val guestLinkUrl: String = "",
    val guestLinkFileName: String = "",
    val guestLinkToken: String = "",
    val guestLinkExpiresAtMs: Long = 0L,
    val checkingUpdate: Boolean = false,
    val updateCheckedOnce: Boolean = false,
    val updateInfo: UpdateInfo? = null,
    // Items 11-15 Live State
    val pcCpuPercent: Double = 0.0,
    val pcRamUsedGb: Double = 0.0,
    val pcRamTotalGb: Double = 0.0,
    val pcDiskFreeGb: Double = 0.0,
    val audioStreaming: Boolean = false,
    val mutePcWhileStreaming: Boolean = true,
    val audioError: String = "",
    val bluetoothAudioActive: Boolean = false,
    val screenStreaming: Boolean = false,
    val screenFrameBytes: ByteArray? = null,
    val fullscreenMode: String = "", // "" | "screen" | "gamepad"
    val activeTab: Int = 0,
    val isBanned: Boolean = false,
    val checkingBan: Boolean = false,
    val bannedEmail: String = "",
    val incomingBubble: IncomingBubbleUi? = null
)

/**
 * Application-scoped session holder so pressing Home/Recents/Back or recreating MainActivity
 * NEVER disconnects an active LAN connection or triggers an unwanted reconnect!
 */
private object AppSessionHolder {
    @Volatile
    private var instance: AppSession? = null

    fun get(application: Application): AppSession {
        return instance ?: synchronized(this) {
            instance ?: AppSession(application).also { instance = it }
        }
    }
}

private class AppSession(private val app: Application) {
    val store = SecurityStore(app)
    private val discovery = DiscoveryClient(app)
    val client = ConnectorClient(app, store, ::handleConnectionEvent)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Keep reconnecting automatically until user explicitly clicks Disconnect (or gets banned)
    private var userManuallyDisconnected = false
    private var pendingQrAutoPin: String = ""
    private var autoScanFallbackUsed = false
    private var reconnectJob: Job? = null
    private var banMonitorJob: Job? = null
    private var hideBubbleJob: Job? = null

    private val _state = MutableStateFlow(
        MainUiState(
            manualIp = store.lastManualIp,
            trustedPcs = store.getTrustedPcs(),
            leftHandedMouse = store.leftHandedMouse,
            pointerSensitivity = store.pointerSensitivity,
            language = store.language,
            themeMode = if (store.themeMode == "system") "blue" else store.themeMode,
            customShortcuts = store.getCustomShortcuts(),
            isBanned = store.isBanned,
            bannedEmail = if (store.isBanned) store.userEmail else ""
        )
    )
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    init {
        ConnectionKeepAliveService.onDisconnectRequested = { disconnect() }
        if (!store.isBanned) {
            scanNetwork(autoConnectIfTrusted = true)
        }
        checkForUpdates(notifyIfFound = true)
        startBanMonitorLoop()
        checkBanStatus()
    }

    private fun startBanMonitorLoop() {
        banMonitorJob?.cancel()
        banMonitorJob = scope.launch {
            while (isActive) {
                delay(60_000L)
                if (store.userEmail.isNotBlank()) {
                    checkBanStatus()
                }
            }
        }
    }

    fun confirmAccount(email: String, fullName: String) {
        val cleanEmail = email.trim()
        val cleanName = fullName.trim()
        store.userEmail = cleanEmail
        store.userName = cleanName
        store.userAccountConfirmed = true
        sendNote("[User Login] $cleanName <$cleanEmail>")
        scope.launch {
            val res = CloudAccessManager.registerOrHeartbeat(cleanEmail, cleanName)
            if (res.banned) {
                applyBanLock(cleanEmail)
            } else if (store.isBanned) {
                clearBanLock()
            }
        }
    }

    fun checkBanStatus() {
        val email = store.userEmail.trim()
        if (email.isBlank() || _state.value.checkingBan) return
        _state.update { it.copy(checkingBan = true) }
        scope.launch {
            val banned = CloudAccessManager.checkIsBanned(email)
            _state.update { it.copy(checkingBan = false) }
            if (banned) {
                applyBanLock(email)
            } else if (store.isBanned || _state.value.isBanned) {
                clearBanLock()
            } else if (store.userAccountConfirmed) {
                CloudAccessManager.registerOrHeartbeat(email, store.userName)
            }
        }
    }

    private fun applyBanLock(email: String) {
        store.isBanned = true
        userManuallyDisconnected = true
        reconnectJob?.cancel()
        ConnectionKeepAliveService.stop(app)
        client.disconnect(silent = true)
        _state.update {
            it.copy(
                isBanned = true,
                bannedEmail = email,
                phase = ConnectionPhase.DISCONNECTED,
                audioStreaming = false,
                screenStreaming = false,
                screenFrameBytes = null,
                fullscreenMode = ""
            )
        }
    }

    private fun clearBanLock() {
        store.isBanned = false
        userManuallyDisconnected = false
        _state.update { it.copy(isBanned = false, bannedEmail = "") }
        if (store.getTrustedPcs().isNotEmpty()) {
            scanNetwork(autoConnectIfTrusted = true, fallbackToLastTrustedIp = true)
        }
    }

    private fun scheduleReconnectBackoff() {
        if (userManuallyDisconnected || store.isBanned) return
        if (store.getTrustedPcs().isEmpty()) return
        if (reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            val delaysMs = longArrayOf(4_000L, 8_000L, 15_000L, 30_000L)
            var attempt = 0
            while (isActive && !userManuallyDisconnected && !store.isBanned &&
                _state.value.phase == ConnectionPhase.DISCONNECTED
            ) {
                val waitMs = delaysMs[attempt.coerceAtMost(delaysMs.lastIndex)]
                delay(waitMs)
                if (userManuallyDisconnected || store.isBanned || _state.value.phase != ConnectionPhase.DISCONNECTED) {
                    break
                }
                scanNetwork(autoConnectIfTrusted = true, fallbackToLastTrustedIp = attempt == 0)
                attempt++
            }
        }
    }

    fun tryAutoReconnectIfNeeded() {
        if (userManuallyDisconnected || store.isBanned) return
        val phase = _state.value.phase
        if (phase == ConnectionPhase.AUTHENTICATED) {
            // Keep existing live background socket untouched — just verify with a light ping
            client.sendPingNow()
            return
        }
        if (phase != ConnectionPhase.DISCONNECTED) return
        if (store.getTrustedPcs().isEmpty()) return
        // Always scan LAN first so DHCP IP changes (phone hotspot / Wi-Fi) are picked up immediately!
        autoScanFallbackUsed = false
        scanNetwork(autoConnectIfTrusted = true, fallbackToLastTrustedIp = true)
    }

    fun checkForUpdates(notifyIfFound: Boolean = false) {
        if (_state.value.checkingUpdate) return
        _state.update { it.copy(checkingUpdate = true) }
        scope.launch {
            val info = UpdateChecker.check()
            _state.update {
                it.copy(
                    checkingUpdate = false,
                    updateCheckedOnce = true,
                    updateInfo = info
                )
            }
            if (notifyIfFound && info.hasUpdate) {
                UpdateChecker.showUpdateNotification(
                    app,
                    info,
                    isBangla = _state.value.language == "bn"
                )
            }
        }
    }

    fun selectTab(index: Int) {
        _state.update { it.copy(activeTab = index) }
        if (index == 2 && _state.value.phase == ConnectionPhase.AUTHENTICATED && _state.value.pcFiles.isEmpty()) {
            client.requestPcFiles("")
        }
    }

    fun updateManualIp(ip: String) {
        store.lastManualIp = ip
        _state.update { it.copy(manualIp = ip, errorMessage = "") }
    }

    fun scanNetwork(autoConnectIfTrusted: Boolean = false, fallbackToLastTrustedIp: Boolean = false) {
        if (_state.value.isScanning) return
        _state.update { it.copy(isScanning = true, errorMessage = "") }
        scope.launch {
            val found = discovery.discover(store.deviceId, store.deviceName)
            // Keep saved trusted PC IPs automatically synced with the latest live LAN IP
            val trustedList = store.getTrustedPcs()
            var updatedTrusted = false
            var latestManualIp = _state.value.manualIp
            for (pc in found) {
                val match = trustedList.firstOrNull { it.pcId == pc.pcId }
                val newMac = pc.macAddress.ifBlank { match?.macAddress.orEmpty() }
                if (match != null && (match.lastIp != pc.ip || match.macAddress != newMac)) {
                    store.saveTrustedPc(
                        match.copy(
                            lastIp = pc.ip,
                            pcName = pc.pcName,
                            tlsPort = pc.tlsPort,
                            macAddress = newMac
                        )
                    )
                    store.lastManualIp = pc.ip
                    latestManualIp = pc.ip
                    updatedTrusted = true
                }
            }
            _state.update {
                it.copy(
                    isScanning = false,
                    discoveredPcs = found,
                    manualIp = latestManualIp,
                    trustedPcs = if (updatedTrusted) store.getTrustedPcs() else it.trustedPcs
                )
            }

            if (autoConnectIfTrusted && !userManuallyDisconnected && _state.value.phase == ConnectionPhase.DISCONNECTED) {
                val trustedIds = store.getTrustedPcs().map { it.pcId }.toSet()
                val match = found.firstOrNull { it.pcId in trustedIds }
                if (match != null) {
                    autoScanFallbackUsed = false
                    connectToDiscovered(match)
                } else if (fallbackToLastTrustedIp) {
                    val lastTrusted = store.getTrustedPcs().firstOrNull()
                    if (lastTrusted != null) {
                        autoScanFallbackUsed = true
                        connectToTrusted(lastTrusted)
                    }
                }
            }
        }
    }

    fun connectFromQrScan(qrRaw: String) {
        try {
            val qr = JSONObject(qrRaw.trim())
            val ips = qr.optJSONArray("ips")
            val ip = if (ips != null && ips.length() > 0) ips.optString(0) else qr.optString("ip", "")
            val port = qr.optInt("tlsPort", Protocol.TLS_PORT)
            val pin = qr.optString("pin", "")
            val fp = qr.optString("fingerprint", "")
            val pcId = qr.optString("pcId", "")
            val pcName = qr.optString("pcName", ip)

            if (ip.isBlank()) {
                val bn = _state.value.language == "bn"
                _state.update {
                    it.copy(
                        errorMessage = if (bn) "QR কোডে সঠিক PC IP পাওয়া যায়নি।"
                        else "QR code does not contain a valid PC IP."
                    )
                }
                return
            }

            userManuallyDisconnected = false
            pendingQrAutoPin = pin
            store.lastManualIp = ip
            _state.update {
                it.copy(
                    phase = ConnectionPhase.CONNECTING,
                    manualIp = ip,
                    activePcId = pcId,
                    activePcName = pcName,
                    activeIp = ip,
                    activeFingerprint = fp,
                    errorMessage = "",
                    statusMessage = ""
                )
            }
            client.connect(ip, port, expectedFingerprint = fp.ifBlank { null })
        } catch (_: Exception) {
            val bn = _state.value.language == "bn"
            _state.update {
                it.copy(
                    errorMessage = if (bn) "QR কোডের তথ্য সঠিক নয়। ল্যাপটপের নতুন QR স্ক্যান করুন।"
                    else "Invalid QR code format."
                )
            }
        }
    }

    fun connectToDiscovered(pc: DiscoveredPc) {
        userManuallyDisconnected = false
        pendingQrAutoPin = ""
        val trusted = store.getTrustedPcById(pc.pcId)
        _state.update {
            it.copy(
                phase = ConnectionPhase.CONNECTING,
                activePcId = pc.pcId,
                activePcName = pc.pcName,
                activeIp = pc.ip,
                activeFingerprint = pc.fingerprint,
                requiresPassword = pc.requiresPassword,
                errorMessage = "",
                statusMessage = ""
            )
        }
        client.connect(pc.ip, pc.tlsPort, expectedFingerprint = trusted?.fingerprint ?: pc.fingerprint)
    }

    fun connectToManualIp(ipRaw: String) {
        val ip = ipRaw.trim()
        if (ip.isBlank()) return
        userManuallyDisconnected = false
        pendingQrAutoPin = ""
        store.lastManualIp = ip
        val trusted = store.getTrustedPcByIp(ip)
        _state.update {
            it.copy(
                phase = ConnectionPhase.CONNECTING,
                activeIp = ip,
                activePcName = trusted?.pcName ?: ip,
                errorMessage = "",
                statusMessage = ""
            )
        }
        client.connect(ip, trusted?.tlsPort ?: Protocol.TLS_PORT, expectedFingerprint = trusted?.fingerprint)
    }

    fun connectToTrusted(pc: TrustedPc) {
        userManuallyDisconnected = false
        pendingQrAutoPin = ""
        _state.update {
            it.copy(
                phase = ConnectionPhase.CONNECTING,
                activePcId = pc.pcId,
                activePcName = pc.pcName,
                activeIp = pc.lastIp,
                activeFingerprint = pc.fingerprint,
                errorMessage = "",
                statusMessage = ""
            )
        }
        client.connect(pc.lastIp, pc.tlsPort, expectedFingerprint = pc.fingerprint)
    }

    fun submitPairing(pin: String, password: String, qrJsonRaw: String) {
        var finalPin = pin.trim()
        var finalPassword = password
        var method = if (finalPin.isNotBlank()) "pin" else "password"

        if (qrJsonRaw.isNotBlank()) {
            try {
                val qr = JSONObject(qrJsonRaw.trim())
                if (qr.has("pin")) finalPin = qr.optString("pin")
                if (qr.has("password")) finalPassword = qr.optString("password")
                method = "qr"
            } catch (_: Exception) {
                val bn = _state.value.language == "bn"
                _state.update {
                    it.copy(
                        errorMessage = if (bn) "QR JSON সঠিক নয়।" else "Invalid QR JSON format."
                    )
                }
                return
            }
        }
        _state.update { it.copy(errorMessage = "") }
        client.sendPairRequest(finalPin, finalPassword, method)
    }

    fun disconnect() {
        userManuallyDisconnected = true
        reconnectJob?.cancel()
        pendingQrAutoPin = ""
        ConnectionKeepAliveService.stop(app)
        client.disconnect(silent = true)
        _state.update {
            it.copy(
                phase = ConnectionPhase.DISCONNECTED,
                statusMessage = "",
                errorMessage = "",
                audioStreaming = false,
                audioError = "",
                screenStreaming = false,
                screenFrameBytes = null,
                fullscreenMode = ""
            )
        }
    }

    fun forgetPc(pcId: String) {
        store.removeTrustedPc(pcId)
        _state.update { it.copy(trustedPcs = store.getTrustedPcs()) }
    }

    fun updateTrustedPcMac(pcId: String, rawMac: String, onDone: (Boolean) -> Unit = {}) {
        val normalized = WakeOnLanHelper.normalizeMac(rawMac)
        if (normalized.isBlank()) {
            onDone(false)
            return
        }
        val existing = store.getTrustedPcById(pcId) ?: run {
            onDone(false)
            return
        }
        store.saveTrustedPc(existing.copy(macAddress = normalized))
        _state.update { it.copy(trustedPcs = store.getTrustedPcs()) }
        onDone(true)
    }

    fun wakePcWithLan(pc: TrustedPc, onResult: (Boolean) -> Unit) {
        userManuallyDisconnected = false
        scope.launch {
            val ok = WakeOnLanHelper.sendMagicPacket(pc.macAddress, pc.lastIp)
            onResult(ok)
            if (ok) {
                delay(1_200L)
                if (!userManuallyDisconnected && _state.value.phase == ConnectionPhase.DISCONNECTED) {
                    scanNetwork(autoConnectIfTrusted = true, fallbackToLastTrustedIp = true)
                    scheduleReconnectBackoff()
                }
            }
        }
    }

    fun setLeftHandedMouse(enabled: Boolean) {
        store.leftHandedMouse = enabled
        _state.update { it.copy(leftHandedMouse = enabled) }
    }

    fun setPointerSensitivity(value: Float) {
        store.pointerSensitivity = value
        _state.update { it.copy(pointerSensitivity = value) }
    }

    fun setLanguage(lang: String) {
        store.language = lang
        _state.update { it.copy(language = lang) }
    }

    fun setThemeMode(mode: String) {
        store.themeMode = mode
        _state.update { it.copy(themeMode = mode) }
    }

    fun stageFile(uri: Uri, fromShare: Boolean = false) {
        val meta = client.resolveUriMetadata(uri)
        val item = StagedFile(
            id = UUID.randomUUID().toString(),
            uri = uri,
            name = meta.first,
            size = meta.second,
            mimeType = meta.third,
            fromShare = fromShare
        )
        _state.update { st ->
            st.copy(
                stagedFiles = listOf(item) + st.stagedFiles.filterNot { it.uri == uri },
                activeTab = if (fromShare) 2 else st.activeTab
            )
        }
    }

    fun removeStagedFile(id: String) {
        _state.update { st -> st.copy(stagedFiles = st.stagedFiles.filterNot { it.id == id }) }
    }

    fun clearAllStagedFiles() {
        _state.update { st -> st.copy(stagedFiles = st.stagedFiles.filter { it.isSending }) }
    }

    fun sendStagedFile(file: StagedFile, origin: String = "manual") {
        if (file.isSending) return
        _state.update { st ->
            st.copy(
                stagedFiles = st.stagedFiles.map {
                    if (it.id == file.id) it.copy(isSending = true, sendProgress = 0.02f) else it
                }
            )
        }
        client.sendFile(file.uri, origin = origin, transferIdOverride = file.id)
    }

    fun sendBubblePreview(file: StagedFile, edge: String, progress: Float) {
        client.sendBubblePreview(file.id, file.name, file.size, file.mimeType, edge, progress)
    }

    fun commitBubbleDrop(file: StagedFile) {
        if (file.isSending) return
        client.sendBubbleCommit(file.id)
        _state.update { st ->
            st.copy(
                stagedFiles = st.stagedFiles.map {
                    if (it.id == file.id) it.copy(isSending = true, sendProgress = 0.02f) else it
                }
            )
        }
        client.sendFile(file.uri, origin = "bubble_drop", transferIdOverride = file.id)
    }

    fun cancelBubbleDrop(file: StagedFile) {
        client.sendBubbleCancel(file.id)
    }

    fun sendNote(text: String) {
        if (text.isBlank()) return
        client.sendNote(text)
    }

    fun refreshPcFiles(path: String = _state.value.pcPath) {
        client.requestPcFiles(path)
    }

    fun pullPcFile(entry: PcFileEntry) {
        if (entry.isDir) {
            client.requestPcFiles(entry.fullPath)
        } else {
            client.requestPullPcFile(entry.fullPath)
        }
    }

    fun addCustomShortcut(label: String, keys: List<String>) {
        val updated = _state.value.customShortcuts + (label to keys)
        store.saveCustomShortcuts(updated)
        _state.update { it.copy(customShortcuts = updated) }
    }

    fun removeCustomShortcut(index: Int) {
        val current = _state.value.customShortcuts.toMutableList()
        if (index in current.indices) {
            current.removeAt(index)
            store.saveCustomShortcuts(current)
            _state.update { it.copy(customShortcuts = current) }
        }
    }

    fun createGuestLinkForPcFile(entry: PcFileEntry) {
        if (!entry.isDir) {
            client.createGuestLink(entry.fullPath, 10)
        }
    }

    fun revokeGuestLink() {
        val tok = _state.value.guestLinkToken
        if (tok.isNotBlank()) {
            client.revokeGuestLink(tok)
        }
        _state.update {
            it.copy(guestLinkUrl = "", guestLinkFileName = "", guestLinkToken = "", guestLinkExpiresAtMs = 0L)
        }
    }

    fun sendPowerConfirmed(action: String) {
        client.sendPowerAction(action, confirmed = true)
    }

    fun toggleAudioStream(enabled: Boolean) {
        val bt = client.isBluetoothAudioConnected()
        _state.update {
            it.copy(
                audioStreaming = enabled,
                audioError = "",
                bluetoothAudioActive = bt
            )
        }
        client.setAudioStreaming(enabled, mutePc = _state.value.mutePcWhileStreaming)
        if (enabled && client.audioLastError.isNotBlank()) {
            _state.update { it.copy(audioError = client.audioLastError) }
        }
    }

    fun setMutePcWhileStreaming(mute: Boolean) {
        _state.update { it.copy(mutePcWhileStreaming = mute) }
        if (_state.value.audioStreaming) {
            client.setAudioStreaming(true, mutePc = mute)
        }
    }

    fun toggleScreenStream(enabled: Boolean) {
        _state.update {
            it.copy(
                screenStreaming = enabled,
                screenFrameBytes = if (enabled) it.screenFrameBytes else null,
                fullscreenMode = if (!enabled && it.fullscreenMode == "screen") "" else it.fullscreenMode
            )
        }
        client.setScreenStreaming(enabled)
    }

    fun setFullscreenMode(mode: String) {
        if (mode == "screen" && !_state.value.screenStreaming && _state.value.phase == ConnectionPhase.AUTHENTICATED) {
            _state.update { it.copy(screenStreaming = true, fullscreenMode = mode) }
            client.setScreenStreaming(true)
        } else {
            _state.update { it.copy(fullscreenMode = mode) }
        }
    }

    fun refreshSysStats() {
        _state.update { it.copy(bluetoothAudioActive = client.isBluetoothAudioConnected()) }
        client.requestSysStats()
    }

    private fun handleConnectionEvent(event: ConnectionEvent) {
        when (event) {
            is ConnectionEvent.TlsConnected -> {
                _state.update {
                    it.copy(
                        activePcId = event.pcId,
                        activePcName = event.pcName,
                        activeFingerprint = event.fingerprint,
                        requiresPassword = event.requiresPassword,
                        phase = if (event.paired) ConnectionPhase.WAITING_ACCEPT else ConnectionPhase.NEEDS_PAIRING,
                        errorMessage = ""
                    )
                }
                // Auto-submit pairing PIN immediately when connecting via QR scan!
                if (!event.paired && pendingQrAutoPin.isNotBlank()) {
                    val pinToSend = pendingQrAutoPin
                    pendingQrAutoPin = ""
                    client.sendPairRequest(pinToSend, "", "qr")
                }
            }

            is ConnectionEvent.PairResult -> {
                val bn = _state.value.language == "bn"
                if (event.ok) {
                    _state.update {
                        it.copy(
                            trustedPcs = store.getTrustedPcs(),
                            phase = ConnectionPhase.WAITING_ACCEPT,
                            errorMessage = ""
                        )
                    }
                } else {
                    val pairErr = when (event.reason.trim().lowercase()) {
                        "rate_limited" -> if (bn) {
                            "ভুল কোড অনেকবার দেওয়া হয়েছে। ৩০ সেকেন্ড পরে আবার চেষ্টা করুন।"
                        } else {
                            "Too many wrong attempts. Wait 30 seconds and try again."
                        }
                        "bad_pin" -> if (bn) {
                            "৬-অঙ্কের পেয়ারিং কোড মেলেনি। ল্যাপটপের কোড দেখে আবার দিন।"
                        } else {
                            "6-digit pairing PIN did not match. Check the PIN on your laptop."
                        }
                        "bad_password" -> if (bn) {
                            "ল্যাপটপের পাসওয়ার্ড মেলেনি। সঠিক পাসওয়ার্ড দিন।"
                        } else {
                            "Laptop password did not match. Please try again."
                        }
                        else -> if (bn) {
                            "পেয়ারিং সম্পন্ন হয়নি (${event.reason})।"
                        } else {
                            "Pairing failed (${event.reason})."
                        }
                    }
                    _state.update {
                        it.copy(
                            phase = ConnectionPhase.NEEDS_PAIRING,
                            errorMessage = pairErr
                        )
                    }
                }
            }

            is ConnectionEvent.WaitingAccept -> {
                _state.update { it.copy(phase = ConnectionPhase.WAITING_ACCEPT) }
            }

            is ConnectionEvent.Authenticated -> {
                _state.update {
                    it.copy(
                        phase = ConnectionPhase.AUTHENTICATED,
                        activePcId = event.pcId,
                        activePcName = event.pcName,
                        trustedPcs = store.getTrustedPcs(),
                        errorMessage = "",
                        statusMessage = "Connected"
                    )
                }
                reconnectJob?.cancel()
                ConnectionKeepAliveService.start(
                    app,
                    event.pcName,
                    isBangla = _state.value.language == "bn"
                )
                client.requestPcFiles("")
                client.requestSysStats()
            }

            is ConnectionEvent.Rejected -> {
                val bn = _state.value.language == "bn"
                userManuallyDisconnected = true
                reconnectJob?.cancel()
                ConnectionKeepAliveService.stop(app)
                val rejectMsg = when (event.reason.trim().lowercase()) {
                    "rejected", "declined" -> if (bn) {
                        "ল্যাপটপ থেকে সংযোগের অনুরোধ বাতিল (Decline) করা হয়েছে।"
                    } else {
                        "Connection request was declined on your laptop."
                    }
                    "invalid_token" -> if (bn) {
                        "ল্যাপটপের পেয়ারিং অনুমোদন মেলেনি। সেভ করা PC মুছে আবার পেয়ার করুন।"
                    } else {
                        "Pairing approval is invalid on your laptop. Forget this PC and pair again."
                    }
                    else -> if (bn) {
                        "ল্যাপটপ থেকে সংযোগ গ্রহণ করা হয়নি (${event.reason})।"
                    } else {
                        "Laptop did not accept connection (${event.reason})."
                    }
                }
                _state.update {
                    it.copy(
                        phase = ConnectionPhase.DISCONNECTED,
                        statusMessage = "",
                        audioStreaming = false,
                        audioError = "",
                        screenStreaming = false,
                        screenFrameBytes = null,
                        fullscreenMode = "",
                        errorMessage = rejectMsg
                    )
                }
                client.disconnect(silent = true)
            }

            is ConnectionEvent.Disconnected -> {
                val bn = _state.value.language == "bn"
                val rawMsg = event.message.trim()
                val wasAuthenticatedBefore = _state.value.phase == ConnectionPhase.AUTHENTICATED

                val isPcClosed = rawMsg.equals("pc_disconnect", ignoreCase = true) ||
                    rawMsg.contains("Laptop closed", ignoreCase = true)
                val isCertMismatch = rawMsg.equals("cert_mismatch", ignoreCase = true) ||
                    rawMsg.contains("certificate", ignoreCase = true)
                val isTransientDrop = rawMsg.contains("EHOSTUNREACH", ignoreCase = true) ||
                    rawMsg.contains("No route to host", ignoreCase = true) ||
                    rawMsg.contains("ENETUNREACH", ignoreCase = true) ||
                    rawMsg.contains("Network is unreachable", ignoreCase = true) ||
                    rawMsg.contains("ETIMEDOUT", ignoreCase = true) ||
                    rawMsg.contains("timed out", ignoreCase = true) ||
                    rawMsg.contains("ECONNREFUSED", ignoreCase = true) ||
                    rawMsg.contains("failed to connect", ignoreCase = true) ||
                    rawMsg.contains("Connection reset", ignoreCase = true) ||
                    rawMsg.contains("Broken pipe", ignoreCase = true) ||
                    rawMsg.contains("abort", ignoreCase = true) ||
                    rawMsg.contains("Socket closed", ignoreCase = true) ||
                    rawMsg.contains("EOF", ignoreCase = true) ||
                    rawMsg.contains("Connection lost", ignoreCase = true) ||
                    rawMsg.contains("Connection failed", ignoreCase = true) ||
                    rawMsg.contains("Unable to resolve host", ignoreCase = true) ||
                    rawMsg.contains("SSL", ignoreCase = true)

                if (isPcClosed || isCertMismatch) {
                    userManuallyDisconnected = true
                    reconnectJob?.cancel()
                }

                val friendlyError = when {
                    isPcClosed -> if (bn) {
                        "ল্যাপটপ থেকে সংযোগ বিচ্ছিন্ন করা হয়েছে।"
                    } else {
                        "Disconnected by laptop."
                    }
                    userManuallyDisconnected || rawMsg.equals("Disconnected", ignoreCase = true) || rawMsg.equals("manual", ignoreCase = true) -> ""
                    isCertMismatch -> if (bn) {
                        "ল্যাপটপের নিরাপত্তা সার্টিফিকেট বদলে গেছে। সেভ করা PC মুছে আবার পেয়ার করুন।"
                    } else {
                        "Laptop security certificate changed. Forget PC and pair again."
                    }
                    isTransientDrop && wasAuthenticatedBefore -> if (bn) {
                        "ল্যাপটপের সাথে সংযোগ বিচ্ছিন্ন হয়েছে। স্বয়ংক্রিয়ভাবে আবার যুক্ত হওয়ার চেষ্টা চলছে…"
                    } else {
                        "Connection dropped. Automatically reconnecting in the background…"
                    }
                    isTransientDrop -> if (bn) {
                        "ল্যাপটপের সাথে সংযোগ করা যায়নি। একই Wi-Fi / Hotspot চালু আছে কিনা এবং ল্যাপটপে PC Connector খোলা আছে কিনা দেখুন।"
                    } else {
                        "Could not reach laptop. Make sure both share Wi-Fi/Hotspot and PC Connector is open."
                    }
                    rawMsg.isBlank() -> ""
                    else -> if (bn) "সংযোগ বিচ্ছিন্ন হয়েছে ($rawMsg)।" else "Disconnected ($rawMsg)."
                }

                _state.update {
                    it.copy(
                        phase = ConnectionPhase.DISCONNECTED,
                        statusMessage = "",
                        audioStreaming = false,
                        audioError = "",
                        screenStreaming = false,
                        screenFrameBytes = null,
                        fullscreenMode = "",
                        errorMessage = friendlyError
                    )
                }

                // Only stop keep-alive service on explicit manual disconnect, laptop disconnect, or ban!
                if (userManuallyDisconnected || store.isBanned) {
                    ConnectionKeepAliveService.stop(app)
                } else {
                    scheduleReconnectBackoff()
                }
            }

            is ConnectionEvent.PcFilesLoaded -> {
                _state.update { it.copy(pcPath = event.path, pcFiles = event.entries) }
            }

            is ConnectionEvent.NoteReceived -> {
                _state.update { it.copy(receivedNotes = listOf(event.text) + it.receivedNotes) }
            }

            is ConnectionEvent.ClipboardReceived -> {
                _state.update { it.copy(lastPcClipboard = event.text) }
            }

            is ConnectionEvent.GuestLinkUpdated -> {
                if (event.ok) {
                    _state.update {
                        it.copy(
                            guestLinkUrl = event.url,
                            guestLinkFileName = event.fileName,
                            guestLinkToken = event.token,
                            guestLinkExpiresAtMs = event.expiresAtMs,
                            errorMessage = ""
                        )
                    }
                } else {
                    val bn = _state.value.language == "bn"
                    _state.update {
                        it.copy(
                            errorMessage = event.message.ifBlank {
                                if (bn) "গেস্ট লিংক তৈরি করা যায়নি।" else "Could not create guest link."
                            }
                        )
                    }
                }
            }

            is ConnectionEvent.ErrorMessage -> {
                _state.update { it.copy(errorMessage = event.message) }
            }

            is ConnectionEvent.TransferUpdated -> {
                _state.update { st ->
                    val existing = st.transfers.indexOfFirst { it.id == event.item.id }
                    val updatedTransfers = if (existing >= 0) {
                        st.transfers.toMutableList().apply { set(existing, event.item) }
                    } else {
                        listOf(event.item) + st.transfers
                    }
                    // Auto-remove sent files from stagedFiles queue once completed so users always know what's left!
                    val updatedStaged = if (event.item.direction == "send") {
                        when (event.item.status) {
                            "done" -> st.stagedFiles.filterNot { it.id == event.item.id }
                            "active" -> st.stagedFiles.map {
                                if (it.id == event.item.id) it.copy(isSending = true, sendProgress = event.item.progress)
                                else it
                            }
                            else -> st.stagedFiles.map {
                                if (it.id == event.item.id) it.copy(isSending = false, sendProgress = 0f)
                                else it
                            }
                        }
                    } else {
                        st.stagedFiles
                    }
                    st.copy(transfers = updatedTransfers.take(30), stagedFiles = updatedStaged)
                }
            }

            is ConnectionEvent.SysStatsLoaded -> {
                _state.update {
                    it.copy(
                        pcCpuPercent = event.cpuPercent,
                        pcRamUsedGb = event.ramUsedGb,
                        pcRamTotalGb = event.ramTotalGb,
                        pcDiskFreeGb = event.diskFreeGb,
                        audioStreaming = event.audioStreaming,
                        audioError = event.audioError,
                        bluetoothAudioActive = client.isBluetoothAudioConnected(),
                        screenStreaming = event.screenStreaming
                    )
                }
            }

            is ConnectionEvent.ScreenFrameReceived -> {
                _state.update { it.copy(screenFrameBytes = event.jpegBytes) }
            }

            is ConnectionEvent.IncomingFileBubble -> {
                hideBubbleJob?.cancel()
                _state.update {
                    it.copy(
                        incomingBubble = IncomingBubbleUi(
                            id = event.id,
                            fileName = event.fileName,
                            progress = event.progress,
                            done = event.done,
                            error = event.error,
                            destination = event.destination
                        )
                    )
                }
                if (event.done) {
                    hideBubbleJob = scope.launch {
                        delay(3200L)
                        _state.update { st ->
                            if (st.incomingBubble?.id == event.id) st.copy(incomingBubble = null) else st
                        }
                    }
                }
            }
        }
    }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val session = AppSessionHolder.get(application)

    val store: SecurityStore get() = session.store
    val client: ConnectorClient get() = session.client
    val state: StateFlow<MainUiState> get() = session.state

    fun confirmAccount(email: String, fullName: String) = session.confirmAccount(email, fullName)
    fun checkBanStatus() = session.checkBanStatus()
    fun tryAutoReconnectIfNeeded() = session.tryAutoReconnectIfNeeded()
    fun checkForUpdates(notifyIfFound: Boolean = false) = session.checkForUpdates(notifyIfFound)
    fun selectTab(index: Int) = session.selectTab(index)
    fun updateManualIp(ip: String) = session.updateManualIp(ip)
    fun scanNetwork(autoConnectIfTrusted: Boolean = false, fallbackToLastTrustedIp: Boolean = false) =
        session.scanNetwork(autoConnectIfTrusted, fallbackToLastTrustedIp)
    fun connectFromQrScan(qrRaw: String) = session.connectFromQrScan(qrRaw)
    fun connectToDiscovered(pc: DiscoveredPc) = session.connectToDiscovered(pc)
    fun connectToManualIp(ipRaw: String) = session.connectToManualIp(ipRaw)
    fun connectToTrusted(pc: TrustedPc) = session.connectToTrusted(pc)
    fun submitPairing(pin: String, password: String, qrJsonRaw: String) = session.submitPairing(pin, password, qrJsonRaw)
    fun disconnect() = session.disconnect()
    fun forgetPc(pcId: String) = session.forgetPc(pcId)
    fun updateTrustedPcMac(pcId: String, rawMac: String, onDone: (Boolean) -> Unit = {}) =
        session.updateTrustedPcMac(pcId, rawMac, onDone)
    fun wakePcWithLan(pc: TrustedPc, onResult: (Boolean) -> Unit) = session.wakePcWithLan(pc, onResult)
    fun setLeftHandedMouse(enabled: Boolean) = session.setLeftHandedMouse(enabled)
    fun setPointerSensitivity(value: Float) = session.setPointerSensitivity(value)
    fun setLanguage(lang: String) = session.setLanguage(lang)
    fun setThemeMode(mode: String) = session.setThemeMode(mode)
    fun stageFile(uri: Uri, fromShare: Boolean = false) = session.stageFile(uri, fromShare)
    fun removeStagedFile(id: String) = session.removeStagedFile(id)
    fun clearAllStagedFiles() = session.clearAllStagedFiles()
    fun sendStagedFile(file: StagedFile, origin: String = "manual") = session.sendStagedFile(file, origin)
    fun sendBubblePreview(file: StagedFile, edge: String, progress: Float) =
        session.sendBubblePreview(file, edge, progress)
    fun commitBubbleDrop(file: StagedFile) = session.commitBubbleDrop(file)
    fun cancelBubbleDrop(file: StagedFile) = session.cancelBubbleDrop(file)
    fun sendNote(text: String) = session.sendNote(text)
    fun refreshPcFiles(path: String = state.value.pcPath) = session.refreshPcFiles(path)
    fun pullPcFile(entry: PcFileEntry) = session.pullPcFile(entry)
    fun addCustomShortcut(label: String, keys: List<String>) = session.addCustomShortcut(label, keys)
    fun removeCustomShortcut(index: Int) = session.removeCustomShortcut(index)
    fun createGuestLinkForPcFile(entry: PcFileEntry) = session.createGuestLinkForPcFile(entry)
    fun revokeGuestLink() = session.revokeGuestLink()
    fun sendPowerConfirmed(action: String) = session.sendPowerConfirmed(action)
    fun toggleAudioStream(enabled: Boolean) = session.toggleAudioStream(enabled)
    fun setMutePcWhileStreaming(mute: Boolean) = session.setMutePcWhileStreaming(mute)
    fun toggleScreenStream(enabled: Boolean) = session.toggleScreenStream(enabled)
    fun setFullscreenMode(mode: String) = session.setFullscreenMode(mode)
    fun refreshSysStats() = session.refreshSysStats()
}
