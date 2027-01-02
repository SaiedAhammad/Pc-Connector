package com.pcconnector.app.core

import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.cert.X509Certificate

object Protocol {
    const val MAGIC_0: Byte = 0x50 // 'P'
    const val MAGIC_1: Byte = 0x43 // 'C'
    const val VERSION: Byte = 0x01

    const val DISCOVERY_PORT = 45820
    const val TLS_PORT = 45821
    const val MAX_FRAME_SIZE = 16 * 1024 * 1024 // 16 MiB
    const val FILE_CHUNK_SIZE = 64 * 1024       // 64 KiB
    const val TRANSFER_ID_LEN = 36

    // Security, Pairing & Handshake
    const val TYPE_HELLO: Byte = 0x01
    const val TYPE_HELLO_ACK: Byte = 0x02
    const val TYPE_PAIR_REQUEST: Byte = 0x03
    const val TYPE_PAIR_RESULT: Byte = 0x04
    const val TYPE_CONNECT_REQUEST: Byte = 0x05
    const val TYPE_CONNECT_DECISION: Byte = 0x06
    const val TYPE_PING: Byte = 0x07
    const val TYPE_PONG: Byte = 0x08
    const val TYPE_DISCONNECT: Byte = 0x09
    const val TYPE_ERROR: Byte = 0x0A

    // Input Control (Item 4)
    const val TYPE_MOUSE_MOVE: Byte = 0x10
    const val TYPE_MOUSE_BUTTON: Byte = 0x11
    const val TYPE_MOUSE_SCROLL: Byte = 0x12
    const val TYPE_KEY_TEXT: Byte = 0x13
    const val TYPE_KEY_COMBO: Byte = 0x14
    const val TYPE_KEY_EVENT: Byte = 0x15
    const val TYPE_CLIPBOARD_SYNC: Byte = 0x16

    // File Transfer, Notes & Bubble Drop (Items 5 & 6)
    const val TYPE_FILE_OFFER: Byte = 0x20
    const val TYPE_FILE_OFFER_ACK: Byte = 0x21
    const val TYPE_FILE_CHUNK: Byte = 0x22
    const val TYPE_FILE_COMPLETE: Byte = 0x23
    const val TYPE_FILE_CANCEL: Byte = 0x24
    const val TYPE_NOTE_SEND: Byte = 0x25
    const val TYPE_BUBBLE_PREVIEW: Byte = 0x26
    const val TYPE_BUBBLE_COMMIT: Byte = 0x27
    const val TYPE_BUBBLE_CANCEL: Byte = 0x28
    const val TYPE_PC_FILES_LIST_REQ: Byte = 0x29
    const val TYPE_PC_FILES_LIST_RES: Byte = 0x2A
    const val TYPE_PC_FILE_PULL_REQ: Byte = 0x2B

    // Media, Browser, Apps, Slides & Volume (Item 8)
    const val TYPE_MEDIA_ACTION: Byte = 0x30
    const val TYPE_VOLUME_DELTA: Byte = 0x31
    const val TYPE_SLIDE_ACTION: Byte = 0x33
    const val TYPE_APP_LIST_REQ: Byte = 0x34
    const val TYPE_APP_LIST_RES: Byte = 0x35
    const val TYPE_APP_LAUNCH: Byte = 0x36
    const val TYPE_APP_SWITCH: Byte = 0x37

    // Power Controls (Item 9)
    const val TYPE_POWER_ACTION: Byte = 0x40

    // Guest QR Download Link (Item 10)
    const val TYPE_GUEST_LINK_CREATE: Byte = 0x48
    const val TYPE_GUEST_LINK_INFO: Byte = 0x49
    const val TYPE_GUEST_LINK_REVOKE: Byte = 0x4A

