package com.example.pes.binary

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt

enum class TextureFormatKind(val label: String) {
    DDS_DXT1("DDS DXT1"),
    DDS_DXT3("DDS DXT3"),
    DDS_DXT5("DDS DXT5"),
    DDS_RGBA8888("DDS RGBA8888"),
    DDS_BGRA8888("DDS BGRA8888"),
    PNG("PNG"),
    BMP("BMP"),
    TGA("TGA"),
    UNKNOWN("UNKNOWN")
}

data class DecodedTexture(
    val width: Int,
    val height: Int,
    val argbPixels: IntArray,
    val sourceFormat: TextureFormatKind,
    val mipMapCount: Int = 1,
    val fourCC: String = "",
    val originalBytes: ByteArray = ByteArray(0),
    val embeddedOffset: Long = 0L
)

object DdsAndImageCodec {

    private const val DDS_MAGIC = 0x20534444L // "DDS "
    private const val DDPF_FOURCC = 0x4L

    fun isDds(data: ByteArray, offset: Int = 0): Boolean {
        if (offset < 0 || offset + 128 > data.size) return false
        return data[offset] == 'D'.code.toByte() &&
            data[offset + 1] == 'D'.code.toByte() &&
            data[offset + 2] == 'S'.code.toByte() &&
            data[offset + 3] == ' '.code.toByte() &&
            PesBinaryUtils.readU32LE(data, offset + 4) == 124L
    }

    fun isPng(data: ByteArray): Boolean {
        return data.size >= 8 &&
            (data[0].toInt() and 0xFF) == 0x89 &&
            data[1] == 'P'.code.toByte() &&
            data[2] == 'N'.code.toByte() &&
            data[3] == 'G'.code.toByte()
    }

    fun isBmp(data: ByteArray): Boolean {
        return data.size >= 54 && data[0] == 'B'.code.toByte() && data[1] == 'M'.code.toByte()
    }

    fun isTga(data: ByteArray, fileName: String = ""): Boolean {
        if (data.size < 18) return false
        val footerStr = if (data.size >= 26) {
            PesBinaryUtils.readAscii(data, data.size - 18, 18)
        } else ""
        if (footerStr.startsWith("TRUEVISION-XFILE")) return true
        val imageType = data[2].toInt() and 0xFF
        val bpp = data[16].toInt() and 0xFF
        val w = PesBinaryUtils.readU16LE(data, 12)
        val h = PesBinaryUtils.readU16LE(data, 14)
        return (imageType == 2 || imageType == 10) && (bpp == 24 || bpp == 32) &&
            w in 1..4096 && h in 1..4096 && fileName.lowercase().endsWith(".tga")
    }

    fun findEmbeddedDdsOffsets(data: ByteArray): List<Long> {
        val offsets = mutableListOf<Long>()
        var i = 0
        while (i + 128 <= data.size) {
            if (isDds(data, i)) {
                offsets.add(i.toLong())
                i += 128
            } else {
                i += 4
            }
        }
        return offsets
    }

    fun computeDdsPayloadSize(data: ByteArray, offset: Int): Int {
        if (!isDds(data, offset)) return 0
        val height = PesBinaryUtils.readU32LE(data, offset + 12).toInt()
        val width = PesBinaryUtils.readU32LE(data, offset + 16).toInt()
        val mipCount = maxOf(1, PesBinaryUtils.readU32LE(data, offset + 28).toInt())
        val pfFlags = PesBinaryUtils.readU32LE(data, offset + 80)
        val fourCC = PesBinaryUtils.readAscii(data, offset + 84, 4)
        val bitCount = PesBinaryUtils.readU32LE(data, offset + 88).toInt()

        var total = 128
        var w = width
        var h = height
        for (m in 0 until mipCount) {
            val levelBytes = if ((pfFlags and DDPF_FOURCC) != 0L) {
                val blockSize = if (fourCC == "DXT1") 8 else 16
                val bw = maxOf(1, (w + 3) / 4)
                val bh = maxOf(1, (h + 3) / 4)
                bw * bh * blockSize
            } else {
                val bytesPerPx = maxOf(1, bitCount / 8)
                w * h * bytesPerPx
            }
            total += levelBytes
            w = maxOf(1, w / 2)
            h = maxOf(1, h / 2)
        }
        return minOf(total, data.size - offset)
    }

