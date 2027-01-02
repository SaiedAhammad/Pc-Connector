package com.pcconnector.app.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.app.NotificationCompat
import com.pcconnector.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class PcFileEntry(
    val name: String,
    val fullPath: String,
    val isDir: Boolean,
    val size: Long,
    val modifiedMs: Long
)

data class TransferItem(
    val id: String,
    val fileName: String,
    val size: Long,
    val direction: String, // "send" or "receive"
    val progress: Float,
    val status: String,    // "active", "done", "error", "cancelled"
    val detail: String = ""
)

sealed class ConnectionEvent {
    data class TlsConnected(val pcId: String, val pcName: String, val fingerprint: String, val paired: Boolean, val requiresPassword: Boolean) : ConnectionEvent()
    data class PairResult(val ok: Boolean, val reason: String, val fingerprint: String) : ConnectionEvent()
    data object WaitingAccept : ConnectionEvent()
    data class Authenticated(val pcId: String, val pcName: String, val sessionId: String) : ConnectionEvent()
    data class Rejected(val reason: String) : ConnectionEvent()
    data class Disconnected(val message: String) : ConnectionEvent()
    data class PcFilesLoaded(val path: String, val entries: List<PcFileEntry>) : ConnectionEvent()
    data class NoteReceived(val text: String) : ConnectionEvent()
    data class ClipboardReceived(val text: String) : ConnectionEvent()
    data class GuestLinkUpdated(val ok: Boolean, val token: String, val url: String, val fileName: String, val expiresAtMs: Long, val message: String = "") : ConnectionEvent()
    data class ErrorMessage(val message: String) : ConnectionEvent()
    data class TransferUpdated(val item: TransferItem) : ConnectionEvent()
    data class SysStatsLoaded(
        val cpuPercent: Double,
        val ramUsedGb: Double,
        val ramTotalGb: Double,
        val diskFreeGb: Double,
        val diskTotalGb: Double,
        val osVersion: String,
        val audioStreaming: Boolean,
        val audioError: String,
        val screenStreaming: Boolean
    ) : ConnectionEvent()
    data class ScreenFrameReceived(val jpegBytes: ByteArray) : ConnectionEvent()
    data class IncomingFileBubble(
        val id: String,
        val fileName: String,
        val progress: Float,
        val done: Boolean,
        val error: Boolean = false,
        val destination: String = ""
    ) : ConnectionEvent()
}

