package com.example.pes.binary

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

object PesBinaryUtils {

    fun readU16LE(data: ByteArray, offset: Int): Int {
        if (offset < 0 || offset + 2 > data.size) return 0
        return (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8)
    }

    fun readU32LE(data: ByteArray, offset: Int): Long {
        if (offset < 0 || offset + 4 > data.size) return 0L
        return (data[offset].toLong() and 0xFFL) or
            ((data[offset + 1].toLong() and 0xFFL) shl 8) or
            ((data[offset + 2].toLong() and 0xFFL) shl 16) or
            ((data[offset + 3].toLong() and 0xFFL) shl 24)
    }

    fun readI32LE(data: ByteArray, offset: Int): Int = readU32LE(data, offset).toInt()

    fun readF32LE(data: ByteArray, offset: Int): Float {
        if (offset < 0 || offset + 4 > data.size) return 0f
        return Float.fromBits(readI32LE(data, offset))
    }

    fun writeU16LE(data: ByteArray, offset: Int, value: Int) {
        if (offset < 0 || offset + 2 > data.size) return
        data[offset] = (value and 0xFF).toByte()
        data[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    fun writeU32LE(data: ByteArray, offset: Int, value: Long) {
        if (offset < 0 || offset + 4 > data.size) return
        data[offset] = (value and 0xFF).toByte()
        data[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        data[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        data[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    fun writeF32LE(data: ByteArray, offset: Int, value: Float) {
        writeU32LE(data, offset, value.toRawBits().toLong() and 0xFFFFFFFFL)
    }

    fun readAscii(data: ByteArray, offset: Int, maxLen: Int): String {
        if (offset < 0 || offset >= data.size) return ""
        val end = minOf(data.size, offset + maxLen)
        val sb = StringBuilder()
        for (i in offset until end) {
            val b = data[i].toInt() and 0xFF
            if (b == 0) break
            sb.append(if (b in 32..126) b.toChar() else '.')
        }
        return sb.toString()
    }

    fun writeNullTerminatedAscii(data: ByteArray, offset: Int, maxLen: Int, text: String) {
        if (offset < 0 || offset + maxLen > data.size) return
        val bytes = text.toByteArray(Charsets.UTF_8)
        for (i in 0 until maxLen) {
            data[offset + i] = if (i < bytes.size && i < maxLen - 1) bytes[i] else 0
        }
    }

    fun sha256Hex(data: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(data)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun alignUp(value: Long, alignment: Long): Long {
        if (alignment <= 1L) return value
        val rem = value % alignment
        return if (rem == 0L) value else value + (alignment - rem)
    }

    fun computeDiffRanges(before: ByteArray, after: ByteArray, label: String = "Modified Bytes"): List<BinaryDiffRange> {
        val minLen = minOf(before.size, after.size)
        val ranges = mutableListOf<BinaryDiffRange>()
        var runStart = -1
        for (i in 0 until minLen) {
            if (before[i] != after[i]) {
                if (runStart == -1) runStart = i
            } else if (runStart != -1) {
                ranges.add(BinaryDiffRange(runStart.toLong(), i - runStart, label))
                runStart = -1
            }
        }
        if (runStart != -1) {
            ranges.add(BinaryDiffRange(runStart.toLong(), minLen - runStart, label))
        }
        if (after.size != before.size) {
            val deltaLen = kotlin.math.abs(after.size - before.size)
            ranges.add(BinaryDiffRange(minLen.toLong(), deltaLen, "Size Delta (${before.size} -> ${after.size})"))
        }
        return ranges
    }

    fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
            bytes < 1024L * 1024L * 1024L -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
            else -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
        }
    }

    fun toLittleEndianBuffer(size: Int): ByteBuffer =
        ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
}