    fun decodeDds(data: ByteArray, offset: Int = 0): DecodedTexture? {
        if (!isDds(data, offset)) return null
        val height = PesBinaryUtils.readU32LE(data, offset + 12).toInt()
        val width = PesBinaryUtils.readU32LE(data, offset + 16).toInt()
        if (width <= 0 || height <= 0 || width > 4096 || height > 4096) return null
        val mipCount = maxOf(1, PesBinaryUtils.readU32LE(data, offset + 28).toInt())
        val pfFlags = PesBinaryUtils.readU32LE(data, offset + 80)
        val fourCC = PesBinaryUtils.readAscii(data, offset + 84, 4)
        val rgbBitCount = PesBinaryUtils.readU32LE(data, offset + 88).toInt()
        val rMask = PesBinaryUtils.readU32LE(data, offset + 92)

        val pixelOffset = offset + 128
        val pixels = IntArray(width * height)
        val formatKind: TextureFormatKind

        if ((pfFlags and DDPF_FOURCC) != 0L) {
            when (fourCC) {
                "DXT1" -> {
                    formatKind = TextureFormatKind.DDS_DXT1
                    decodeDxt1(data, pixelOffset, width, height, pixels)
                }
                "DXT3" -> {
                    formatKind = TextureFormatKind.DDS_DXT3
                    decodeDxt3(data, pixelOffset, width, height, pixels)
                }
                "DXT5" -> {
                    formatKind = TextureFormatKind.DDS_DXT5
                    decodeDxt5(data, pixelOffset, width, height, pixels)
                }
                else -> return null
            }
        } else if (rgbBitCount == 32) {
            val isRgbaOrder = rMask == 0x000000FFL
            formatKind = if (isRgbaOrder) TextureFormatKind.DDS_RGBA8888 else TextureFormatKind.DDS_BGRA8888
            var p = pixelOffset
            for (i in pixels.indices) {
                if (p + 4 > data.size) break
                val c0 = data[p].toInt() and 0xFF
                val c1 = data[p + 1].toInt() and 0xFF
                val c2 = data[p + 2].toInt() and 0xFF
                val c3 = data[p + 3].toInt() and 0xFF
                pixels[i] = if (isRgbaOrder) {
                    (c3 shl 24) or (c0 shl 16) or (c1 shl 8) or c2
                } else {
                    (c3 shl 24) or (c2 shl 16) or (c1 shl 8) or c0
                }
                p += 4
            }
        } else {
            return null
        }

        val payloadLen = computeDdsPayloadSize(data, offset)
        return DecodedTexture(
            width = width,
            height = height,
            argbPixels = pixels,
            sourceFormat = formatKind,
            mipMapCount = mipCount,
            fourCC = fourCC,
            originalBytes = data.copyOfRange(offset, offset + payloadLen),
            embeddedOffset = offset.toLong()
        )
    }

