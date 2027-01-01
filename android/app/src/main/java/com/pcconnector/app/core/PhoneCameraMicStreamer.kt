package com.pcconnector.app.core

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.ImageReader
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Built-in DroidCam-style wireless Phone Camera & Microphone streamer (zero extra Android deps).
 * Serves live JPEG MJPEG video on http://<PHONE_IP>:4747/video (works directly in Windows Browser,
 * VLC, OBS Studio Browser/Media Source for Zoom/Google Meet classes) and live WAV audio on
 * http://<PHONE_IP>:4748/audio (automatically using Bluetooth headset mic when connected).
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

    private val videoClients = CopyOnWriteArrayList<OutputStream>()
    private val audioClients = CopyOnWriteArrayList<OutputStream>()

    @Volatile var isCameraRunning: Boolean = false
        private set
    @Volatile var isMicRunning: Boolean = false
        private set
    @Volatile var useFrontCamera: Boolean = false
        private set
    @Volatile var lastError: String = ""
        private set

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

    val videoUrl: String get() = "http://${getLocalIp()}:4747/video"
    val audioUrl: String get() = "http://${getLocalIp()}:4748/audio"

    @SuppressLint("MissingPermission")
    fun startCamera(front: Boolean = false, withMic: Boolean = true): Boolean {
        stopAll()
        useFrontCamera = front
        lastError = ""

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

            val reader = ImageReader.newInstance(640, 480, ImageFormat.JPEG, 2)
            reader.setOnImageAvailableListener({ r ->
                val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val buf = img.planes[0].buffer
                    val bytes = ByteArray(buf.remaining())
                    buf.get(bytes)
                    broadcastJpeg(bytes)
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
                                lastError = "Camera session failed"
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

    @SuppressLint("MissingPermission")
    fun startMicOnly(): Boolean {
        if (isMicRunning) return true
        lastError = ""
        return try {
            startAudioHttpServer()
            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(3200)

            // Prefer Bluetooth headset microphone if connected
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            runCatching {
                @Suppress("DEPRECATION")
                if (am.isBluetoothScoAvailableOffCall) {
                    @Suppress("DEPRECATION")
                    am.startBluetoothSco()
                    @Suppress("DEPRECATION")
                    am.isBluetoothScoOn = true
                }
            }

            val rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                rec.release()
                throw IllegalStateException("Microphone initialization failed")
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
                    if (read > 0 && audioClients.isNotEmpty()) {
                        val copy = buf.copyOf(read)
                        broadcastAudio(copy)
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

    private fun startVideoHttpServer() {
        val ss = ServerSocket(4747)
        videoServer = ss
        Thread {
            while (!ss.isClosed) {
                val sock: Socket = try {
                    ss.accept()
                } catch (_: Exception) {
                    break
                }
                Thread {
                    runCatching {
                        val out = BufferedOutputStream(sock.getOutputStream())
                        val headers = "HTTP/1.0 200 OK\r\n" +
                            "Connection: close\r\n" +
                            "Cache-Control: no-cache\r\n" +
                            "Content-Type: multipart/x-mixed-replace; boundary=pccframe\r\n\r\n"
                        out.write(headers.toByteArray(Charsets.US_ASCII))
                        out.flush()
                        videoClients.add(out)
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
        val ss = ServerSocket(4748)
        audioServer = ss
        Thread {
            while (!ss.isClosed) {
                val sock: Socket = try {
                    ss.accept()
                } catch (_: Exception) {
                    break
                }
                Thread {
                    runCatching {
                        val out = BufferedOutputStream(sock.getOutputStream())
                        val wavHeader = buildStreamingWavHeader(16000, 1, 16)
                        val headers = "HTTP/1.0 200 OK\r\n" +
                            "Connection: close\r\n" +
                            "Cache-Control: no-cache\r\n" +
                            "Content-Type: audio/wav\r\n\r\n"
                        out.write(headers.toByteArray(Charsets.US_ASCII))
                        out.write(wavHeader)
                        out.flush()
                        audioClients.add(out)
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
        val dead = mutableListOf<OutputStream>()
        for (out in videoClients) {
            try {
                out.write(header)
                out.write(jpeg)
                out.write("\r\n".toByteArray(Charsets.US_ASCII))
                out.flush()
            } catch (_: Exception) {
                dead.add(out)
            }
        }
        if (dead.isNotEmpty()) videoClients.removeAll(dead.toSet())
    }

    private fun broadcastAudio(pcm: ByteArray) {
        val dead = mutableListOf<OutputStream>()
        for (out in audioClients) {
            try {
                out.write(pcm)
                out.flush()
            } catch (_: Exception) {
                dead.add(out)
            }
        }
        if (dead.isNotEmpty()) audioClients.removeAll(dead.toSet())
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
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            @Suppress("DEPRECATION")
            am.isBluetoothScoOn = false
            @Suppress("DEPRECATION")
            am.stopBluetoothSco()
        }
        audioClients.forEach { runCatching { it.close() } }
        audioClients.clear()
        runCatching { audioServer?.close() }
        audioServer = null
    }

    fun stopAll() {
        isCameraRunning = false
        videoClients.forEach { runCatching { it.close() } }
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
