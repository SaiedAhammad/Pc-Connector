package com.pcconnector.app.core

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack

/**
 * Low-latency PCM audio player for Windows 10/11 WASAPI loopback audio streamed over LAN (Item 11).
 * Expects 16-bit signed mono PCM at 24 kHz.
 */
class AudioPlayerEngine {
    private var audioTrack: AudioTrack? = null
    @Volatile private var active = false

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
            val track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.play()
            audioTrack = track
            active = true
        }
    }

    fun writePcm(data: ByteArray) {
        if (!active || data.isEmpty()) return
        runCatching {
            audioTrack?.write(data, 0, data.size)
        }
    }

    fun stop() {
        active = false
        runCatching {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        }
        audioTrack = null
    }
}
