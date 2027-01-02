package com.pcconnector.app.core

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.ImageReader
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/**
 * Built-in wireless Phone Camera & Microphone streamer.
 * - Live preview & instructions page: http://<PHONE_IP>:4747/
 * - Live MJPEG video stream:          http://<PHONE_IP>:4747/video
 * - Live WAV audio stream:            http://<PHONE_IP>:4748/audio
 *
 * Reads incoming HTTP requests properly before replying so Chrome, Edge,
 * VLC, and OBS Studio never reset the connection.
 */
class PhoneCameraMicStreamer(private val context: Context) {
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null

    private var videoServer: ServerSocket? = null
    private var audioServer: ServerSocket? = null
    private var audioRecord: AudioRecord? = null

    private data class StreamClient(val socket: Socket, val out: OutputStream)
    private val videoClients = CopyOnWriteArrayList<StreamClient>()
    private val audioClients = CopyOnWriteArrayList<StreamClient>()

    private val videoFrameCounter = AtomicLong(0)
    private val audioChunkCounter = AtomicLong(0)

    @Volatile private var sensorRotationDeg: Int = 90
    @Volatile private var btScoStartedByUs: Boolean = false

    @Volatile var isCameraRunning: Boolean = false
        private set
    @Volatile var isMicRunning: Boolean = false
        private set
    @Volatile var useFrontCamera: Boolean = false
        private set
    @Volatile var rotateVideoToPortrait: Boolean = true
    @Volatile var lastError: String = ""
        private set
    @Volatile var micSourceLabel: String = "Phone Mic"
        private set

    val videoFramesSent: Long get() = videoFrameCounter.get()
    val audioChunksSent: Long get() = audioChunkCounter.get()
    val videoViewerCount: Int get() = videoClients.size
    val audioListenerCount: Int get() = audioClients.size

