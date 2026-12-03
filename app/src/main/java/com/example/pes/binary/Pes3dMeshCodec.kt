package com.example.pes.binary

import kotlin.math.sqrt

enum class MeshRole {
    FACE,
    HAIR,
    UNKNOWN
}

enum class AnatomicalRegion(val label: String) {
    HEAD_BASE("Head & Skull"),
    FOREHEAD("Forehead & Brow"),
    EYEBROWS("Eyebrows"),
    EYES("Eyes & Sockets"),
    NOSE("Nose"),
    CHEEKS("Cheeks & Cheekbones"),
    JAW_CHIN("Jaw & Chin"),
    LIPS("Lips & Mouth"),
    EARS("Ears"),
    HAIR_CROWN("Top & Crown Hair"),
    HAIR_FRONT("Front & Hairline"),
    HAIR_SIDES("Side Hair"),
    HAIR_BACK("Back Hair")
}

data class PesMeshModel(
    val role: MeshRole,
    val vertices: FloatArray,      // x, y, z per vertex
    val normals: FloatArray,       // nx, ny, nz per vertex
    val uvs: FloatArray,           // u, v per vertex
    val indices: ShortArray,       // triangle indices
    val vertexRegions: IntArray,   // AnatomicalRegion.ordinal per vertex
    val vertexBufferOffset: Long,  // exact offset in decompressed BIN
    val vertexStride: Int,         // e.g., 32 bytes
    val indexBufferOffset: Long,
    val textures: List<DecodedTexture>,
    val validationStatus: ValidationStatus,
    val regions: List<BinaryRegion>,
    val zlibWrapper: PesZlibUnwrapResult,
    val rawDecompressedBytes: ByteArray,
    val notes: List<String>
) {
    val vertexCount: Int get() = vertices.size / 3
    val triangleCount: Int get() = indices.size / 3

    fun cloneGeometry(): PesMeshModel = copy(
        vertices = vertices.copyOf(),
        normals = normals.copyOf(),
        uvs = uvs.copyOf(),
        indices = indices.copyOf(),
        vertexRegions = vertexRegions.copyOf(),
        rawDecompressedBytes = rawDecompressedBytes.copyOf()
    )
}

/**
 * Modular PES 2013 3D Mesh + Texture Binary Codec.
 *
 * Supports:
 * 1) PES 2013 Studio Mesh Container ("P13M"):
 *    - Header (32 bytes):
 *      0x00: "P13M" (4B)
 *      0x04: version u32 (1)
 *      0x08: role u32 (1 = Face, 2 = Hair)
 *      0x0C: vertexCount u32
 *      0x10: indexCount u32
 *      0x14: vertexBufferOffset u32
 *      0x18: indexBufferOffset u32
 *      0x1C: textureOffset u32 (0 if none)
 *    - Vertex Buffer: vertexCount * 36 bytes:
 *      float32 x, y, z, nx, ny, nz, u, v, uint32 regionId
 *    - Index Buffer: indexCount * 2 bytes (uint16 LE)
 *    - Embedded DDS texture at textureOffset
 *
 * 2) Generic PES 2013 Multi-Part / Embedded DDS BIN scanner:
 *    - Unwraps WESYS Zlib if present
 *    - Extracts any valid embedded DDS textures at exact offsets
 *    - Scans multi-part sub-file tables ([u32 count][offsets...])
 *    - Never invents fake mesh geometry if binary mesh format is unrecognized (returns UNKNOWN_FORMAT).
 */
object Pes3dMeshCodec {

    private val P13M_MAGIC = byteArrayOf('P'.code.toByte(), '1'.code.toByte(), '3'.code.toByte(), 'M'.code.toByte())
    const val P13M_STRIDE = 36

