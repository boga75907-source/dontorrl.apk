package com.example.pes.binary

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater

data class PesZlibUnwrapResult(
    val wasCompressed: Boolean,
    val hasWesysHeader: Boolean,
    val headerPrefix: ByteArray,
    val decompressedBytes: ByteArray,
    val declaredUncompressedSize: Long,
    val declaredCompressedSize: Long
)

object PesZlibCodec {

    private val WESYS_BYTES = "WESYS".toByteArray(Charsets.US_ASCII)

    fun isWesysZlib(data: ByteArray): Boolean {
        if (data.size < 18) return false
        return data[3] == WESYS_BYTES[0] &&
            data[4] == WESYS_BYTES[1] &&
            data[5] == WESYS_BYTES[2] &&
            data[6] == WESYS_BYTES[3] &&
            data[7] == WESYS_BYTES[4] &&
            (data[16].toInt() and 0xFF) == 0x78
    }

    fun isRawZlib(data: ByteArray): Boolean {
        if (data.size < 6) return false
        val b0 = data[0].toInt() and 0xFF
        val b1 = data[1].toInt() and 0xFF
        return b0 == 0x78 && (b1 == 0x01 || b1 == 0x5E || b1 == 0x9C || b1 == 0xDA)
    }

    fun unwrapIfCompressed(data: ByteArray): PesZlibUnwrapResult {
        if (isWesysZlib(data)) {
            val prefix = data.copyOfRange(0, 8)
            val compSize = PesBinaryUtils.readU32LE(data, 8)
            val uncompSize = PesBinaryUtils.readU32LE(data, 12)
            val end = minOf(data.size, 16 + compSize.toInt()).let { if (it <= 16) data.size else it }
            val raw = inflateBytes(data, 16, end - 16)
            return PesZlibUnwrapResult(
                wasCompressed = true,
                hasWesysHeader = true,
                headerPrefix = prefix,
                decompressedBytes = raw,
                declaredUncompressedSize = uncompSize,
                declaredCompressedSize = compSize
            )
        }
        if (isRawZlib(data)) {
            val raw = inflateBytes(data, 0, data.size)
            return PesZlibUnwrapResult(
                wasCompressed = true,
                hasWesysHeader = false,
                headerPrefix = ByteArray(0),
                decompressedBytes = raw,
                declaredUncompressedSize = raw.size.toLong(),
                declaredCompressedSize = data.size.toLong()
            )
        }
        return PesZlibUnwrapResult(
            wasCompressed = false,
            hasWesysHeader = false,
            headerPrefix = ByteArray(0),
            decompressedBytes = data,
            declaredUncompressedSize = data.size.toLong(),
            declaredCompressedSize = data.size.toLong()
        )
    }

    fun rewrap(rawBytes: ByteArray, unwrapInfo: PesZlibUnwrapResult): ByteArray {
        if (!unwrapInfo.wasCompressed) return rawBytes
        val compressed = deflateBytes(rawBytes)
        if (!unwrapInfo.hasWesysHeader) return compressed
        val out = ByteArray(16 + compressed.size)
        val prefix = if (unwrapInfo.headerPrefix.size == 8) {
            unwrapInfo.headerPrefix
        } else {
            byteArrayOf(0x00, 0x01, 0x01, 'W'.code.toByte(), 'E'.code.toByte(), 'S'.code.toByte(), 'Y'.code.toByte(), 'S'.code.toByte())
        }
        System.arraycopy(prefix, 0, out, 0, 8)
        PesBinaryUtils.writeU32LE(out, 8, compressed.size.toLong())
        PesBinaryUtils.writeU32LE(out, 12, rawBytes.size.toLong())
        System.arraycopy(compressed, 0, out, 16, compressed.size)
        return out
    }

    fun wrapWesys(rawBytes: ByteArray, flagByte0: Byte = 0x00, flagByte1: Byte = 0x01, flagByte2: Byte = 0x01): ByteArray {
        val prefix = byteArrayOf(
            flagByte0, flagByte1, flagByte2,
            'W'.code.toByte(), 'E'.code.toByte(), 'S'.code.toByte(), 'Y'.code.toByte(), 'S'.code.toByte()
        )
        val compressed = deflateBytes(rawBytes)
        val out = ByteArray(16 + compressed.size)
        System.arraycopy(prefix, 0, out, 0, 8)
        PesBinaryUtils.writeU32LE(out, 8, compressed.size.toLong())
        PesBinaryUtils.writeU32LE(out, 12, rawBytes.size.toLong())
        System.arraycopy(compressed, 0, out, 16, compressed.size)
        return out
    }

    fun inflateBytes(data: ByteArray, offset: Int, length: Int): ByteArray {
        val inflater = Inflater()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        return try {
            inflater.setInput(data, offset, length)
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    out.write(buf, 0, count)
                }
            }
            out.toByteArray()
        } finally {
            inflater.end()
        }
    }

    fun deflateBytes(raw: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        return try {
            deflater.setInput(raw)
            deflater.finish()
            while (!deflater.finished()) {
                val count = deflater.deflate(buf)
                if (count > 0) out.write(buf, 0, count) else break
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }
}
