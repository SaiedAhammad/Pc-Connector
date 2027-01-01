package com.pcconnector.app.core

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Low-latency non-blocking PCM audio player for Windows 10/11 WASAPI loopback audio (Item 11).
 * Uses a dedicated writer thread so AudioTrack.write() never blocks the TCP read loop.
 * Automatically routes to connected Bluetooth headphones/speakers via USAGE_MEDIA.
 */
class AudioPlayerEngine(private val context: Context) {
    private var audioTrack: AudioTrack? = null
    private var writerThread: Thread? = null
    private val queue = LinkedBlockingQueue<ByteArray>(40)
    @Volatile private var active = false

    fun isBluetoothConnected(): Boolean {
        return runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val devices = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            devices.any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        (it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
            }
        }.getOrDefault(false)
    }

    fun start() {
        if (active) return
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        val format = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        runCatching {
            val builder = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            }
            val track = builder.build()
            queue.clear()
            track.play()
            audioTrack = track
            active = true

            writerThread = Thread {
                while (active) {
                    val chunk = try {
                        queue.poll(100, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                        break
                    } ?: continue
                    if (!active) break
                    runCatching {
                        audioTrack?.write(chunk, 0, chunk.size)
                    }
                }
            }.apply {
                name = "PCConnector-AudioWriter"
                isDaemon = true
                start()
            }
        }
    }

    fun writePcm(data: ByteArray) {
        if (!active || data.isEmpty()) return
        // Drop oldest frame if queue backs up to keep latency crisp (<200ms)
        if (!queue.offer(data)) {
            queue.poll()
            queue.offer(data)
        }
    }

    fun stop() {
        active = false
        queue.clear()
        writerThread?.interrupt()
        writerThread = null
        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        }
        audioTrack = null
    }
}