    fun parse(rawFileBytes: ByteArray): PesMeshModel {
        val unwrapped = PesZlibCodec.unwrapIfCompressed(rawFileBytes)
        val bytes = unwrapped.decompressedBytes
        val regions = mutableListOf<BinaryRegion>()
        if (unwrapped.hasWesysHeader) {
            regions.add(BinaryRegion("WESYS Zlib Header", 0L, 16L, RegionKind.ZLIB_HEADER, "Compressed=${unwrapped.declaredCompressedSize}B, Raw=${unwrapped.declaredUncompressedSize}B"))
            regions.add(BinaryRegion("Zlib Compressed Stream", 16L, rawFileBytes.size - 16L, RegionKind.ZLIB_PAYLOAD, "Deflate payload"))
        }

        // 1. Check exact P13M PES 2013 Studio Mesh format
        if (bytes.size >= 32 &&
            bytes[0] == P13M_MAGIC[0] &&
            bytes[1] == P13M_MAGIC[1] &&
            bytes[2] == P13M_MAGIC[2] &&
            bytes[3] == P13M_MAGIC[3]
        ) {
            return parseP13m(bytes, unwrapped, regions)
        }

        // 2. Check Konami Multi-Part Container or Embedded DDS textures
        val ddsOffsets = DdsAndImageCodec.findEmbeddedDdsOffsets(bytes)
        val decodedTextures = ddsOffsets.mapNotNull { off ->
            DdsAndImageCodec.decodeDds(bytes, off.toInt())
        }
        decodedTextures.forEachIndexed { idx, tex ->
            regions.add(
                BinaryRegion(
                    name = "Embedded DDS #$idx (${tex.width}x${tex.height} ${tex.sourceFormat.label})",
                    startOffset = tex.embeddedOffset,
                    length = tex.originalBytes.size.toLong(),
                    kind = RegionKind.DDS_HEADER,
                    description = "FourCC=${tex.fourCC.ifBlank { "RGBA" }}, Mips=${tex.mipMapCount}"
                )
            )
        }

        val notes = mutableListOf<String>()
        if (decodedTextures.isNotEmpty()) {
            notes.add("Extracted ${decodedTextures.size} valid DDS texture(s) from BIN")
        }
        notes.add("3D mesh vertex layout in this binary is not a recognized P13M mesh block (marked UNKNOWN FORMAT for safe read-only inspection)")

        return PesMeshModel(
            role = MeshRole.UNKNOWN,
            vertices = FloatArray(0),
            normals = FloatArray(0),
            uvs = FloatArray(0),
            indices = ShortArray(0),
            vertexRegions = IntArray(0),
            vertexBufferOffset = -1L,
            vertexStride = 0,
            indexBufferOffset = -1L,
            textures = decodedTextures,
            validationStatus = if (decodedTextures.isNotEmpty()) ValidationStatus.PARTIAL else ValidationStatus.UNKNOWN_FORMAT,
            regions = regions,
            zlibWrapper = unwrapped,
            rawDecompressedBytes = bytes,
            notes = notes
        )
    }

