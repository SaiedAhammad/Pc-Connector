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
 * Real-time low-latency PCM audio player for Windows 10/11 WASAPI loopback audio.
 * Strictly drops old frames whenever >3 chunks (~120ms) are queued so audio stays
 * synchronized in real time and never dumps stale audio after stopping.
 */
class AudioPlayerEngine(private val context: Context) {
    private var audioTrack: AudioTrack? = null
    private var writerThread: Thread? = null
    private val queue = LinkedBlockingQueue<ByteArray>(3)
    @Volatile private var active = false
    @Volatile var framesPlayed: Long = 0L
        private set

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
        stop()
        framesPlayed = 0L
        val sampleRate = 24000
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3840)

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
                .setBufferSizeInBytes(minBuf)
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
                        queue.poll(40, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                        break
                    } ?: continue
                    if (!active) break
                    runCatching {
                        val written = audioTrack?.write(chunk, 0, chunk.size) ?: 0
                        if (written > 0) framesPlayed++
                    }
                }
            }.apply {
                name = "PCConnector-AudioWriter"
                priority = Thread.MAX_PRIORITY
                isDaemon = true
                start()
            }
        }
    }

    fun writePcm(data: ByteArray) {
        if (!active || data.isEmpty()) return
        // Ultra-strict cap: drop older frames whenever >= 2 chunks (~80ms) are waiting
        while (queue.size >= 2) {
            queue.poll()
        }
        queue.offer(data)
    }

    fun stop() {
        active = false
        queue.clear()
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
    }
}