    // PC Audio, Remote Screen, System Stats, Gamepad & Graphics Tablet (Items 11-15)
    const val TYPE_SYS_STATS_REQ: Byte = 0x50
    const val TYPE_SYS_STATS_RES: Byte = 0x51
    const val TYPE_SCREEN_CONTROL: Byte = 0x52
    const val TYPE_SCREEN_FRAME: Byte = 0x53
    const val TYPE_SCREEN_TOUCH: Byte = 0x54
    const val TYPE_AUDIO_CONTROL: Byte = 0x55
    const val TYPE_AUDIO_PCM: Byte = 0x56
    const val TYPE_GAMEPAD_STATE: Byte = 0x57
    const val TYPE_TABLET_POINTER: Byte = 0x58
    const val TYPE_RECORDER_CONTROL: Byte = 0x59

    data class Frame(val type: Byte, val payload: ByteArray) {
        fun asJson(): JSONObject = if (payload.isEmpty()) {
            JSONObject()
        } else {
            JSONObject(payload.toString(Charsets.UTF_8))
        }
    }

    @Throws(IOException::class)
    fun writeJsonFrame(out: DataOutputStream, type: Byte, json: JSONObject) {
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        writeFrame(out, type, bytes)
    }

    @Throws(IOException::class)
    fun writeFrame(out: DataOutputStream, type: Byte, payload: ByteArray) {
        if (payload.size > MAX_FRAME_SIZE) {
            throw IOException("Payload exceeds max frame size: ${payload.size}")
        }
        val header = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
        header.put(MAGIC_0)
        header.put(MAGIC_1)
        header.put(VERSION)
        header.put(type)
        header.putInt(payload.size)
        out.write(header.array())
        if (payload.isNotEmpty()) {
            out.write(payload)
        }
        out.flush()
    }

    @Throws(IOException::class)
    fun readFrame(input: DataInputStream): Frame {
        val header = ByteArray(8)
        input.readFully(header)
        if (header[0] != MAGIC_0 || header[1] != MAGIC_1) {
            throw IOException("Invalid PC Connector frame magic")
        }
        if (header[2] != VERSION) {
            throw IOException("Unsupported protocol version: ${header[2]}")
        }
        val type = header[3]
        val length = ByteBuffer.wrap(header, 4, 4).order(ByteOrder.BIG_ENDIAN).int
        if (length < 0 || length > MAX_FRAME_SIZE) {
            throw IOException("Invalid frame length: $length")
        }
        val payload = ByteArray(length)
        if (length > 0) {
            input.readFully(payload)
        }
        return Frame(type, payload)
    }

    fun buildFileChunkPayload(transferId: String, offset: Long, data: ByteArray, dataLength: Int): ByteArray {
        val idBytes = transferId.padEnd(TRANSFER_ID_LEN, ' ').substring(0, TRANSFER_ID_LEN)
            .toByteArray(Charsets.US_ASCII)
        val buffer = ByteBuffer.allocate(TRANSFER_ID_LEN + 8 + dataLength)
            .order(ByteOrder.BIG_ENDIAN)
        buffer.put(idBytes)
        buffer.putLong(offset)
        buffer.put(data, 0, dataLength)
        return buffer.array()
    }

    data class FileChunk(val transferId: String, val offset: Long, val data: ByteArray)

    fun parseFileChunkPayload(payload: ByteArray): FileChunk {
        if (payload.size < TRANSFER_ID_LEN + 8) {
            throw IOException("Truncated FILE_CHUNK frame")
        }
        val transferId = String(payload, 0, TRANSFER_ID_LEN, Charsets.US_ASCII).trim()
        val offset = ByteBuffer.wrap(payload, TRANSFER_ID_LEN, 8).order(ByteOrder.BIG_ENDIAN).long
        val dataStart = TRANSFER_ID_LEN + 8
        val data = payload.copyOfRange(dataStart, payload.size)
        return FileChunk(transferId, offset, data)
    }

    fun certificateFingerprint(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    fun normalizeFingerprint(fp: String): String {
        return fp.trim().uppercase().replace(" ", "")
    }
}