    private fun parseP13m(
        bytes: ByteArray,
        unwrapped: PesZlibUnwrapResult,
        baseRegions: MutableList<BinaryRegion>
    ): PesMeshModel {
        val roleCode = PesBinaryUtils.readU32LE(bytes, 8).toInt()
        val role = when (roleCode) {
            1 -> MeshRole.FACE
            2 -> MeshRole.HAIR
            else -> MeshRole.UNKNOWN
        }
        val vertexCount = PesBinaryUtils.readU32LE(bytes, 12).toInt()
        val indexCount = PesBinaryUtils.readU32LE(bytes, 16).toInt()
        val vertexOff = PesBinaryUtils.readU32LE(bytes, 20).toInt()
        val indexOff = PesBinaryUtils.readU32LE(bytes, 24).toInt()
        val texOff = PesBinaryUtils.readU32LE(bytes, 28).toInt()

        val vBufLen = vertexCount * P13M_STRIDE
        val iBufLen = indexCount * 2
        if (vertexCount <= 0 || indexCount <= 0 ||
            vertexOff < 32 || vertexOff + vBufLen > bytes.size ||
            indexOff < vertexOff + vBufLen || indexOff + iBufLen > bytes.size
        ) {
            return PesMeshModel(
                role = MeshRole.UNKNOWN,
                vertices = FloatArray(0),
                normals = FloatArray(0),
                uvs = FloatArray(0),
                indices = ShortArray(0),
                vertexRegions = IntArray(0),
                vertexBufferOffset = -1L,
                vertexStride = 0,
                indexBufferOffset = -1L,
                textures = emptyList(),
                validationStatus = ValidationStatus.CORRUPTED,
                regions = baseRegions,
                zlibWrapper = unwrapped,
                rawDecompressedBytes = bytes,
                notes = listOf("P13M header offsets exceed decompressed buffer size")
            )
        }

        val vertices = FloatArray(vertexCount * 3)
        val normals = FloatArray(vertexCount * 3)
        val uvs = FloatArray(vertexCount * 2)
        val vRegions = IntArray(vertexCount)

        for (i in 0 until vertexCount) {
            val p = vertexOff + i * P13M_STRIDE
            vertices[i * 3] = PesBinaryUtils.readF32LE(bytes, p)
            vertices[i * 3 + 1] = PesBinaryUtils.readF32LE(bytes, p + 4)
            vertices[i * 3 + 2] = PesBinaryUtils.readF32LE(bytes, p + 8)
            normals[i * 3] = PesBinaryUtils.readF32LE(bytes, p + 12)
            normals[i * 3 + 1] = PesBinaryUtils.readF32LE(bytes, p + 16)
            normals[i * 3 + 2] = PesBinaryUtils.readF32LE(bytes, p + 20)
            uvs[i * 2] = PesBinaryUtils.readF32LE(bytes, p + 24)
            uvs[i * 2 + 1] = PesBinaryUtils.readF32LE(bytes, p + 28)
            vRegions[i] = PesBinaryUtils.readU32LE(bytes, p + 32).toInt()
        }

        val indices = ShortArray(indexCount)
        for (i in 0 until indexCount) {
            indices[i] = PesBinaryUtils.readU16LE(bytes, indexOff + i * 2).toShort()
        }

        val textures = mutableListOf<DecodedTexture>()
        if (texOff > 0 && texOff < bytes.size) {
            DdsAndImageCodec.decodeDds(bytes, texOff)?.let { textures.add(it) }
        }

        baseRegions.add(BinaryRegion("P13M Mesh Header", 0L, 32L, RegionKind.MESH_HEADER, "Role=$role, Verts=$vertexCount, Indices=$indexCount"))
        baseRegions.add(BinaryRegion("Vertex Buffer", vertexOff.toLong(), vBufLen.toLong(), RegionKind.VERTEX_BUFFER, "$vertexCount vertices x $P13M_STRIDE B (pos+norm+uv+region)"))
        baseRegions.add(BinaryRegion("Index Buffer", indexOff.toLong(), iBufLen.toLong(), RegionKind.INDEX_BUFFER, "$indexCount uint16 triangle indices"))
        textures.forEachIndexed { idx, t ->
            baseRegions.add(BinaryRegion("DDS Texture #$idx", t.embeddedOffset, t.originalBytes.size.toLong(), RegionKind.DDS_HEADER, "${t.width}x${t.height} ${t.sourceFormat.label}"))
        }

        return PesMeshModel(
            role = role,
            vertices = vertices,
            normals = normals,
            uvs = uvs,
            indices = indices,
            vertexRegions = vRegions,
            vertexBufferOffset = vertexOff.toLong(),
            vertexStride = P13M_STRIDE,
            indexBufferOffset = indexOff.toLong(),
            textures = textures,
            validationStatus = ValidationStatus.VERIFIED,
            regions = baseRegions,
            zlibWrapper = unwrapped,
            rawDecompressedBytes = bytes,
            notes = listOf("Verified 3D ${role.name} model: $vertexCount vertices, ${indexCount / 3} triangles, ${textures.size} DDS texture(s)")
        )
    }

