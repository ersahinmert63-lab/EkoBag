package com.antigravity.ekobag.net

import java.io.DataInputStream
import java.io.EOFException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object WireProtocol {

    data class Frame(val type: Byte, val payload: ByteArray)

    fun writeFrame(out: OutputStream, type: Byte, payload: ByteArray) {
        val len = 1 + payload.size
        val header = ByteBuffer.allocate(5).order(ByteOrder.BIG_ENDIAN)
            .putInt(len)
            .put(type)
            .array()
        out.write(header)
        if (payload.isNotEmpty()) out.write(payload)
        out.flush()
    }

    fun writeVideoFrame(out: OutputStream, type: Byte, ptsUs: Long, payload: ByteArray) {
        val len = 1 + 8 + payload.size
        val header = ByteBuffer.allocate(13).order(ByteOrder.BIG_ENDIAN)
            .putInt(len)
            .put(type)
            .putLong(ptsUs)
            .array()
        out.write(header)
        if (payload.isNotEmpty()) out.write(payload)
        out.flush()
    }

    fun readFrame(input: DataInputStream): Frame? {
        return try {
            val len = input.readInt()
            if (len < 1 || len > 32 * 1024 * 1024) return null
            val type = input.readByte()
            val payload = ByteArray(len - 1)
            if (payload.isNotEmpty()) input.readFully(payload)
            Frame(type, payload)
        } catch (_: EOFException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    fun readVideoFrame(input: DataInputStream): Triple<Byte, Long, ByteArray>? {
        return try {
            val len = input.readInt()
            if (len < 9 || len > 32 * 1024 * 1024) return null
            val type = input.readByte()
            val ptsUs = input.readLong()
            val payload = ByteArray(len - 9)
            if (payload.isNotEmpty()) input.readFully(payload)
            Triple(type, ptsUs, payload)
        } catch (_: Exception) {
            null
        }
    }
}