    fun getLocalIp(): String {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            var candidate = ""
            while (interfaces.hasMoreElements()) {
                val ni = interfaces.nextElement()
                if (!ni.isUp || ni.isLoopback) continue
                val addrs = ni.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            return@runCatching ip
                        }
                        candidate = ip
                    }
                }
            }
            candidate.ifBlank { "127.0.0.1" }
        }.getOrDefault("127.0.0.1")
    }

    val previewPageUrl: String get() = "http://${getLocalIp()}:4747/"
    val videoUrl: String get() = "http://${getLocalIp()}:4747/video"
    val audioUrl: String get() = "http://${getLocalIp()}:4748/audio"

    @SuppressLint("MissingPermission")
    fun startCamera(front: Boolean = false, withMic: Boolean = true): Boolean {
        stopAll()
        useFrontCamera = front
        lastError = ""
        videoFrameCounter.set(0)

        return try {
            startVideoHttpServer()
            val thread = HandlerThread("PCConnector-Cam").also { it.start() }
            bgThread = thread
            val handler = Handler(thread.looper)
            bgHandler = handler

            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val targetFacing = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
            val camId = manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == targetFacing
            } ?: manager.cameraIdList.firstOrNull() ?: throw IllegalStateException("No camera found")

            val chars = manager.getCameraCharacteristics(camId)
            sensorRotationDeg = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: if (front) 270 else 90

            val reader = ImageReader.newInstance(640, 480, ImageFormat.JPEG, 3)
            reader.setOnImageAvailableListener({ r ->
                val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val buf = img.planes[0].buffer
                    val rawBytes = ByteArray(buf.remaining())
                    buf.get(rawBytes)
                    videoFrameCounter.incrementAndGet()
                    if (videoClients.isNotEmpty()) {
                        val outputBytes = if (rotateVideoToPortrait) {
                            rotateJpegIfNeeded(rawBytes, sensorRotationDeg, mirror = front)
                        } else {
                            rawBytes
                        }
                        broadcastJpeg(outputBytes)
                    }
                } catch (_: Exception) {
                } finally {
                    img.close()
                }
            }, handler)
            imageReader = reader

            manager.openCamera(camId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    runCatching {
                        val surface = reader.surface
                        val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(surface)
                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                            set(CaptureRequest.JPEG_QUALITY, 72.toByte())
                        }
                        @Suppress("DEPRECATION")
                        camera.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(session: CameraCaptureSession) {
                                captureSession = session
                                runCatching {
                                    session.setRepeatingRequest(req.build(), null, handler)
                                    isCameraRunning = true
                                }
                            }

                            override fun onConfigureFailed(session: CameraCaptureSession) {
                                lastError = "Camera session configure failed"
                                isCameraRunning = false
                            }
                        }, handler)
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    cameraDevice = null
                    isCameraRunning = false
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    cameraDevice = null
                    isCameraRunning = false
                    lastError = "Camera error ($error)"
                }
            }, handler)

            isCameraRunning = true
            if (withMic) {
                startMicOnly()
            }
            true
        } catch (e: Exception) {
            lastError = e.message ?: "Camera start failed"
            stopAll()
            false
        }
    }

    private fun rotateJpegIfNeeded(jpeg: ByteArray, rotationDeg: Int, mirror: Boolean): ByteArray {
        val normRot = ((rotationDeg % 360) + 360) % 360
        if (normRot == 0 && !mirror) return jpeg
        return runCatching {
            val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return jpeg
            val matrix = Matrix().apply {
                if (normRot != 0) postRotate(normRot.toFloat())
                if (mirror) postScale(-1f, 1f)
            }
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
            val baos = ByteArrayOutputStream(jpeg.size)
            rotated.compress(Bitmap.CompressFormat.JPEG, 72, baos)
            if (rotated !== bmp) rotated.recycle()
            bmp.recycle()
            baos.toByteArray()
        }.getOrDefault(jpeg)
    }

    private fun hasConnectedBluetoothInput(am: AudioManager): Boolean {
        return runCatching {
            val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS)
            inputs.any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
            }
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun startMicOnly(): Boolean {
        if (isMicRunning) return true
        lastError = ""
        audioChunkCounter.set(0)
        return try {
            startAudioHttpServer()
            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(3200)

            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val hasBt = hasConnectedBluetoothInput(am)
            btScoStartedByUs = false
            if (hasBt) {
                runCatching {
                    @Suppress("DEPRECATION")
                    if (am.isBluetoothScoAvailableOffCall) {
                        @Suppress("DEPRECATION")
                        am.startBluetoothSco()
                        @Suppress("DEPRECATION")
                        am.isBluetoothScoOn = true
                        btScoStartedByUs = true
                    }
                }
                micSourceLabel = "Bluetooth Headset Mic"
            } else {
                micSourceLabel = "Phone Mic"
            }

            // Try standard MIC first for cleanest compatibility across Android 10-15, fallback to VOICE_COMMUNICATION
            val sourceOrder = if (hasBt) {
                listOf(MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.MIC)
            } else {
                listOf(MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            }

            var rec: AudioRecord? = null
            for (src in sourceOrder) {
                val candidate = runCatching {
                    AudioRecord(
                        src,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf * 2
                    )
                }.getOrNull()
                if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                    rec = candidate
                    break
                } else {
                    runCatching { candidate?.release() }
                }
            }

            if (rec == null) {
                throw IllegalStateException("Microphone initialization failed (check Mic permission)")
            }

            audioRecord = rec
            rec.startRecording()
            isMicRunning = true

            Thread {
                val buf = ByteArray(1280) // 40ms @ 16kHz mono 16-bit
                while (isMicRunning) {
                    val read = try {
                        rec.read(buf, 0, buf.size)
                    } catch (_: Exception) {
                        break
                    }
                    if (read > 0) {
                        audioChunkCounter.incrementAndGet()
                        if (audioClients.isNotEmpty()) {
                            broadcastAudio(buf.copyOf(read))
                        }
                    }
                }
            }.apply {
                name = "PCConnector-MicStream"
                isDaemon = true
                start()
            }
            true
        } catch (e: Exception) {
            lastError = e.message ?: "Mic start failed"
            stopMicOnly()
            false
        }
    }

    private fun readHttpRequestPath(inp: InputStream): String {
        val sb = StringBuilder()
        var prev = -1
        var newlineCount = 0
        var total = 0
        while (total < 4096) {
            val b = inp.read()
            if (b == -1) break
            total++
            if (sb.length < 512) sb.append(b.toChar())
            if (b == '\n'.code) {
                if (prev == '\r'.code || prev == '\n'.code) {
                    newlineCount++
                    if (newlineCount >= 2) break
                } else {
                    newlineCount = 1
                }
            } else if (b != '\r'.code) {
                newlineCount = 0
            }
            prev = b
        }
        val firstLine = sb.toString().lineSequence().firstOrNull().orEmpty()
        val parts = firstLine.split(" ")
        return if (parts.size >= 2) parts[1] else "/"
    }

    private fun startVideoHttpServer() {
        val ss = ServerSocket().apply {
            reuseAddress = true
            bind(java.net.InetSocketAddress(4747))
        }
        videoServer = ss
        Thread {
            while (!ss.isClosed) {
                val sock: Socket = try {
                    ss.accept()
                } catch (_: Exception) {
                    break
                }
                Thread {
                    var keptAlive = false
                    try {
                        sock.tcpNoDelay = true
                        sock.soTimeout = 3000
                        val path = readHttpRequestPath(sock.getInputStream())
                        sock.soTimeout = 0
                        val out = BufferedOutputStream(sock.getOutputStream(), 32768)

                        if (path.startsWith("/video") || path.startsWith("/mjpeg")) {
                            val headers = "HTTP/1.1 200 OK\r\n" +
                                "Connection: close\r\n" +
                                "Access-Control-Allow-Origin: *\r\n" +
                                "Cache-Control: no-cache, no-store, must-revalidate\r\n" +
                                "Pragma: no-cache\r\n" +
                                "Content-Type: multipart/x-mixed-replace; boundary=pccframe\r\n\r\n"
                            out.write(headers.toByteArray(Charsets.US_ASCII))
                            out.flush()
                            videoClients.add(StreamClient(sock, out))
                            keptAlive = true
                        } else if (path.startsWith("/favicon")) {
                            out.write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                            out.flush()
                        } else {
                            val ip = getLocalIp()
                            val html = """
                                <!doctype html>
                                <html lang="bn"><head><meta charset="utf-8"><title>PC Connector Camera & Mic</title>
                                <style>
                                  body{margin:0;background:#07152e;color:#f1f5f9;font-family:system-ui,sans-serif;text-align:center;padding:18px;}
                                  h2{margin:0 0 10px;color:#38bdf8;}
                                  img{max-width:92vw;max-height:70vh;border-radius:14px;border:2px solid #1e3a6e;background:#000;}
                                  .box{max-width:720px;margin:14px auto;background:#0e2144;border:1px solid #1e3a6e;border-radius:12px;padding:12px;font-size:14px;line-height:1.6;}
                                  code{background:#07152e;padding:2px 6px;border-radius:6px;color:#7dd3fc;}
                                </style></head><body>
                                <h2>PC Connector — লাইভ ক্যামেরা ও মাইক</h2>
                                <img src="/video" alt="Live Camera" />
                                <div class="box">
                                  <div><b>OBS / VLC ভিডিও লিংক:</b> <code>http://$ip:4747/video</code></div>
                                  <div><b>মাইক্রোফোন অডিও লিংক:</b> <code>http://$ip:4748/audio</code></div>
                                  <div style="margin-top:8px;">Zoom/Meet-এ ব্যবহার করতে OBS-এ <b>Browser Source</b> দিয়ে উপরের লিংক বসিয়ে <b>Start Virtual Camera</b> চাপুন → Zoom-এ নাম উঠবে: <b>OBS Virtual Camera</b></div>
                                  <div>মাইকের জন্য VB-Cable ব্যবহার করলে নাম উঠবে: <b>CABLE Output (VB-Audio Virtual Cable)</b></div>
                                  <div style="margin-top:10px;"><audio controls src="http://$ip:4748/audio"></audio></div>
                                </div>
                                </body></html>
                            """.trimIndent().toByteArray(Charsets.UTF_8)
                            val headers = "HTTP/1.1 200 OK\r\n" +
                                "Connection: close\r\n" +
                                "Content-Type: text/html; charset=utf-8\r\n" +
                                "Content-Length: ${html.size}\r\n\r\n"
                            out.write(headers.toByteArray(Charsets.US_ASCII))
                            out.write(html)
                            out.flush()
                        }
                    } catch (_: Exception) {
                    } finally {
                        if (!keptAlive) runCatching { sock.close() }
                    }
                }.start()
            }
        }.apply {
            name = "PCConnector-CamHttp"
            isDaemon = true
            start()
        }
    }

    private fun startAudioHttpServer() {
        if (audioServer != null && !audioServer!!.isClosed) return
        val ss = ServerSocket().apply {
            reuseAddress = true
            bind(java.net.InetSocketAddress(4748))
        }
        audioServer = ss
        Thread {
            while (!ss.isClosed) {
                val sock: Socket = try {
                    ss.accept()
                } catch (_: Exception) {
                    break
                }
                Thread {
                    var keptAlive = false
                    try {
                        sock.tcpNoDelay = true
                        sock.soTimeout = 3000
                        readHttpRequestPath(sock.getInputStream())
                        sock.soTimeout = 0
                        val out = BufferedOutputStream(sock.getOutputStream(), 8192)
                        val wavHeader = buildStreamingWavHeader(16000, 1, 16)
                        val headers = "HTTP/1.1 200 OK\r\n" +
                            "Connection: close\r\n" +
                            "Access-Control-Allow-Origin: *\r\n" +
                            "Cache-Control: no-cache, no-store\r\n" +
                            "Content-Type: audio/wav\r\n\r\n"
                        out.write(headers.toByteArray(Charsets.US_ASCII))
                        out.write(wavHeader)
                        out.flush()
                        audioClients.add(StreamClient(sock, out))
                        keptAlive = true
                    } catch (_: Exception) {
                    } finally {
                        if (!keptAlive) runCatching { sock.close() }
                    }
                }.start()
            }
        }.apply {
            name = "PCConnector-MicHttp"
            isDaemon = true
            start()
        }
    }

    private fun broadcastJpeg(jpeg: ByteArray) {
        if (videoClients.isEmpty()) return
        val header = ("--pccframe\r\n" +
            "Content-Type: image/jpeg\r\n" +
            "Content-Length: ${jpeg.size}\r\n\r\n").toByteArray(Charsets.US_ASCII)
        val tail = "\r\n".toByteArray(Charsets.US_ASCII)
        val dead = mutableListOf<StreamClient>()
        for (client in videoClients) {
            try {
                client.out.write(header)
                client.out.write(jpeg)
                client.out.write(tail)
                client.out.flush()
            } catch (_: Exception) {
                dead.add(client)
            }
        }
        if (dead.isNotEmpty()) {
            dead.forEach { runCatching { it.socket.close() } }
            videoClients.removeAll(dead.toSet())
        }
    }

    private fun broadcastAudio(pcm: ByteArray) {
        val dead = mutableListOf<StreamClient>()
        for (client in audioClients) {
            try {
                client.out.write(pcm)
                client.out.flush()
            } catch (_: Exception) {
                dead.add(client)
            }
        }
        if (dead.isNotEmpty()) {
            dead.forEach { runCatching { it.socket.close() } }
            audioClients.removeAll(dead.toSet())
        }
    }

    private fun buildStreamingWavHeader(sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
        val out = ByteArrayOutputStream(44)
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        fun writeIntLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF)
            out.write((v shr 24) and 0xFF)
        }
        fun writeShortLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeIntLE(0x7FFFFFFF)
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        writeIntLE(16)
        writeShortLE(1)
        writeShortLE(channels)
        writeIntLE(sampleRate)
        writeIntLE(byteRate)
        writeShortLE(blockAlign)
        writeShortLE(bitsPerSample)
        out.write("data".toByteArray(Charsets.US_ASCII))
        writeIntLE(0x7FFFFFFF)
        return out.toByteArray()
    }

    fun stopMicOnly() {
        isMicRunning = false
        val rec = audioRecord
        audioRecord = null
        if (rec != null) {
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }
        if (btScoStartedByUs) {
            btScoStartedByUs = false
            runCatching {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                @Suppress("DEPRECATION")
                am.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                am.stopBluetoothSco()
            }
        }
        audioClients.forEach {
            runCatching { it.out.close() }
            runCatching { it.socket.close() }
        }
        audioClients.clear()
        runCatching { audioServer?.close() }
        audioServer = null
    }

    fun stopAll() {
        isCameraRunning = false
        videoClients.forEach {
            runCatching { it.out.close() }
            runCatching { it.socket.close() }
        }
        videoClients.clear()
        runCatching { videoServer?.close() }
        videoServer = null

        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null

        bgThread?.quitSafely()
        bgThread = null
        bgHandler = null

        stopMicOnly()
    }
}