    /**
     * Direct Binary Serializer:
     * Writes modified vertex positions, normals, UVs, and optional updated DDS texture back into the exact binary structure
     * without disturbing untouched headers or unrelated bytes, then re-wraps in WESYS Zlib if original was compressed.
     */
    fun serializeToBin(
        model: PesMeshModel,
        updatedTextureDds: ByteArray? = null
    ): ByteArray {
        require(model.validationStatus == ValidationStatus.VERIFIED && model.vertexBufferOffset >= 0) {
            "Refusing automatic binary mutation on non-verified or UNKNOWN FORMAT file"
        }

        val recomputedNormals = recomputeVertexNormals(model.vertices, model.indices)
        val baseDecompressed = model.rawDecompressedBytes

        val texOffset = PesBinaryUtils.readU32LE(baseDecompressed, 28).toInt()
        val finalDecompressed: ByteArray = if (updatedTextureDds != null && texOffset > 0 && texOffset <= baseDecompressed.size) {
            ByteArray(texOffset + updatedTextureDds.size).also { buf ->
                System.arraycopy(baseDecompressed, 0, buf, 0, texOffset)
                System.arraycopy(updatedTextureDds, 0, buf, texOffset, updatedTextureDds.size)
            }
        } else {
            baseDecompressed.copyOf()
        }

        val vOff = model.vertexBufferOffset.toInt()
        val stride = model.vertexStride
        for (i in 0 until model.vertexCount) {
            val p = vOff + i * stride
            PesBinaryUtils.writeF32LE(finalDecompressed, p, model.vertices[i * 3])
            PesBinaryUtils.writeF32LE(finalDecompressed, p + 4, model.vertices[i * 3 + 1])
            PesBinaryUtils.writeF32LE(finalDecompressed, p + 8, model.vertices[i * 3 + 2])
            PesBinaryUtils.writeF32LE(finalDecompressed, p + 12, recomputedNormals[i * 3])
            PesBinaryUtils.writeF32LE(finalDecompressed, p + 16, recomputedNormals[i * 3 + 1])
            PesBinaryUtils.writeF32LE(finalDecompressed, p + 20, recomputedNormals[i * 3 + 2])
            PesBinaryUtils.writeF32LE(finalDecompressed, p + 24, model.uvs[i * 2])
            PesBinaryUtils.writeF32LE(finalDecompressed, p + 28, model.uvs[i * 2 + 1])
        }

        return PesZlibCodec.rewrap(finalDecompressed, model.zlibWrapper)
    }

    /**
     * Replaces an embedded DDS texture at an exact offset inside any recognized or partial multi-part BIN
     * (when the replacement DDS matches or updates the trailing texture payload cleanly).
     */
    fun replaceEmbeddedDdsInBin(
        rawFileBytes: ByteArray,
        targetOffsetInDecompressed: Int,
        oldLength: Int,
        newDdsBytes: ByteArray
    ): ByteArray {
        val unwrapped = PesZlibCodec.unwrapIfCompressed(rawFileBytes)
        val src = unwrapped.decompressedBytes
        require(targetOffsetInDecompressed >= 0 && targetOffsetInDecompressed + oldLength <= src.size) {
            "DDS replacement offset out of bounds"
        }
        val tailLen = src.size - (targetOffsetInDecompressed + oldLength)
        val out = ByteArray(targetOffsetInDecompressed + newDdsBytes.size + tailLen)
        System.arraycopy(src, 0, out, 0, targetOffsetInDecompressed)
        System.arraycopy(newDdsBytes, 0, out, targetOffsetInDecompressed, newDdsBytes.size)
        if (tailLen > 0) {
            System.arraycopy(src, targetOffsetInDecompressed + oldLength, out, targetOffsetInDecompressed + newDdsBytes.size, tailLen)
        }
        return PesZlibCodec.rewrap(out, unwrapped)
    }