    fun encodeDds(
        width: Int,
        height: Int,
        argbPixels: IntArray,
        format: TextureFormatKind = TextureFormatKind.DDS_DXT5,
        mipMapCount: Int = 1
    ): ByteArray {
        val useFourCC = format == TextureFormatKind.DDS_DXT1 ||
            format == TextureFormatKind.DDS_DXT3 ||
            format == TextureFormatKind.DDS_DXT5

        val levels = mutableListOf<ByteArray>()
        var lw = width
        var lh = height
        var levelPixels = argbPixels
        val safeMips = maxOf(1, mipMapCount)

        for (m in 0 until safeMips) {
            val encodedLevel = when (format) {
                TextureFormatKind.DDS_DXT1 -> encodeDxt1(lw, lh, levelPixels)
                TextureFormatKind.DDS_DXT3 -> encodeDxt3(lw, lh, levelPixels)
                TextureFormatKind.DDS_DXT5 -> encodeDxt5(lw, lh, levelPixels)
                TextureFormatKind.DDS_RGBA8888 -> encodeUncompressed32(levelPixels, rgbaOrder = true)
                else -> encodeUncompressed32(levelPixels, rgbaOrder = false)
            }
            levels.add(encodedLevel)
            if (m + 1 < safeMips && (lw > 1 || lh > 1)) {
                val nextW = maxOf(1, lw / 2)
                val nextH = maxOf(1, lh / 2)
                levelPixels = downsampleBox(levelPixels, lw, lh, nextW, nextH)
                lw = nextW
                lh = nextH
            } else if (m + 1 < safeMips) {
                break
            }
        }

        val totalPayload = levels.sumOf { it.size }
        val out = ByteArray(128 + totalPayload)
        PesBinaryUtils.writeU32LE(out, 0, DDS_MAGIC)
        PesBinaryUtils.writeU32LE(out, 4, 124L)
        val flags = 0x1L or 0x2L or 0x4L or 0x1000L or (if (levels.size > 1) 0x20000L else 0L) or (if (useFourCC) 0x80000L else 0x8L)
        PesBinaryUtils.writeU32LE(out, 8, flags)
        PesBinaryUtils.writeU32LE(out, 12, height.toLong())
        PesBinaryUtils.writeU32LE(out, 16, width.toLong())
        PesBinaryUtils.writeU32LE(out, 20, levels.first().size.toLong())
        PesBinaryUtils.writeU32LE(out, 28, levels.size.toLong())
        PesBinaryUtils.writeU32LE(out, 76, 32L) // ddspf.dwSize

        if (useFourCC) {
            PesBinaryUtils.writeU32LE(out, 80, DDPF_FOURCC)
            val fcc = when (format) {
                TextureFormatKind.DDS_DXT1 -> "DXT1"
                TextureFormatKind.DDS_DXT3 -> "DXT3"
                else -> "DXT5"
            }
            fcc.toByteArray(Charsets.US_ASCII).copyInto(out, 84)
        } else {
            PesBinaryUtils.writeU32LE(out, 80, 0x41L) // RGB | ALPHAPIXELS
            PesBinaryUtils.writeU32LE(out, 88, 32L)
            if (format == TextureFormatKind.DDS_RGBA8888) {
                PesBinaryUtils.writeU32LE(out, 92, 0x000000FFL)
                PesBinaryUtils.writeU32LE(out, 96, 0x0000FF00L)
                PesBinaryUtils.writeU32LE(out, 100, 0x00FF0000L)
                PesBinaryUtils.writeU32LE(out, 104, 0xFF000000L)
            } else {
                PesBinaryUtils.writeU32LE(out, 92, 0x00FF0000L)
                PesBinaryUtils.writeU32LE(out, 96, 0x0000FF00L)
                PesBinaryUtils.writeU32LE(out, 100, 0x000000FFL)
                PesBinaryUtils.writeU32LE(out, 104, 0xFF000000L)
            }
        }
        PesBinaryUtils.writeU32LE(out, 108, if (levels.size > 1) 0x401008L else 0x1000L)

        var pos = 128
        for (lvl in levels) {
            System.arraycopy(lvl, 0, out, pos, lvl.size)
            pos += lvl.size
        }
        return out
    }

