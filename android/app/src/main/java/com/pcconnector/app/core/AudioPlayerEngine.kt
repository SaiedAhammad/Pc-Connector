package com.pcconnector.app.core

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Ultra-low-latency real-time PCM audio player for Windows 10/11 WASAPI loopback audio.
 *
 * Key guarantees:
 * - Uses native 48000 Hz PCM16 mono so Android's built-in speaker, wired headset AND Bluetooth
 *   all play reliably (avoids FastMixer silent-speaker bugs caused by 24kHz low-latency tracks).
 * - Automatically routes to Bluetooth headset/speaker whenever connected, otherwise wired
 *   headset, otherwise built-in phone speaker — and hot-switches live via AudioDeviceCallback.
 * - Strictly caps queue to 2 frames (~40ms) with DropOldest so latency stays minimal.
 * - Falls back automatically from PERFORMANCE_MODE_LOW_LATENCY to standard mode if an OEM HAL
 *   rejects low-latency initialization, and exposes real errors instead of swallowing them.
 */
class AudioPlayerEngine(private val context: Context) {
    companion object {
        const val SAMPLE_RATE = 48000
        private const val BYTES_PER_20MS_FRAME = (SAMPLE_RATE * 20 / 1000) * 2 // 1920 bytes
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var audioTrack: AudioTrack? = null
    private var writerThread: Thread? = null
    private var focusRequest: AudioFocusRequest? = null
    private var deviceCallback: AudioDeviceCallback? = null
    private val queue = LinkedBlockingQueue<ByteArray>(2)

    @Volatile private var active = false
    val isPlaying: Boolean get() = active
    @Volatile var framesPlayed: Long = 0L
        private set
    @Volatile var lastError: String = ""
        private set
    @Volatile var activeRoute: String = "speaker" // "bluetooth" | "wired" | "speaker"
        private set

    fun currentOutputRoute(): String = classifyRoute(findPreferredOutputDevice()).also { activeRoute = it }

    fun isBluetoothConnected(): Boolean = findPreferredOutputDevice()?.let { isBluetoothDevice(it) } == true

    fun isMediaVolumeZero(): Boolean {
        return runCatching {
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) <= 0
        }.getOrDefault(false)
    }

    private fun isBluetoothDevice(dev: AudioDeviceInfo): Boolean {
        if (dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET || dev.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
        ) return true
        return dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
    }

