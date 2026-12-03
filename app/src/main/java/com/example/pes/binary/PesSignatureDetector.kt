package com.example.pes.binary

data class ParserPluginDescriptor(
    val id: String,
    val name: String,
    val magicHex: String,
    val magicOffset: Int,
    val description: String,
    val builtIn: Boolean
)

object PesSignatureDetector {

    private val customPlugins = mutableListOf<ParserPluginDescriptor>()

    val builtInPlugins: List<ParserPluginDescriptor> = listOf(
        ParserPluginDescriptor("afs_img", "PES 2013 AFS IMG Parser", "41 46 53 00", 0, "Reads AFS\\0 TOC, 48-byte Filename Directory, and rebuilds 2048B aligned .img archives.", true),
        ParserPluginDescriptor("wesys_zlib", "Konami WESYS Zlib Codec", "00 01 01 57 45 53 59 53", 0, "Inflates and deflates PES 2013 WESYS 16-byte zlib-wrapped BIN files.", true),
        ParserPluginDescriptor("p13m_mesh", "PES 2013 3D Face/Hair Mesh (P13M)", "50 31 33 4D", 0, "Parses float32 vertex/normal/UV buffers, anatomical region tags, and embedded DDS.", true),
        ParserPluginDescriptor("dds_tex", "DirectDraw Surface (DDS)", "44 44 53 20", 0, "Decodes and re-encodes DXT1, DXT3, DXT5, and BGRA8888 textures with mipmaps.", true),
        ParserPluginDescriptor("p13e_edit", "PES 2013 EDIT.bin Parser", "50 31 33 45", 0, "Parses player IDs, names, shirt names, and face/hair slot mappings.", true),
        ParserPluginDescriptor("png_bmp_tga", "PNG / BMP / TGA Image Codec", "89 50 4E 47 / 42 4D", 0, "Decodes & exports standard raster formats for texture replacement.", true)
    )

    fun allPlugins(): List<ParserPluginDescriptor> = builtInPlugins + customPlugins

    fun registerCustomPlugin(plugin: ParserPluginDescriptor) {
        customPlugins.removeAll { it.id == plugin.id }
        customPlugins.add(plugin.copy(builtIn = false))
    }

    fun detectFormat(probeBytes: ByteArray, fileName: String = ""): PesFileFormat {
        if (AfsImgParser.isAfsHeader(probeBytes)) return PesFileFormat.AFS_IMG
        if (PesZlibCodec.isWesysZlib(probeBytes)) return PesFileFormat.PES_WESYS_ZLIB
        if (PesZlibCodec.isRawZlib(probeBytes)) return PesFileFormat.RAW_ZLIB
        if (DdsAndImageCodec.isDds(probeBytes)) return PesFileFormat.DDS_TEXTURE
        if (DdsAndImageCodec.isPng(probeBytes)) return PesFileFormat.PNG_IMAGE
        if (DdsAndImageCodec.isBmp(probeBytes)) return PesFileFormat.BMP_IMAGE
        if (DdsAndImageCodec.isTga(probeBytes, fileName)) return PesFileFormat.TGA_IMAGE

        if (probeBytes.size >= 12 &&
            probeBytes[0] == 'P'.code.toByte() &&
            probeBytes[1] == '1'.code.toByte() &&
            probeBytes[2] == '3'.code.toByte() &&
            probeBytes[3] == 'M'.code.toByte()
        ) {
            val role = PesBinaryUtils.readU32LE(probeBytes, 8).toInt()
            return when (role) {
                1 -> PesFileFormat.PES_3D_FACE_BIN
                2 -> PesFileFormat.PES_3D_HAIR_BIN
                else -> PesFileFormat.PES_MULTIPART_BIN
            }
        }

        if (probeBytes.size >= 4 &&
            probeBytes[0] == 'P'.code.toByte() &&
            probeBytes[1] == '1'.code.toByte() &&
            probeBytes[2] == '3'.code.toByte() &&
            probeBytes[3] == 'E'.code.toByte()
        ) {
            return PesFileFormat.PES_EDIT_BIN
        }

        return PesFileFormat.UNKNOWN_FORMAT
    }

    fun detectUnwrappedFormat(rawFileBytes: ByteArray, fileName: String = ""): PesFileFormat {
        val top = detectFormat(rawFileBytes, fileName)
        if (top == PesFileFormat.PES_WESYS_ZLIB || top == PesFileFormat.RAW_ZLIB) {
            return runCatching {
                val unwrapped = PesZlibCodec.unwrapIfCompressed(rawFileBytes)
                val inner = detectFormat(unwrapped.decompressedBytes, fileName)
                if (inner == PesFileFormat.UNKNOWN_FORMAT) {
                    if (DdsAndImageCodec.findEmbeddedDdsOffsets(unwrapped.decompressedBytes).isNotEmpty()) {
                        PesFileFormat.PES_MULTIPART_BIN
                    } else {
                        top
                    }
                } else {
                    inner
                }
            }.getOrDefault(top)
        }
        return top
    }

    fun buildBasicRegions(data: ByteArray, format: PesFileFormat): List<BinaryRegion> {
        return when (format) {
            PesFileFormat.AFS_IMG -> AfsImgParser.parse(data).regions
            PesFileFormat.PES_3D_FACE_BIN,
            PesFileFormat.PES_3D_HAIR_BIN,
            PesFileFormat.PES_WESYS_ZLIB,
            PesFileFormat.PES_MULTIPART_BIN -> Pes3dMeshCodec.parse(data).regions
            PesFileFormat.PES_EDIT_BIN -> EditBinParser.parse(data).regions
            PesFileFormat.DDS_TEXTURE -> listOf(
                BinaryRegion("DDS Header", 0L, 128L, RegionKind.DDS_HEADER, "128-byte DirectDraw Surface header"),
                BinaryRegion("DDS Pixel Payload", 128L, maxOf(0L, data.size - 128L), RegionKind.DDS_PIXELS, "Compressed/raw mipmap chain")
            )
            else -> listOf(
                BinaryRegion("Raw Binary Data", 0L, data.size.toLong(), RegionKind.UNKNOWN, "Unmapped binary layout (${data.size} bytes)")
            )
        }
    }
}