    fun decodeBmp(data: ByteArray): DecodedTexture? {
        if (!isBmp(data)) return null
        val pixelOffset = PesBinaryUtils.readU32LE(data, 10).toInt()
        val width = PesBinaryUtils.readI32LE(data, 18)
        val rawHeight = PesBinaryUtils.readI32LE(data, 22)
        val topDown = rawHeight < 0
        val height = abs(rawHeight)
        val bpp = PesBinaryUtils.readU16LE(data, 28)
        if (width <= 0 || height <= 0 || (bpp != 24 && bpp != 32)) return null

        val bytesPerPixel = bpp / 8
        val rowStride = ((width * bpp + 31) / 32) * 4
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val srcY = if (topDown) y else (height - 1 - y)
            val rowOff = pixelOffset + srcY * rowStride
            for (x in 0 until width) {
                val p = rowOff + x * bytesPerPixel
                if (p + bytesPerPixel > data.size) break
                val b = data[p].toInt() and 0xFF
                val g = data[p + 1].toInt() and 0xFF
                val r = data[p + 2].toInt() and 0xFF
                val a = if (bytesPerPixel == 4) (data[p + 3].toInt() and 0xFF) else 0xFF
                pixels[y * width + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return DecodedTexture(width, height, pixels, TextureFormatKind.BMP, originalBytes = data)
    }

    fun encodeBmp(width: Int, height: Int, argbPixels: IntArray): ByteArray {
        val rowStride = width * 4
        val pixelDataSize = rowStride * height
        val out = ByteArray(54 + pixelDataSize)
        out[0] = 'B'.code.toByte()
        out[1] = 'M'.code.toByte()
        PesBinaryUtils.writeU32LE(out, 2, (54 + pixelDataSize).toLong())
        PesBinaryUtils.writeU32LE(out, 10, 54L)
        PesBinaryUtils.writeU32LE(out, 14, 40L)
        PesBinaryUtils.writeU32LE(out, 18, width.toLong())
        PesBinaryUtils.writeU32LE(out, 22, height.toLong())
        PesBinaryUtils.writeU16LE(out, 26, 1)
        PesBinaryUtils.writeU16LE(out, 28, 32)
        PesBinaryUtils.writeU32LE(out, 34, pixelDataSize.toLong())

        var pos = 54
        for (y in (height - 1) downTo 0) {
            for (x in 0 until width) {
                val argb = argbPixels[y * width + x]
                out[pos] = (argb and 0xFF).toByte()
                out[pos + 1] = ((argb ushr 8) and 0xFF).toByte()
                out[pos + 2] = ((argb ushr 16) and 0xFF).toByte()
                out[pos + 3] = ((argb ushr 24) and 0xFF).toByte()
                pos += 4
            }
        }
        return out
    }

    fun decodeTga(data: ByteArray): DecodedTexture? {
        if (data.size < 18) return null
        val idLen = data[0].toInt() and 0xFF
        val imageType = data[2].toInt() and 0xFF
        val width = PesBinaryUtils.readU16LE(data, 12)
        val height = PesBinaryUtils.readU16LE(data, 14)
        val bpp = data[16].toInt() and 0xFF
        val descriptor = data[17].toInt() and 0xFF
        val topOrigin = (descriptor and 0x20) != 0
        if (width <= 0 || height <= 0 || (bpp != 24 && bpp != 32)) return null
        if (imageType != 2 && imageType != 10) return null

        val bytesPerPx = bpp / 8
        val totalPixels = width * height
        val rawPixels = IntArray(totalPixels)
        var pos = 18 + idLen

        if (imageType == 2) {
            for (i in 0 until totalPixels) {
                if (pos + bytesPerPx > data.size) break
                val b = data[pos].toInt() and 0xFF
                val g = data[pos + 1].toInt() and 0xFF
                val r = data[pos + 2].toInt() and 0xFF
                val a = if (bytesPerPx == 4) (data[pos + 3].toInt() and 0xFF) else 0xFF
                rawPixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                pos += bytesPerPx
            }
        } else {
            var idx = 0
            while (idx < totalPixels && pos < data.size) {
                val packet = data[pos++].toInt() and 0xFF
                val count = (packet and 0x7F) + 1
                if ((packet and 0x80) != 0) {
                    if (pos + bytesPerPx > data.size) break
                    val b = data[pos].toInt() and 0xFF
                    val g = data[pos + 1].toInt() and 0xFF
                    val r = data[pos + 2].toInt() and 0xFF
                    val a = if (bytesPerPx == 4) (data[pos + 3].toInt() and 0xFF) else 0xFF
                    val color = (a shl 24) or (r shl 16) or (g shl 8) or b
                    pos += bytesPerPx
                    for (k in 0 until count) {
                        if (idx < totalPixels) rawPixels[idx++] = color
                    }
                } else {
                    for (k in 0 until count) {
                        if (pos + bytesPerPx > data.size || idx >= totalPixels) break
                        val b = data[pos].toInt() and 0xFF
                        val g = data[pos + 1].toInt() and 0xFF
                        val r = data[pos + 2].toInt() and 0xFF
                        val a = if (bytesPerPx == 4) (data[pos + 3].toInt() and 0xFF) else 0xFF
                        rawPixels[idx++] = (a shl 24) or (r shl 16) or (g shl 8) or b
                        pos += bytesPerPx
                    }
                }
            }
        }

        val ordered = if (topOrigin) rawPixels else {
            IntArray(totalPixels).also { dst ->
                for (y in 0 until height) {
                    System.arraycopy(rawPixels, (height - 1 - y) * width, dst, y * width, width)
                }
            }
        }
        return DecodedTexture(width, height, ordered, TextureFormatKind.TGA, originalBytes = data)
    }

    fun encodeTga(width: Int, height: Int, argbPixels: IntArray): ByteArray {
        val footer = "TRUEVISION-XFILE.\u0000".toByteArray(Charsets.US_ASCII)
        val out = ByteArray(18 + width * height * 4 + 8 + footer.size)
        out[2] = 2 // uncompressed true-color
        PesBinaryUtils.writeU16LE(out, 12, width)
        PesBinaryUtils.writeU16LE(out, 14, height)
        out[16] = 32
        out[17] = 0x28 // top-left origin + 8 alpha bits
        var pos = 18
        for (argb in argbPixels) {
            out[pos] = (argb and 0xFF).toByte()
            out[pos + 1] = ((argb ushr 8) and 0xFF).toByte()
            out[pos + 2] = ((argb ushr 16) and 0xFF).toByte()
            out[pos + 3] = ((argb ushr 24) and 0xFF).toByte()
            pos += 4
        }
        footer.copyInto(out, out.size - footer.size)
        return out
    }

    private fun rgb565ToRgb888(c: Int): Triple<Int, Int, Int> {
        val r = ((c ushr 11) and 0x1F) * 255 / 31
        val g = ((c ushr 5) and 0x3F) * 255 / 63
        val b = (c and 0x1F) * 255 / 31
        return Triple(r, g, b)
    }

    private fun rgb888ToRgb565(r: Int, g: Int, b: Int): Int {
        val r5 = (r * 31 / 255).coerceIn(0, 31)
        val g6 = (g * 63 / 255).coerceIn(0, 63)
        val b5 = (b * 31 / 255).coerceIn(0, 31)
        return (r5 shl 11) or (g6 shl 5) or b5
    }

    private fun decodeDxtColorBlock(
        data: ByteArray,
        offset: Int,
        c0Out: IntArray,
        c1Out: IntArray,
        c2Out: IntArray,
        c3Out: IntArray,
        allowTransparent: Boolean
    ): Long {
        if (offset + 8 > data.size) return 0L
        val color0 = PesBinaryUtils.readU16LE(data, offset)
        val color1 = PesBinaryUtils.readU16LE(data, offset + 2)
        val (r0, g0, b0) = rgb565ToRgb888(color0)
        val (r1, g1, b1) = rgb565ToRgb888(color1)
        c0Out[0] = (0xFF shl 24) or (r0 shl 16) or (g0 shl 8) or b0
        c1Out[0] = (0xFF shl 24) or (r1 shl 16) or (g1 shl 8) or b1
        if (color0 > color1 || !allowTransparent) {
            c2Out[0] = (0xFF shl 24) or (((2 * r0 + r1) / 3) shl 16) or (((2 * g0 + g1) / 3) shl 8) or ((2 * b0 + b1) / 3)
            c3Out[0] = (0xFF shl 24) or (((r0 + 2 * r1) / 3) shl 16) or (((g0 + 2 * g1) / 3) shl 8) or ((b0 + 2 * b1) / 3)
        } else {
            c2Out[0] = (0xFF shl 24) or (((r0 + r1) / 2) shl 16) or (((g0 + g1) / 2) shl 8) or ((b0 + b1) / 2)
            c3Out[0] = 0x00000000
        }
        return PesBinaryUtils.readU32LE(data, offset + 4)
    }

    private fun decodeDxt1(data: ByteArray, pixelOffset: Int, width: Int, height: Int, out: IntArray) {
        val bw = maxOf(1, (width + 3) / 4)
        val bh = maxOf(1, (height + 3) / 4)
        val c0 = IntArray(1); val c1 = IntArray(1); val c2 = IntArray(1); val c3 = IntArray(1)
        var blockOff = pixelOffset
        for (by in 0 until bh) {
            for (bx in 0 until bw) {
                val indices = decodeDxtColorBlock(data, blockOff, c0, c1, c2, c3, allowTransparent = true)
                blockOff += 8
                for (py in 0 until 4) {
                    val y = by * 4 + py
                    if (y >= height) continue
                    for (px in 0 until 4) {
                        val x = bx * 4 + px
                        if (x >= width) continue
                        val code = ((indices ushr (2 * (py * 4 + px))) and 0x3L).toInt()
                        out[y * width + x] = when (code) {
                            0 -> c0[0]
                            1 -> c1[0]
                            2 -> c2[0]
                            else -> c3[0]
                        }
                    }
                }
            }
        }
    }

    private fun decodeDxt3(data: ByteArray, pixelOffset: Int, width: Int, height: Int, out: IntArray) {
        val bw = maxOf(1, (width + 3) / 4)
        val bh = maxOf(1, (height + 3) / 4)
        val c0 = IntArray(1); val c1 = IntArray(1); val c2 = IntArray(1); val c3 = IntArray(1)
        var blockOff = pixelOffset
        for (by in 0 until bh) {
            for (bx in 0 until bw) {
                if (blockOff + 16 > data.size) return
                val indices = decodeDxtColorBlock(data, blockOff + 8, c0, c1, c2, c3, allowTransparent = false)
                for (py in 0 until 4) {
                    val y = by * 4 + py
                    if (y >= height) continue
                    val alphaRow = PesBinaryUtils.readU16LE(data, blockOff + py * 2)
                    for (px in 0 until 4) {
                        val x = bx * 4 + px
                        if (x >= width) continue
                        val a4 = (alphaRow ushr (px * 4)) and 0xF
                        val alpha = a4 * 17
                        val code = ((indices ushr (2 * (py * 4 + px))) and 0x3L).toInt()
                        val rgb = when (code) {
                            0 -> c0[0]
                            1 -> c1[0]
                            2 -> c2[0]
                            else -> c3[0]
                        } and 0x00FFFFFF
                        out[y * width + x] = (alpha shl 24) or rgb
                    }
                }
                blockOff += 16
            }
        }
    }

    private fun decodeDxt5(data: ByteArray, pixelOffset: Int, width: Int, height: Int, out: IntArray) {
        val bw = maxOf(1, (width + 3) / 4)
        val bh = maxOf(1, (height + 3) / 4)
        val c0 = IntArray(1); val c1 = IntArray(1); val c2 = IntArray(1); val c3 = IntArray(1)
        val alphas = IntArray(8)
        var blockOff = pixelOffset
        for (by in 0 until bh) {
            for (bx in 0 until bw) {
                if (blockOff + 16 > data.size) return
                val a0 = data[blockOff].toInt() and 0xFF
                val a1 = data[blockOff + 1].toInt() and 0xFF
                alphas[0] = a0
                alphas[1] = a1
                if (a0 > a1) {
                    for (k in 1..6) alphas[k + 1] = ((7 - k) * a0 + k * a1) / 7
                } else {
                    for (k in 1..4) alphas[k + 1] = ((5 - k) * a0 + k * a1) / 5
                    alphas[6] = 0
                    alphas[7] = 255
                }
                var alphaBits = 0L
                for (b in 0 until 6) {
                    alphaBits = alphaBits or ((data[blockOff + 2 + b].toLong() and 0xFFL) shl (8 * b))
                }
                val indices = decodeDxtColorBlock(data, blockOff + 8, c0, c1, c2, c3, allowTransparent = false)
                for (py in 0 until 4) {
                    val y = by * 4 + py
                    if (y >= height) continue
                    for (px in 0 until 4) {
                        val x = bx * 4 + px
                        if (x >= width) continue
                        val pIdx = py * 4 + px
                        val aIdx = ((alphaBits ushr (pIdx * 3)) and 0x7L).toInt()
                        val alpha = alphas[aIdx]
                        val code = ((indices ushr (2 * pIdx)) and 0x3L).toInt()
                        val rgb = when (code) {
                            0 -> c0[0]
                            1 -> c1[0]
                            2 -> c2[0]
                            else -> c3[0]
                        } and 0x00FFFFFF
                        out[y * width + x] = (alpha shl 24) or rgb
                    }
                }
                blockOff += 16
            }
        }
    }

    private fun encodeDxtColorBlock(blockPixels: IntArray, out: ByteArray, offset: Int) {
        var minLum = Int.MAX_VALUE
        var maxLum = Int.MIN_VALUE
        var minColor = blockPixels[0]
        var maxColor = blockPixels[0]

        for (p in blockPixels) {
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            val lum = r * 299 + g * 587 + b * 114
            if (lum < minLum) { minLum = lum; minColor = p }
            if (lum > maxLum) { maxLum = lum; maxColor = p }
        }

        var c0 = rgb888ToRgb565((maxColor ushr 16) and 0xFF, (maxColor ushr 8) and 0xFF, maxColor and 0xFF)
        var c1 = rgb888ToRgb565((minColor ushr 16) and 0xFF, (minColor ushr 8) and 0xFF, minColor and 0xFF)
        if (c0 < c1) {
            val tmp = c0; c0 = c1; c1 = tmp
        }
        PesBinaryUtils.writeU16LE(out, offset, c0)
        PesBinaryUtils.writeU16LE(out, offset + 2, c1)

        val (r0, g0, b0) = rgb565ToRgb888(c0)
        val (r1, g1, b1) = rgb565ToRgb888(c1)
        val paletteR = intArrayOf(r0, r1, if (c0 > c1) (2 * r0 + r1) / 3 else (r0 + r1) / 2, if (c0 > c1) (r0 + 2 * r1) / 3 else (r0 + r1) / 2)
        val paletteG = intArrayOf(g0, g1, if (c0 > c1) (2 * g0 + g1) / 3 else (g0 + g1) / 2, if (c0 > c1) (g0 + 2 * g1) / 3 else (g0 + g1) / 2)
        val paletteB = intArrayOf(b0, b1, if (c0 > c1) (2 * b0 + b1) / 3 else (b0 + b1) / 2, if (c0 > c1) (b0 + 2 * b1) / 3 else (b0 + b1) / 2)

        var indices = 0L
        for (i in 0 until 16) {
            val p = blockPixels[i]
            val pr = (p ushr 16) and 0xFF
            val pg = (p ushr 8) and 0xFF
            val pb = p and 0xFF
            var bestCode = 0
            var bestDist = Int.MAX_VALUE
            for (k in 0 until 4) {
                val dr = pr - paletteR[k]
                val dg = pg - paletteG[k]
                val db = pb - paletteB[k]
                val dist = dr * dr + dg * dg + db * db
                if (dist < bestDist) {
                    bestDist = dist
                    bestCode = k
                }
            }
            indices = indices or (bestCode.toLong() shl (i * 2))
        }
        PesBinaryUtils.writeU32LE(out, offset + 4, indices)
    }

    private fun extractBlock4x4(width: Int, height: Int, pixels: IntArray, bx: Int, by: Int, dst: IntArray) {
        for (py in 0 until 4) {
            val y = minOf(height - 1, by * 4 + py)
            for (px in 0 until 4) {
                val x = minOf(width - 1, bx * 4 + px)
                dst[py * 4 + px] = pixels[y * width + x]
            }
        }
    }

    private fun encodeDxt1(width: Int, height: Int, pixels: IntArray): ByteArray {
        val bw = maxOf(1, (width + 3) / 4)
        val bh = maxOf(1, (height + 3) / 4)
        val out = ByteArray(bw * bh * 8)
        val block = IntArray(16)
        var off = 0
        for (by in 0 until bh) {
            for (bx in 0 until bw) {
                extractBlock4x4(width, height, pixels, bx, by, block)
                encodeDxtColorBlock(block, out, off)
                off += 8
            }
        }
        return out
    }

    private fun encodeDxt3(width: Int, height: Int, pixels: IntArray): ByteArray {
        val bw = maxOf(1, (width + 3) / 4)
        val bh = maxOf(1, (height + 3) / 4)
        val out = ByteArray(bw * bh * 16)
        val block = IntArray(16)
        var off = 0
        for (by in 0 until bh) {
            for (bx in 0 until bw) {
                extractBlock4x4(width, height, pixels, bx, by, block)
                for (py in 0 until 4) {
                    var row = 0
                    for (px in 0 until 4) {
                        val a4 = (((block[py * 4 + px] ushr 24) and 0xFF) / 17).coerceIn(0, 15)
                        row = row or (a4 shl (px * 4))
                    }
                    PesBinaryUtils.writeU16LE(out, off + py * 2, row)
                }
                encodeDxtColorBlock(block, out, off + 8)
                off += 16
            }
        }
        return out
    }

    private fun encodeDxt5(width: Int, height: Int, pixels: IntArray): ByteArray {
        val bw = maxOf(1, (width + 3) / 4)
        val bh = maxOf(1, (height + 3) / 4)
        val out = ByteArray(bw * bh * 16)
        val block = IntArray(16)
        var off = 0
        for (by in 0 until bh) {
            for (bx in 0 until bw) {
                extractBlock4x4(width, height, pixels, bx, by, block)
                var aMin = 255
                var aMax = 0
                for (p in block) {
                    val a = (p ushr 24) and 0xFF
                    if (a < aMin) aMin = a
                    if (a > aMax) aMax = a
                }
                out[off] = aMax.toByte()
                out[off + 1] = aMin.toByte()
                val alphas = IntArray(8)
                alphas[0] = aMax; alphas[1] = aMin
                if (aMax > aMin) {
                    for (k in 1..6) alphas[k + 1] = ((7 - k) * aMax + k * aMin) / 7
                } else {
                    for (k in 2..7) alphas[k] = aMax
                }
                var alphaBits = 0L
                for (i in 0 until 16) {
                    val a = (block[i] ushr 24) and 0xFF
                    var bestK = 0
                    var bestD = Int.MAX_VALUE
                    for (k in 0 until 8) {
                        val d = abs(a - alphas[k])
                        if (d < bestD) { bestD = d; bestK = k }
                    }
                    alphaBits = alphaBits or (bestK.toLong() shl (i * 3))
                }
                for (b in 0 until 6) {
                    out[off + 2 + b] = ((alphaBits ushr (8 * b)) and 0xFFL).toByte()
                }
                encodeDxtColorBlock(block, out, off + 8)
                off += 16
            }
        }
        return out
    }

    private fun encodeUncompressed32(pixels: IntArray, rgbaOrder: Boolean): ByteArray {
        val out = ByteArray(pixels.size * 4)
        var pos = 0
        for (p in pixels) {
            val a = (p ushr 24) and 0xFF
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            if (rgbaOrder) {
                out[pos] = r.toByte(); out[pos + 1] = g.toByte(); out[pos + 2] = b.toByte(); out[pos + 3] = a.toByte()
            } else {
                out[pos] = b.toByte(); out[pos + 1] = g.toByte(); out[pos + 2] = r.toByte(); out[pos + 3] = a.toByte()
            }
            pos += 4
        }
        return out
    }

    private fun downsampleBox(src: IntArray, sw: Int, sh: Int, dw: Int, dh: Int): IntArray {
        val dst = IntArray(dw * dh)
        for (y in 0 until dh) {
            val sy = minOf(sh - 1, y * 2)
            for (x in 0 until dw) {
                val sx = minOf(sw - 1, x * 2)
                dst[y * dw + x] = src[sy * sw + sx]
            }
        }
        return dst
    }
}