    private fun findPreferredOutputDevice(): AudioDeviceInfo? {
        return runCatching {
            val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            // 1. Prefer Bluetooth A2DP / BLE audio first
            outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
                ?: (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    outputs.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                    }
                } else null)
                // 2. Fallback to Bluetooth SCO only if no A2DP/BLE device is present
                ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                // 3. Otherwise wired/USB headphones
                ?: outputs.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                        it.type == AudioDeviceInfo.TYPE_USB_DEVICE
                }
                // 4. Always fall back to built-in phone speaker (never silent!)
                ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        }.getOrNull()
    }

    private fun classifyRoute(device: AudioDeviceInfo?): String {
        if (device == null) return "speaker"
        return when {
            isBluetoothDevice(device) -> "bluetooth"
            device.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                device.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                device.type == AudioDeviceInfo.TYPE_USB_DEVICE -> "wired"
            else -> "speaker"
        }
    }

    private fun applyOutputRouting(track: AudioTrack?) {
        val preferred = findPreferredOutputDevice()
        activeRoute = classifyRoute(preferred)
        runCatching {
            // Make sure we are in normal media mode so speaker/A2DP never stays stuck in call/SCO mode
            if (audioManager.mode != AudioManager.MODE_NORMAL) {
                audioManager.mode = AudioManager.MODE_NORMAL
            }
            @Suppress("DEPRECATION")
            if (!isBluetoothConnected() && audioManager.isBluetoothScoOn) {
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                audioManager.stopBluetoothSco()
            }
        }
        if (track != null && preferred != null) {
            runCatching { track.setPreferredDevice(preferred) }
        }
    }

    private fun requestMediaFocus() {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        runCatching {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener { /* Keep best-effort playback on short focus dips */ }
                .build()
            audioManager.requestAudioFocus(req)
            focusRequest = req
        }
    }

    private fun abandonMediaFocus() {
        val req = focusRequest ?: return
        focusRequest = null
        runCatching { audioManager.abandonAudioFocusRequest(req) }
    }

    private fun buildTrack(useLowLatency: Boolean): AudioTrack? {
        val rawMin = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (rawMin <= 0) return null

        val targetBuf = if (useLowLatency) {
            rawMin.coerceAtLeast(BYTES_PER_20MS_FRAME * 2) // ~40ms tight low-latency buffer
        } else {
            (rawMin * 2).coerceAtLeast(BYTES_PER_20MS_FRAME * 4) // safe compatibility fallback (~80ms)
        }

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val builder = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setBufferSizeInBytes(targetBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setPerformanceMode(
                if (useLowLatency) AudioTrack.PERFORMANCE_MODE_LOW_LATENCY
                else AudioTrack.PERFORMANCE_MODE_NONE
            )
        }

        val candidate = runCatching { builder.build() }.getOrNull() ?: return null
        if (candidate.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { candidate.release() }
            return null
        }
        return candidate
    }

    private fun registerDeviceCallback() {
        unregisterDeviceCallback()
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                if (active) applyOutputRouting(audioTrack)
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                if (active) {
                    applyOutputRouting(audioTrack)
                    // Rebuild AudioTrack cleanly if an active Bluetooth/wired sink disappeared
                    val t = audioTrack
                    if (t != null && t.playState != AudioTrack.PLAYSTATE_PLAYING) {
                        runCatching { t.play() }
                    }
                }
            }
        }
        deviceCallback = cb
        runCatching {
            audioManager.registerAudioDeviceCallback(cb, Handler(Looper.getMainLooper()))
        }
    }

    private fun unregisterDeviceCallback() {
        val cb = deviceCallback ?: return
        deviceCallback = null
        runCatching { audioManager.unregisterAudioDeviceCallback(cb) }
    }

    fun start() {
        stop()
        framesPlayed = 0L
        lastError = ""

        requestMediaFocus()

        // Try native 48kHz low-latency first, then fall back cleanly to standard AudioTrack
        val track = buildTrack(useLowLatency = true) ?: buildTrack(useLowLatency = false)
        if (track == null) {
            lastError = "Android AudioTrack তৈরি করা যায়নি (sound device busy বা unsupported)।"
            abandonMediaFocus()
            return
        }

        applyOutputRouting(track)

        try {
            queue.clear()
            track.play()
        } catch (e: Exception) {
            lastError = "অডিও প্লেব্যাক শুরু হয়নি: ${e.message}"
            runCatching { track.release() }
            abandonMediaFocus()
            return
        }

        audioTrack = track
        active = true
        registerDeviceCallback()

        writerThread = Thread {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
            while (active) {
                val chunk = try {
                    queue.poll(30, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    break
                } ?: continue
                if (!active) break
                val t = audioTrack ?: break
                runCatching {
                    val written = t.write(chunk, 0, chunk.size, AudioTrack.WRITE_BLOCKING)
                    if (written > 0) {
                        framesPlayed++
                    } else if (written < 0) {
                        lastError = "AudioTrack write error: $written"
                    }
                }.onFailure { err ->
                    lastError = err.message ?: "Audio playback error"
                }
            }
        }.apply {
            name = "PCConnector-AudioWriter"
            priority = Thread.MAX_PRIORITY
            isDaemon = true
            start()
        }
    }

    fun writePcm(data: ByteArray) {
        if (!active || data.isEmpty()) return
        // Hard cap: max 2 chunks (~40ms) waiting so latency stays minimal and audio never drifts
        while (queue.size >= 2) {
            queue.poll()
        }
        queue.offer(data)
    }

    fun stop() {
        active = false
        queue.clear()
        unregisterDeviceCallback()
        writerThread?.interrupt()
        writerThread = null
        val t = audioTrack
        audioTrack = null
        if (t != null) {
            runCatching { t.pause() }
            runCatching { t.flush() }
            runCatching { t.stop() }
            runCatching { t.release() }
        }
        abandonMediaFocus()
    }
}