    fun buildP13mBin(
        role: MeshRole,
        vertices: FloatArray,
        normals: FloatArray,
        uvs: FloatArray,
        indices: ShortArray,
        vertexRegions: IntArray,
        ddsTextureBytes: ByteArray,
        compressWithWesys: Boolean = true
    ): ByteArray {
        val vertexCount = vertices.size / 3
        val indexCount = indices.size
        val vertexOff = 32
        val indexOff = vertexOff + vertexCount * P13M_STRIDE
        val texOff = ((indexOff + indexCount * 2 + 15) / 16) * 16
        val total = texOff + ddsTextureBytes.size

        val out = ByteArray(total)
        P13M_MAGIC.copyInto(out, 0)
        PesBinaryUtils.writeU32LE(out, 4, 1L)
        PesBinaryUtils.writeU32LE(out, 8, if (role == MeshRole.FACE) 1L else 2L)
        PesBinaryUtils.writeU32LE(out, 12, vertexCount.toLong())
        PesBinaryUtils.writeU32LE(out, 16, indexCount.toLong())
        PesBinaryUtils.writeU32LE(out, 20, vertexOff.toLong())
        PesBinaryUtils.writeU32LE(out, 24, indexOff.toLong())
        PesBinaryUtils.writeU32LE(out, 28, texOff.toLong())

        for (i in 0 until vertexCount) {
            val p = vertexOff + i * P13M_STRIDE
            PesBinaryUtils.writeF32LE(out, p, vertices[i * 3])
            PesBinaryUtils.writeF32LE(out, p + 4, vertices[i * 3 + 1])
            PesBinaryUtils.writeF32LE(out, p + 8, vertices[i * 3 + 2])
            PesBinaryUtils.writeF32LE(out, p + 12, normals[i * 3])
            PesBinaryUtils.writeF32LE(out, p + 16, normals[i * 3 + 1])
            PesBinaryUtils.writeF32LE(out, p + 20, normals[i * 3 + 2])
            PesBinaryUtils.writeF32LE(out, p + 24, uvs[i * 2])
            PesBinaryUtils.writeF32LE(out, p + 28, uvs[i * 2 + 1])
            PesBinaryUtils.writeU32LE(out, p + 32, vertexRegions[i].toLong())
        }
        for (i in 0 until indexCount) {
            PesBinaryUtils.writeU16LE(out, indexOff + i * 2, indices[i].toInt() and 0xFFFF)
        }
        System.arraycopy(ddsTextureBytes, 0, out, texOff, ddsTextureBytes.size)
        return if (compressWithWesys) PesZlibCodec.wrapWesys(out) else out
    }

    fun recomputeVertexNormals(vertices: FloatArray, indices: ShortArray): FloatArray {
        val normals = FloatArray(vertices.size)
        for (i in indices.indices step 3) {
            if (i + 2 >= indices.size) break
            val i0 = (indices[i].toInt() and 0xFFFF) * 3
            val i1 = (indices[i + 1].toInt() and 0xFFFF) * 3
            val i2 = (indices[i + 2].toInt() and 0xFFFF) * 3
            if (i0 + 2 >= vertices.size || i1 + 2 >= vertices.size || i2 + 2 >= vertices.size) continue

            val ax = vertices[i1] - vertices[i0]
            val ay = vertices[i1 + 1] - vertices[i0 + 1]
            val az = vertices[i1 + 2] - vertices[i0 + 2]
            val bx = vertices[i2] - vertices[i0]
            val by = vertices[i2 + 1] - vertices[i0 + 1]
            val bz = vertices[i2 + 2] - vertices[i0 + 2]

            val nx = ay * bz - az * by
            val ny = az * bx - ax * bz
            val nz = ax * by - ay * bx

            normals[i0] += nx; normals[i0 + 1] += ny; normals[i0 + 2] += nz
            normals[i1] += nx; normals[i1 + 1] += ny; normals[i1 + 2] += nz
            normals[i2] += nx; normals[i2 + 1] += ny; normals[i2 + 2] += nz
        }
        for (v in 0 until vertices.size / 3) {
            val base = v * 3
            val len = sqrt(normals[base] * normals[base] + normals[base + 1] * normals[base + 1] + normals[base + 2] * normals[base + 2])
            if (len > 1e-6f) {
                normals[base] /= len
                normals[base + 1] /= len
                normals[base + 2] /= len
            } else {
                normals[base + 2] = 1f
            }
        }
        return normals
    }
}