class ConnectorClient(
    private val context: Context,
    private val store: SecurityStore,
    private val onEvent: (ConnectionEvent) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val audioPlayer = AudioPlayerEngine(context)
    private val connectionEpoch = AtomicInteger(0)

    private var socket: SSLSocket? = null
    private var input: DataInputStream? = null
    private var output: DataOutputStream? = null
    private var readJob: Job? = null
    private var pingJob: Job? = null

    @Volatile var isAuthenticated: Boolean = false
        private set
    @Volatile var connectedPcId: String = ""
        private set
    @Volatile var connectedPcName: String = ""
        private set
    @Volatile var connectedIp: String = ""
        private set
    @Volatile var currentFingerprint: String = ""
        private set
    @Volatile var connectedMacAddress: String = ""
        private set
    @Volatile private var pendingExpectedFingerprint: String? = null

    private data class IncomingFile(
        val id: String,
        val fileName: String,
        val size: Long,
        val mimeType: String,
        val outStream: OutputStream,
        val mediaUri: Uri?,
        val localFile: File?,
        val pendingKey: String,
        val destinationLabel: String,
        val digest: MessageDigest,
        var receivedBytes: Long = 0L,
        var lastUiUpdateMs: Long = 0L,
        var lastUiPercent: Int = -1
    )

    private val gamepadPending = AtomicReference<JSONObject?>(null)
    private val gamepadDrainRunning = AtomicBoolean(false)

    private val incomingFiles = ConcurrentHashMap<String, IncomingFile>()

    fun connect(
        ip: String,
        port: Int = Protocol.TLS_PORT,
        expectedFingerprint: String? = null
    ) {
        val myEpoch = connectionEpoch.incrementAndGet()
        closeCurrentSocketInternal()
        pendingExpectedFingerprint = expectedFingerprint?.let { Protocol.normalizeFingerprint(it) }?.ifBlank { null }

        scope.launch {
            try {
                val trustManager = object : X509TrustManager {
                    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                        if (chain.isEmpty()) throw IOException("Server presented no TLS certificate")
                        val fp = Protocol.certificateFingerprint(chain[0])
                        currentFingerprint = fp
                        val expected = pendingExpectedFingerprint
                        if (!expected.isNullOrBlank() && expected != fp) {
                            throw IOException("TLS certificate pin mismatch! Expected $expected but got $fp")
                        }
                    }

                    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                }

                val sslContext = SSLContext.getInstance("TLS")
                sslContext.init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
                val sslSocket = sslContext.socketFactory.createSocket() as SSLSocket
                sslSocket.keepAlive = true
                sslSocket.tcpNoDelay = true
                sslSocket.connect(InetSocketAddress(ip.trim(), port), 4000)
                if (connectionEpoch.get() != myEpoch) {
                    runCatching { sslSocket.close() }
                    return@launch
                }
                sslSocket.enabledProtocols = sslSocket.supportedProtocols.filter {
                    it == "TLSv1.3" || it == "TLSv1.2"
                }.toTypedArray().ifEmpty { sslSocket.supportedProtocols }
                sslSocket.startHandshake()

                if (connectionEpoch.get() != myEpoch) {
                    runCatching { sslSocket.close() }
                    return@launch
                }

                val serverCert = sslSocket.session.peerCertificates.firstOrNull() as? X509Certificate
                    ?: throw IOException("Unable to inspect server certificate")
                val fingerprint = Protocol.certificateFingerprint(serverCert)
                currentFingerprint = fingerprint
                connectedIp = ip.trim()

                socket = sslSocket
                input = DataInputStream(BufferedInputStream(sslSocket.inputStream, 16384))
                output = DataOutputStream(BufferedOutputStream(sslSocket.outputStream, 16384))

                readJob = scope.launch { readLoop(myEpoch) }
                pingJob = scope.launch { pingLoop(myEpoch) }

                sendRawJson(
                    Protocol.TYPE_HELLO,
                    JSONObject().apply {
                        put("deviceId", store.deviceId)
                        put("deviceName", store.deviceName)
                        put("appVersion", "1.0.0")
                        put("language", store.language)
                    }
                )
            } catch (e: Exception) {
                if (connectionEpoch.get() == myEpoch) {
                    closeCurrentSocketInternal()
                    onEvent(ConnectionEvent.Disconnected(e.message ?: "Connection failed"))
                }
            }
        }
    }

    fun sendPairRequest(pin: String, password: String, method: String) {
        scope.launch {
            try {
                sendRawJson(
                    Protocol.TYPE_PAIR_REQUEST,
                    JSONObject().apply {
                        put("deviceId", store.deviceId)
                        put("deviceName", store.deviceName)
                        put("pin", pin.trim())
                        put("password", password)
                        put("method", method)
                    }
                )
            } catch (e: Exception) {
                onEvent(ConnectionEvent.ErrorMessage(e.message ?: "Pair request failed"))
            }
        }
    }

    fun sendConnectRequest(token: String) {
        onEvent(ConnectionEvent.WaitingAccept)
        scope.launch {
            try {
                sendRawJson(
                    Protocol.TYPE_CONNECT_REQUEST,
                    JSONObject().apply {
                        put("deviceId", store.deviceId)
                        put("deviceName", store.deviceName)
                        put("token", token)
                    }
                )
            } catch (e: Exception) {
                onEvent(ConnectionEvent.ErrorMessage(e.message ?: "Connect request failed"))
            }
        }
    }

    fun sendMouseMove(dx: Float, dy: Float, source: String = "touchpad") {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_MOUSE_MOVE,
                JSONObject().apply {
                    put("dx", dx.toDouble())
                    put("dy", dy.toDouble())
                    put("source", source)
                }
            )
        }
    }

    fun sendMouseButton(button: String, action: String) {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_MOUSE_BUTTON,
                JSONObject().apply {
                    put("button", button)
                    put("action", action)
                    put("leftHanded", store.leftHandedMouse)
                }
            )
        }
    }

    fun sendMouseScroll(dx: Float, dy: Float) {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_MOUSE_SCROLL,
                JSONObject().apply {
                    put("dx", dx.toDouble())
                    put("dy", dy.toDouble())
                }
            )
        }
    }

    fun sendText(text: String) {
        if (!isAuthenticated || text.isEmpty()) return
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_KEY_TEXT,
                JSONObject().apply { put("text", text) }
            )
        }
    }

    fun sendKeyCombo(keys: List<String>) {
        if (!isAuthenticated || keys.isEmpty()) return
        scope.launch {
            val arr = JSONArray()
            keys.forEach { arr.put(it) }
            sendSafeJson(
                Protocol.TYPE_KEY_COMBO,
                JSONObject().apply { put("keys", arr) }
            )
        }
    }

    fun sendKeyEvent(key: String, action: String = "tap") {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_KEY_EVENT,
                JSONObject().apply {
                    put("key", key)
                    put("action", action)
                }
            )
        }
    }

    fun sendNote(text: String) {
        if (!isAuthenticated || text.isBlank()) return
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_NOTE_SEND,
                JSONObject().apply {
                    put("noteId", UUID.randomUUID().toString())
                    put("text", text.trim())
                    put("createdAt", System.currentTimeMillis())
                }
            )
        }
    }

    fun sendBubblePreview(bubbleId: String, fileName: String, size: Long, mimeType: String, edge: String, progress: Float) {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_BUBBLE_PREVIEW,
                JSONObject().apply {
                    put("bubbleId", bubbleId)
                    put("fileName", fileName)
                    put("size", size)
                    put("mimeType", mimeType)
                    put("edge", edge)
                    put("progress", progress.coerceIn(0f, 1f).toDouble())
                }
            )
        }
    }

    fun sendBubbleCommit(bubbleId: String) {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_BUBBLE_COMMIT,
                JSONObject().apply { put("bubbleId", bubbleId) }
            )
        }
    }

    fun sendBubbleCancel(bubbleId: String) {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_BUBBLE_CANCEL,
                JSONObject().apply { put("bubbleId", bubbleId) }
            )
        }
    }

    fun requestPcFiles(path: String = "") {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_PC_FILES_LIST_REQ,
                JSONObject().apply { put("path", path) }
            )
        }
    }

    fun requestPullPcFile(fullPath: String) {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_PC_FILE_PULL_REQ,
                JSONObject().apply { put("path", fullPath) }
            )
        }
    }

    fun sendFile(uri: Uri, origin: String = "manual", transferIdOverride: String? = null) {
        if (!isAuthenticated) {
            onEvent(ConnectionEvent.ErrorMessage("Not connected & accepted yet"))
            return
        }
        scope.launch {
            val transferId = transferIdOverride?.ifBlank { null } ?: UUID.randomUUID().toString()
            val meta = resolveUriMetadata(uri)
            val fileName = meta.first
            val size = meta.second
            val mimeType = meta.third

            onEvent(
                ConnectionEvent.TransferUpdated(
                    TransferItem(transferId, fileName, size, "send", 0f, "active")
                )
            )

            try {
                // Compute SHA-256 checksum first for integrity verification
                val sha = computeSha256(uri)

                sendRawJson(
                    Protocol.TYPE_FILE_OFFER,
                    JSONObject().apply {
                        put("transferId", transferId)
                        put("fileName", fileName)
                        put("size", size)
                        put("mimeType", mimeType)
                        put("sha256", sha)
                        put("origin", origin)
                    }
                )

                val stream = context.contentResolver.openInputStream(uri)
                    ?: throw IOException("Unable to read selected file")
                stream.use { inputStream ->
                    val buffer = ByteArray(Protocol.FILE_CHUNK_SIZE)
                    var offset = 0L
                    while (true) {
                        val read = inputStream.read(buffer)
                        if (read <= 0) break
                        val chunkPayload = Protocol.buildFileChunkPayload(transferId, offset, buffer, read)
                        writeMutex.withLock {
                            val out = output ?: throw IOException("Socket closed")
                            Protocol.writeFrame(out, Protocol.TYPE_FILE_CHUNK, chunkPayload)
                        }
                        offset += read
                        val progress = if (size > 0) (offset.toFloat() / size.toFloat()).coerceIn(0f, 1f) else 1f
                        onEvent(
                            ConnectionEvent.TransferUpdated(
                                TransferItem(transferId, fileName, size, "send", progress, "active")
                            )
                        )
                    }
                }

                sendRawJson(
                    Protocol.TYPE_FILE_COMPLETE,
                    JSONObject().apply {
                        put("transferId", transferId)
                        put("sha256", sha)
                        put("ok", true)
                    }
                )

                onEvent(
                    ConnectionEvent.TransferUpdated(
                        TransferItem(transferId, fileName, size, "send", 1f, "done")
                    )
                )
            } catch (e: Exception) {
                onEvent(
                    ConnectionEvent.TransferUpdated(
                        TransferItem(transferId, fileName, size, "send", 0f, "error", e.message.orEmpty())
                    )
                )
            }
        }
    }

    fun sendClipboard(text: String) {
        if (!isAuthenticated || text.isEmpty()) return
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_CLIPBOARD_SYNC,
                JSONObject().apply {
                    put("text", text)
                    put("source", "phone")
                }
            )
        }
    }

    fun sendMediaAction(action: String) {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(Protocol.TYPE_MEDIA_ACTION, JSONObject().apply { put("action", action) })
        }
    }

    fun sendVolumeDelta(delta: Int) {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(Protocol.TYPE_VOLUME_DELTA, JSONObject().apply { put("delta", delta) })
        }
    }

    fun sendSlideAction(action: String) {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(Protocol.TYPE_SLIDE_ACTION, JSONObject().apply { put("action", action) })
        }
    }

    fun launchApp(target: String) {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(Protocol.TYPE_APP_LAUNCH, JSONObject().apply { put("target", target) })
        }
    }

    fun appSwitch(action: String) {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(Protocol.TYPE_APP_SWITCH, JSONObject().apply { put("action", action) })
        }
    }

    fun sendPowerAction(action: String, confirmed: Boolean) {
        if (!isAuthenticated || !confirmed) return
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_POWER_ACTION,
                JSONObject().apply {
                    put("action", action)
                    put("confirmed", true)
                }
            )
        }
    }

    fun createGuestLink(fullPath: String, minutes: Int = 10) {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_GUEST_LINK_CREATE,
                JSONObject().apply {
                    put("path", fullPath)
                    put("minutes", minutes)
                }
            )
        }
    }

    fun revokeGuestLink(token: String) {
        if (!isAuthenticated || token.isBlank()) return
        scope.launch {
            sendSafeJson(Protocol.TYPE_GUEST_LINK_REVOKE, JSONObject().apply { put("token", token) })
        }
    }

    fun requestSysStats() {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(Protocol.TYPE_SYS_STATS_REQ, JSONObject())
        }
    }

    fun setScreenStreaming(enabled: Boolean, maxWidth: Int = 960, fps: Int = 8) {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_SCREEN_CONTROL,
                JSONObject().apply {
                    put("enabled", enabled)
                    put("maxWidth", maxWidth)
                    put("fps", fps)
                }
            )
        }
    }

    fun sendScreenTouch(normX: Float, normY: Float, action: String) {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_SCREEN_TOUCH,
                JSONObject().apply {
                    put("x", normX.toDouble())
                    put("y", normY.toDouble())
                    put("action", action)
                }
            )
        }
    }

    fun isBluetoothAudioConnected(): Boolean = audioPlayer.isBluetoothConnected()
    fun isPhoneMediaVolumeZero(): Boolean = audioPlayer.isMediaVolumeZero()
    val audioRoute: String get() = audioPlayer.currentOutputRoute()
    val audioLastError: String get() = audioPlayer.lastError
    val audioFramesReceived: Long get() = audioPlayer.framesPlayed

    fun setAudioStreaming(enabled: Boolean, mutePc: Boolean = true) {
        if (!isAuthenticated) return
        if (enabled) {
            if (!audioPlayer.isPlaying) {
                audioPlayer.start()
            }
        } else {
            audioPlayer.stop()
        }
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_AUDIO_CONTROL,
                JSONObject().apply {
                    put("enabled", enabled)
                    put("mutePc", mutePc)
                    put("sampleRate", AudioPlayerEngine.SAMPLE_RATE)
                }
            )
        }
    }

    fun sendGamepadState(
        lx: Double = 0.0,
        ly: Double = 0.0,
        up: Boolean = false,
        down: Boolean = false,
        left: Boolean = false,
        right: Boolean = false,
        a: Boolean = false,
        b: Boolean = false,
        x: Boolean = false,
        y: Boolean = false,
        l1: Boolean = false,
        r1: Boolean = false,
        l2: Boolean = false,
        r2: Boolean = false,
        start: Boolean = false,
        select: Boolean = false,
        bindings: Map<String, String>? = null
    ) {
        if (!isAuthenticated) return
        val payload = JSONObject().apply {
            put("lx", lx)
            put("ly", ly)
            put("up", up)
            put("down", down)
            put("left", left)
            put("right", right)
            put("a", a)
            put("b", b)
            put("x", x)
            put("y", y)
            put("l1", l1)
            put("r1", r1)
            put("l2", l2)
            put("r2", r2)
            put("start", start)
            put("select", select)
            if (!bindings.isNullOrEmpty()) {
                val bObj = JSONObject()
                bindings.forEach { (k, v) -> bObj.put(k, v) }
                put("bindings", bObj)
            }
        }
        // Single-writer latest-state queue prevents stale packets from overwriting newer holds
        gamepadPending.set(payload)
        if (gamepadDrainRunning.compareAndSet(false, true)) {
            scope.launch {
                try {
                    while (true) {
                        val next = gamepadPending.getAndSet(null) ?: break
                        if (!isAuthenticated) break
                        sendSafeJson(Protocol.TYPE_GAMEPAD_STATE, next)
                    }
                } finally {
                    gamepadDrainRunning.set(false)
                    if (gamepadPending.get() != null && isAuthenticated &&
                        gamepadDrainRunning.compareAndSet(false, true)
                    ) {
                        scope.launch {
                            try {
                                while (true) {
                                    val next = gamepadPending.getAndSet(null) ?: break
                                    if (!isAuthenticated) break
                                    sendSafeJson(Protocol.TYPE_GAMEPAD_STATE, next)
                                }
                            } finally {
                                gamepadDrainRunning.set(false)
                            }
                        }
                    }
                }
            }
        }
    }

    fun sendTabletPointer(normX: Float, normY: Float, action: String) {
        if (!isAuthenticated) return
        scope.launch {
            sendSafeJson(
                Protocol.TYPE_TABLET_POINTER,
                JSONObject().apply {
                    put("x", normX.toDouble())
                    put("y", normY.toDouble())
                    put("action", action)
                }
            )
        }
    }

    fun sendPingNow() {
        if (socket == null) return
        scope.launch {
            sendSafeJson(Protocol.TYPE_PING, JSONObject().apply { put("ts", System.currentTimeMillis()) })
        }
    }

    fun disconnect(silent: Boolean = false, reason: String = "manual") {
        connectionEpoch.incrementAndGet()
        val wasConnected = socket != null
        closeCurrentSocketInternal()
        if (!silent && wasConnected) {
            onEvent(ConnectionEvent.Disconnected(reason))
        }
    }

    private fun closeCurrentSocketInternal() {
        isAuthenticated = false
        audioPlayer.stop()
        pingJob?.cancel()
        readJob?.cancel()
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        input = null
        output = null
        incomingFiles.values.forEach {
            try {
                it.outStream.close()
            } catch (_: Exception) {
            }
        }
        incomingFiles.clear()
    }

    private suspend fun pingLoop(myEpoch: Int) {
        while (scope.isActive && connectionEpoch.get() == myEpoch && socket != null) {
            delay(5_000)
            if (connectionEpoch.get() != myEpoch) break
            sendSafeJson(Protocol.TYPE_PING, JSONObject().apply { put("ts", System.currentTimeMillis()) })
        }
    }

    private suspend fun readLoop(myEpoch: Int) {
        try {
            while (scope.isActive && connectionEpoch.get() == myEpoch) {
                val inp = input ?: break
                val frame = Protocol.readFrame(inp)
                if (connectionEpoch.get() != myEpoch) break
                handleFrame(frame)
            }
        } catch (e: Exception) {
            if (connectionEpoch.get() == myEpoch && socket != null) {
                closeCurrentSocketInternal()
                onEvent(ConnectionEvent.Disconnected(e.message ?: "Connection lost"))
            }
        }
    }

    private suspend fun handleFrame(frame: Protocol.Frame) {
        when (frame.type) {
            Protocol.TYPE_HELLO_ACK -> {
                val json = frame.asJson()
                val pcId = json.optString("pcId")
                val pcName = json.optString("pcName", "Windows PC")
                val requiresPassword = json.optBoolean("requiresPassword", false)
                val fp = Protocol.normalizeFingerprint(json.optString("fingerprint", currentFingerprint))
                val mac = WakeOnLanHelper.normalizeMac(json.optString("macAddress", ""))
                connectedPcId = pcId
                connectedPcName = pcName
                if (mac.isNotBlank()) connectedMacAddress = mac

                val trusted = store.getTrustedPcById(pcId)
                if (trusted != null && trusted.fingerprint != fp) {
                    disconnect(silent = true)
                    onEvent(ConnectionEvent.Disconnected("cert_mismatch"))
                    return
                }
                if (trusted != null && mac.isNotBlank() && trusted.macAddress != mac) {
                    store.saveTrustedPc(trusted.copy(macAddress = mac, lastIp = connectedIp, pcName = pcName))
                }

                onEvent(
                    ConnectionEvent.TlsConnected(
                        pcId = pcId,
                        pcName = pcName,
                        fingerprint = fp,
                        paired = trusted != null && trusted.token.isNotBlank(),
                        requiresPassword = requiresPassword
                    )
                )

                if (trusted != null && trusted.token.isNotBlank()) {
                    sendConnectRequest(trusted.token)
                }
            }

            Protocol.TYPE_PAIR_RESULT -> {
                val json = frame.asJson()
                val ok = json.optBoolean("ok", false)
                val reason = json.optString("reason", "")
                val token = json.optString("token", "")
                val fp = Protocol.normalizeFingerprint(json.optString("fingerprint", currentFingerprint))

                if (ok && token.isNotBlank()) {
                    store.saveTrustedPc(
                        TrustedPc(
                            pcId = connectedPcId,
                            pcName = connectedPcName,
                            lastIp = connectedIp,
                            tlsPort = Protocol.TLS_PORT,
                            fingerprint = fp,
                            token = token,
                            pairedAtMs = System.currentTimeMillis(),
                            macAddress = connectedMacAddress
                        )
                    )
                    onEvent(ConnectionEvent.PairResult(true, "ok", fp))
                    sendConnectRequest(token)
                } else {
                    onEvent(ConnectionEvent.PairResult(false, reason, fp))
                }
            }

            Protocol.TYPE_CONNECT_DECISION -> {
                val json = frame.asJson()
                val accepted = json.optBoolean("accepted", false)
                val reason = json.optString("reason", "")
                if (accepted) {
                    isAuthenticated = true
                    val sessionId = json.optString("sessionId", "")
                    onEvent(ConnectionEvent.Authenticated(connectedPcId, connectedPcName, sessionId))
                } else {
                    isAuthenticated = false
                    onEvent(ConnectionEvent.Rejected(reason))
                }
            }

            Protocol.TYPE_PING -> {
                sendSafeJson(Protocol.TYPE_PONG, JSONObject().apply { put("ts", System.currentTimeMillis()) })
            }

            Protocol.TYPE_PONG -> Unit

            Protocol.TYPE_DISCONNECT -> {
                val reason = runCatching { frame.asJson().optString("reason", "pc_disconnect") }
                    .getOrDefault("pc_disconnect")
                    .ifBlank { "pc_disconnect" }
                disconnect(silent = true)
                onEvent(ConnectionEvent.Disconnected(reason))
            }

            Protocol.TYPE_ERROR -> {
                val json = frame.asJson()
                onEvent(ConnectionEvent.ErrorMessage(json.optString("message", json.optString("code", "Error"))))
            }

            Protocol.TYPE_PC_FILES_LIST_RES -> {
                val json = frame.asJson()
                val path = json.optString("path", "")
                val arr = json.optJSONArray("entries") ?: JSONArray()
                val entries = mutableListOf<PcFileEntry>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    entries.add(
                        PcFileEntry(
                            name = o.optString("name"),
                            fullPath = o.optString("fullPath"),
                            isDir = o.optBoolean("isDir", false),
                            size = o.optLong("size", 0L),
                            modifiedMs = o.optLong("modified", 0L)
                        )
                    )
                }
                onEvent(ConnectionEvent.PcFilesLoaded(path, entries))
            }

            Protocol.TYPE_NOTE_SEND -> {
                val json = frame.asJson()
                val text = json.optString("text", "")
                if (text.isNotBlank()) {
                    onEvent(ConnectionEvent.NoteReceived(text))
                }
            }

            Protocol.TYPE_CLIPBOARD_SYNC -> {
                val json = frame.asJson()
                val text = json.optString("text", "")
                if (text.isNotEmpty()) {
                    onEvent(ConnectionEvent.ClipboardReceived(text))
                }
            }

            Protocol.TYPE_GUEST_LINK_INFO -> {
                val json = frame.asJson()
                onEvent(
                    ConnectionEvent.GuestLinkUpdated(
                        ok = json.optBoolean("ok", false),
                        token = json.optString("token", ""),
                        url = json.optString("url", ""),
                        fileName = json.optString("fileName", ""),
                        expiresAtMs = json.optLong("expiresAtMs", 0L),
                        message = json.optString("message", "")
                    )
                )
            }

            Protocol.TYPE_FILE_OFFER -> {
                handleIncomingOffer(frame.asJson())
            }

            Protocol.TYPE_FILE_CHUNK -> {
                handleIncomingChunk(Protocol.parseFileChunkPayload(frame.payload))
            }

            Protocol.TYPE_FILE_COMPLETE -> {
                handleIncomingComplete(frame.asJson())
            }

            Protocol.TYPE_SYS_STATS_RES -> {
                val j = frame.asJson()
                onEvent(
                    ConnectionEvent.SysStatsLoaded(
                        cpuPercent = j.optDouble("cpuPercent", 0.0),
                        ramUsedGb = j.optDouble("ramUsedGb", 0.0),
                        ramTotalGb = j.optDouble("ramTotalGb", 0.0),
                        diskFreeGb = j.optDouble("diskFreeGb", 0.0),
                        diskTotalGb = j.optDouble("diskTotalGb", 0.0),
                        osVersion = j.optString("osVersion", ""),
                        audioStreaming = j.optBoolean("audioStreaming", false),
                        audioError = j.optString("audioError", ""),
                        screenStreaming = j.optBoolean("screenStreaming", false)
                    )
                )
            }

            Protocol.TYPE_SCREEN_FRAME -> {
                if (frame.payload.isNotEmpty()) {
                    onEvent(ConnectionEvent.ScreenFrameReceived(frame.payload))
                }
            }

            Protocol.TYPE_AUDIO_PCM -> {
                audioPlayer.writePcm(frame.payload)
            }
        }
    }

    private suspend fun handleIncomingOffer(json: JSONObject) = withContext(Dispatchers.IO) {
        val transferId = json.optString("transferId")
        val rawName = json.optString("fileName", "received_file")
        val safeName = rawName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "received_file" }
        val size = json.optLong("size", 0L)
        val rawMime = json.optString("mimeType", "application/octet-stream").trim()
        val mimeType = if (rawMime.isBlank() || rawMime == "application/octet-stream") {
            inferMimeTypeFromName(safeName)
        } else rawMime

        try {
            val dest = createIncomingStream(safeName, mimeType)
            val incoming = IncomingFile(
                id = transferId,
                fileName = safeName,
                size = size,
                mimeType = mimeType,
                outStream = dest.outStream,
                mediaUri = dest.mediaUri,
                localFile = dest.localFile,
                pendingKey = dest.pendingKey,
                destinationLabel = dest.destinationLabel,
                digest = MessageDigest.getInstance("SHA-256")
            )
            incomingFiles[transferId] = incoming
            onEvent(
                ConnectionEvent.TransferUpdated(
                    TransferItem(transferId, safeName, size, "receive", 0f, "active")
                )
            )
            onEvent(
                ConnectionEvent.IncomingFileBubble(
                    id = transferId,
                    fileName = safeName,
                    progress = 0.05f,
                    done = false,
                    destination = dest.destinationLabel
                )
            )
            sendSafeJson(
                Protocol.TYPE_FILE_OFFER_ACK,
                JSONObject().apply {
                    put("transferId", transferId)
                    put("accepted", true)
                    put("resumeOffset", 0)
                }
            )
        } catch (e: Exception) {
            onEvent(ConnectionEvent.ErrorMessage("Cannot save incoming file: ${e.message}"))
            onEvent(
                ConnectionEvent.IncomingFileBubble(
                    id = transferId,
                    fileName = safeName,
                    progress = 0f,
                    done = true,
                    error = true,
                    destination = e.message.orEmpty()
                )
            )
            sendSafeJson(
                Protocol.TYPE_FILE_OFFER_ACK,
                JSONObject().apply {
                    put("transferId", transferId)
                    put("accepted", false)
                }
            )
        }
    }

    private fun handleIncomingChunk(chunk: Protocol.FileChunk) {
        val file = incomingFiles[chunk.transferId] ?: return
        try {
            file.outStream.write(chunk.data)
            file.digest.update(chunk.data)
            file.receivedBytes += chunk.data.size
        } catch (e: Exception) {
            incomingFiles.remove(chunk.transferId)
            runCatching { file.outStream.close() }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && file.mediaUri != null) {
                runCatching { context.contentResolver.delete(file.mediaUri, null, null) }
            }
            onEvent(
                ConnectionEvent.TransferUpdated(
                    TransferItem(file.id, file.fileName, file.size, "receive", 0f, "error", e.message.orEmpty())
                )
            )
            onEvent(
                ConnectionEvent.IncomingFileBubble(
                    id = file.id,
                    fileName = file.fileName,
                    progress = 0f,
                    done = true,
                    error = true,
                    destination = e.message.orEmpty()
                )
            )
            return
        }

        val progress = if (file.size > 0) {
            (file.receivedBytes.toFloat() / file.size.toFloat()).coerceIn(0f, 1f)
        } else 1f
        val percent = (progress * 100f).toInt()
        val now = System.currentTimeMillis()
        if (percent >= file.lastUiPercent + 2 || now - file.lastUiUpdateMs >= 120L || progress >= 1f) {
            file.lastUiPercent = percent
            file.lastUiUpdateMs = now
            onEvent(
                ConnectionEvent.TransferUpdated(
                    TransferItem(file.id, file.fileName, file.size, "receive", progress, "active")
                )
            )
            onEvent(
                ConnectionEvent.IncomingFileBubble(
                    id = file.id,
                    fileName = file.fileName,
                    progress = progress,
                    done = false,
                    destination = file.destinationLabel
                )
            )
        }
    }

    private fun handleIncomingComplete(json: JSONObject) {
        val transferId = json.optString("transferId")
        val expectedSha = json.optString("sha256", "").lowercase()
        val file = incomingFiles.remove(transferId) ?: return
        try {
            file.outStream.flush()
            file.outStream.close()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && file.mediaUri != null) {
                val values = ContentValues().apply { put(file.pendingKey, 0) }
                context.contentResolver.update(file.mediaUri, values, null, null)
            } else if (file.localFile != null) {
                runCatching {
                    MediaScannerConnection.scanFile(
                        context,
                        arrayOf(file.localFile.absolutePath),
                        arrayOf(file.mimeType),
                        null
                    )
                }
            }
            val actualSha = file.digest.digest().joinToString("") { "%02x".format(it) }
            val verified = expectedSha.isBlank() || expectedSha == actualSha
            onEvent(
                ConnectionEvent.TransferUpdated(
                    TransferItem(
                        file.id,
                        file.fileName,
                        file.size,
                        "receive",
                        1f,
                        if (verified) "done" else "error",
                        if (verified) "Saved to ${file.destinationLabel}" else "Checksum mismatch"
                    )
                )
            )
            onEvent(
                ConnectionEvent.IncomingFileBubble(
                    id = file.id,
                    fileName = file.fileName,
                    progress = 1f,
                    done = true,
                    error = !verified,
                    destination = file.destinationLabel
                )
            )
            if (verified) {
                showFileReceivedNotification(file.fileName, file.mediaUri, file.mimeType, file.destinationLabel)
            }
        } catch (e: Exception) {
            onEvent(
                ConnectionEvent.TransferUpdated(
                    TransferItem(file.id, file.fileName, file.size, "receive", 0f, "error", e.message.orEmpty())
                )
            )
            onEvent(
                ConnectionEvent.IncomingFileBubble(
                    id = file.id,
                    fileName = file.fileName,
                    progress = 0f,
                    done = true,
                    error = true,
                    destination = e.message.orEmpty()
                )
            )
        }
    }

    private fun showFileReceivedNotification(
        fileName: String,
        uri: Uri?,
        mimeType: String,
        destinationLabel: String
    ) {
        val channelId = "pc_connector_files"
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val isBangla = store.language == "bn"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    channelId,
                    if (isBangla) "আগত ফাইল" else "Received Files",
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }
        val viewIntent = if (uri != null) {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS)
        }
        val pi = PendingIntent.getActivity(
            context,
            fileName.hashCode(),
            viewIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_pc_connector_logo)
            .setContentTitle(if (isBangla) "ল্যাপটপ থেকে নতুন ফাইল এসেছে ✓" else "New file from laptop ✓")
            .setContentText(
                if (isBangla) "$fileName — $destinationLabel-এ সেভ হয়েছে"
                else "$fileName — saved to $destinationLabel"
            )
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        runCatching { nm.notify((System.currentTimeMillis() and 0xFFFF).toInt(), notif) }
    }

    private data class IncomingDestination(
        val outStream: OutputStream,
        val mediaUri: Uri?,
        val localFile: File?,
        val pendingKey: String,
        val destinationLabel: String
    )

    private fun inferMimeTypeFromName(fileName: String): String {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg", "jpe" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "heic" -> "image/heic"
            "heif" -> "image/heif"
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            "avi" -> "video/x-msvideo"
            "webm" -> "video/webm"
            "3gp" -> "video/3gpp"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "m4a" -> "audio/mp4"
            "ogg" -> "audio/ogg"
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            "apk" -> "application/vnd.android.package-archive"
            "txt", "log" -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    private data class MediaTarget(
        val uri: Uri,
        val relPath: String,
        val pendingKey: String,
        val label: String
    )

    private fun createIncomingStream(fileName: String, mimeType: String): IncomingDestination {
        val isImage = mimeType.startsWith("image/", ignoreCase = true)
        val isVideo = mimeType.startsWith("video/", ignoreCase = true)
        val folderName = "PC Connector"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val primaryTarget = when {
                isImage -> MediaTarget(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    "${Environment.DIRECTORY_PICTURES}/$folderName",
                    MediaStore.Images.Media.IS_PENDING,
                    "Gallery (Pictures/$folderName)"
                )
                isVideo -> MediaTarget(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    "${Environment.DIRECTORY_MOVIES}/$folderName",
                    MediaStore.Video.Media.IS_PENDING,
                    "Gallery (Movies/$folderName)"
                )
                else -> MediaTarget(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    "${Environment.DIRECTORY_DOWNLOADS}/$folderName",
                    MediaStore.Downloads.IS_PENDING,
                    "Downloads/$folderName"
                )
            }
            val downloadsFallback = MediaTarget(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                "${Environment.DIRECTORY_DOWNLOADS}/$folderName",
                MediaStore.Downloads.IS_PENDING,
                "Downloads/$folderName"
            )

            // Some Android devices reject .mkv/.avi in MediaStore.Video — auto-fallback to Downloads safely!
            val candidates = if (primaryTarget.uri == downloadsFallback.uri) {
                listOf(primaryTarget to mimeType)
            } else {
                listOf(primaryTarget to mimeType, downloadsFallback to "application/octet-stream")
            }

            var lastErr: Exception? = null
            for ((target, tryMime) in candidates) {
                try {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, tryMime)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, target.relPath)
                        put(target.pendingKey, 1)
                    }
                    val uri = context.contentResolver.insert(target.uri, values)
                        ?: throw IOException("Failed to create MediaStore entry")
                    val os = context.contentResolver.openOutputStream(uri)
                        ?: throw IOException("Failed to open output stream")
                    return IncomingDestination(os, uri, null, target.pendingKey, target.label)
                } catch (e: Exception) {
                    lastErr = e
                }
            }
            throw lastErr ?: IOException("Failed to create MediaStore entry")
        } else {
            val (baseDir, label) = when {
                isImage -> Pair(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Gallery (Pictures/$folderName)")
                isVideo -> Pair(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Gallery (Movies/$folderName)")
                else -> Pair(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Downloads/$folderName")
            }
            val dir = File(baseDir, folderName)
            dir.mkdirs()
            val target = File(dir, fileName)
            return IncomingDestination(FileOutputStream(target), null, target, "", label)
        }
    }

    private suspend fun sendRawJson(type: Byte, json: JSONObject) {
        writeMutex.withLock {
            val out = output ?: throw IOException("Not connected")
            Protocol.writeJsonFrame(out, type, json)
        }
    }

    private suspend fun sendSafeJson(type: Byte, json: JSONObject) {
        try {
            sendRawJson(type, json)
        } catch (_: Exception) {
        }
    }

    fun sendRecorderCommand(action: String, value: Boolean? = null) {
        scope.launch {
            val json = JSONObject().apply {
                put("action", action)
                if (value != null) put("value", value)
            }
            sendSafeJson(Protocol.TYPE_RECORDER_CONTROL, json)
        }
    }

    fun resolveUriMetadata(uri: Uri): Triple<String, Long, String> {
        var name = "file_${System.currentTimeMillis()}"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                    name = cursor.getString(nameIndex)
                }
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    size = cursor.getLong(sizeIndex)
                }
            }
        }
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        return Triple(name, size, mime)
    }

    private fun computeSha256(uri: Uri): String {
        val md = MessageDigest.getInstance("SHA-256")
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val buf = ByteArray(65536)
            while (true) {
                val n = stream.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
