package com.example.pes.binary

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

data class CalibrationWorkspaceData(
    val imgBytes: ByteArray,
    val faceBinBytes: ByteArray,
    val hairBinBytes: ByteArray,
    val editBinBytes: ByteArray
)

/**
 * Generates a structurally valid Calibration Test Workspace using genuine PES 2013 binary containers:
 * - AFS\0 archive (dt0c_test.img) with 2048B sector alignment and 48B Filename Directory
 * - WESYS Zlib compressed 3D Face BIN (P13M + DXT5 128x128 face skin DDS)
 * - WESYS Zlib compressed 3D Hair BIN (P13M + DXT5 128x128 hair strand DDS)
 * - WESYS Zlib compressed EDIT.bin (P13E player records linked to face/hair IDs)
 */
object PesTestWorkspaceGenerator {

    fun generateWorkspace(): CalibrationWorkspaceData {
        val faceDds = buildProceduralFaceDds(128, 128)
        val hairDds = buildProceduralHairDds(128, 128)

        val faceMesh = buildHeadMesh(faceDds)
        val hairMesh = buildHairMesh(hairDds)

        val editBin = EditBinParser.buildSampleEditBin(
            players = listOf(
                EditPlayerRecord(0, 16L, 4501L, "Test Striker #10", "STRIKER", faceBinId = 0, hairBinId = 1, skinTone = 2, age = 24),
                EditPlayerRecord(1, 112L, 4502L, "Test Playmaker #8", "PLAYMAKER", faceBinId = 0, hairBinId = 1, skinTone = 1, age = 26),
                EditPlayerRecord(2, 208L, 4503L, "Test Keeper #1", "KEEPER", faceBinId = 0, hairBinId = 1, skinTone = 3, age = 28)
            ),
            compressWithWesys = true
        )

        val imgBytes = AfsImgParser.buildArchive(
            entries = listOf(
                "face_0001.bin" to faceMesh,
                "hair_0001.bin" to hairMesh,
                "unnamed_cfg.bin" to "PES13_CFG_SLOT=1\n".toByteArray(Charsets.US_ASCII)
            ),
            includeFilenameDir = true
        )

        return CalibrationWorkspaceData(
            imgBytes = imgBytes,
            faceBinBytes = faceMesh,
            hairBinBytes = hairMesh,
            editBinBytes = editBin
        )
    }

    private fun buildHeadMesh(ddsBytes: ByteArray): ByteArray {
        val stacks = 28
        val slices = 32
        val vertCount = (stacks + 1) * (slices + 1)
        val vertices = FloatArray(vertCount * 3)
        val uvs = FloatArray(vertCount * 2)
        val regions = IntArray(vertCount)

        var idx = 0
        for (i in 0..stacks) {
            val v = i.toFloat() / stacks
            val phi = v * PI.toFloat() // 0 (top crown) .. PI (neck/chin bottom)
            val sinPhi = sin(phi)
            val cosPhi = cos(phi)

            for (j in 0..slices) {
                val u = j.toFloat() / slices
                // theta = 0 is +Z (front of face!)
                val theta = (u - 0.5f) * 2f * PI.toFloat()
                val sinTheta = sin(theta)
                val cosTheta = cos(theta)

                // Base cranial ellipsoid
                var x = 0.74f * sinPhi * sinTheta
                var y = 0.96f * cosPhi
                var z = 0.84f * sinPhi * cosTheta

                // Taper lower jaw & chin
                if (y < -0.15f) {
                    val jawFactor = (-0.15f - y) / 0.85f
                    x *= (1f - 0.30f * jawFactor)
                    if (cosTheta > 0f) {
                        z += 0.08f * jawFactor * cosTheta * (1f - jawFactor * 0.5f)
                    }
                }
                // Slight skull flattening at temples
                if (y > 0f && abs(sinTheta) > 0.6f) {
                    x *= 0.96f
                }

                // Sculpted facial landmarks on front hemisphere (cosTheta > 0)
                if (cosTheta > 0f) {
                    // Nose bridge & tip
                    val noseGauss = exp(-((theta / 0.22f) * (theta / 0.22f) + ((y - 0.03f) / 0.22f) * ((y - 0.03f) / 0.22f)))
                    z += 0.22f * noseGauss
                    // Eye sockets (recessed)
                    val leftEye = exp(-(((theta + 0.36f) / 0.16f) * ((theta + 0.36f) / 0.16f) + ((y - 0.22f) / 0.10f) * ((y - 0.22f) / 0.10f)))
                    val rightEye = exp(-(((theta - 0.36f) / 0.16f) * ((theta - 0.36f) / 0.16f) + ((y - 0.22f) / 0.10f) * ((y - 0.22f) / 0.10f)))
                    z -= 0.085f * (leftEye + rightEye)
                    // Brow ridge
                    val brow = exp(-((theta / 0.55f) * (theta / 0.55f) + ((y - 0.35f) / 0.08f) * ((y - 0.35f) / 0.08f)))
                    z += 0.065f * brow
                    // Cheekbones
                    val leftCheek = exp(-(((theta + 0.52f) / 0.22f) * ((theta + 0.52f) / 0.22f) + ((y - 0.05f) / 0.16f) * ((y - 0.05f) / 0.16f)))
                    val rightCheek = exp(-(((theta - 0.52f) / 0.22f) * ((theta - 0.52f) / 0.22f) + ((y - 0.05f) / 0.16f) * ((y - 0.05f) / 0.16f)))
                    z += 0.06f * (leftCheek + rightCheek)
                    x += 0.04f * (rightCheek - leftCheek)
                    // Lips protrusion
                    val lips = exp(-((theta / 0.26f) * (theta / 0.26f) + ((y + 0.30f) / 0.08f) * ((y + 0.30f) / 0.08f)))
                    z += 0.09f * lips
                    // Chin
                    val chin = exp(-((theta / 0.25f) * (theta / 0.25f) + ((y + 0.58f) / 0.14f) * ((y + 0.58f) / 0.14f)))
                    z += 0.09f * chin
                }

                // Ears on sides
                val earLeft = exp(-(((theta + 1.55f) / 0.16f) * ((theta + 1.55f) / 0.16f) + ((y - 0.08f) / 0.18f) * ((y - 0.08f) / 0.18f)))
                val earRight = exp(-(((theta - 1.55f) / 0.16f) * ((theta - 1.55f) / 0.16f) + ((y - 0.08f) / 0.18f) * ((y - 0.08f) / 0.18f)))
                x -= 0.10f * earLeft
                x += 0.10f * earRight

                vertices[idx * 3] = x
                vertices[idx * 3 + 1] = y
                vertices[idx * 3 + 2] = z
                uvs[idx * 2] = u
                uvs[idx * 2 + 1] = v
                regions[idx] = classifyFaceRegion(theta, y).ordinal
                idx++
            }
        }

        val indices = buildGridIndices(stacks, slices)
        val normals = Pes3dMeshCodec.recomputeVertexNormals(vertices, indices)
        return Pes3dMeshCodec.buildP13mBin(
            role = MeshRole.FACE,
            vertices = vertices,
            normals = normals,
            uvs = uvs,
            indices = indices,
            vertexRegions = regions,
            ddsTextureBytes = ddsBytes,
            compressWithWesys = true
        )
    }

    private fun buildHairMesh(ddsBytes: ByteArray): ByteArray {
        val stacks = 18
        val slices = 28
        val vertCount = (stacks + 1) * (slices + 1)
        val vertices = FloatArray(vertCount * 3)
        val uvs = FloatArray(vertCount * 2)
        val regions = IntArray(vertCount)

        var idx = 0
        for (i in 0..stacks) {
            val v = i.toFloat() / stacks
            // Cover upper skull cap & back/sides down to nape
            val phi = v * (PI.toFloat() * 0.62f)
            val sinPhi = sin(phi)
            val cosPhi = cos(phi)

            for (j in 0..slices) {
                val u = j.toFloat() / slices
                val theta = (u - 0.5f) * 2f * PI.toFloat()
                val sinTheta = sin(theta)
                val cosTheta = cos(theta)

                // Sit slightly proud of skull surface (radius ~0.82..1.04)
                var rScale = 1.07f
                // Raise front hairline away from eyes/nose
                var yOffset = 0.04f
                if (cosTheta > 0.25f && phi > 0.72f) {
                    yOffset += 0.26f * (cosTheta - 0.25f) * ((phi - 0.72f) / 1.2f)
                    rScale *= 0.98f
                }
                // Layered hair volume ridges
                val ridge = 0.025f * sin(theta * 9f) * sinPhi
                val x = (0.78f * rScale + ridge) * sinPhi * sinTheta
                val y = (0.99f * rScale) * cosPhi + yOffset
                val z = (0.87f * rScale + ridge) * sinPhi * cosTheta

                vertices[idx * 3] = x
                vertices[idx * 3 + 1] = y
                vertices[idx * 3 + 2] = z
                uvs[idx * 2] = u
                uvs[idx * 2 + 1] = v
                regions[idx] = classifyHairRegion(theta, y).ordinal
                idx++
            }
        }

        val indices = buildGridIndices(stacks, slices)
        val normals = Pes3dMeshCodec.recomputeVertexNormals(vertices, indices)
        return Pes3dMeshCodec.buildP13mBin(
            role = MeshRole.HAIR,
            vertices = vertices,
            normals = normals,
            uvs = uvs,
            indices = indices,
            vertexRegions = regions,
            ddsTextureBytes = ddsBytes,
            compressWithWesys = true
        )
    }

    private fun buildGridIndices(stacks: Int, slices: Int): ShortArray {
        val list = ShortArray(stacks * slices * 6)
        var k = 0
        for (i in 0 until stacks) {
            for (j in 0 until slices) {
                val a = (i * (slices + 1) + j).toShort()
                val b = ((i + 1) * (slices + 1) + j).toShort()
                val c = ((i + 1) * (slices + 1) + (j + 1)).toShort()
                val d = (i * (slices + 1) + (j + 1)).toShort()
                list[k++] = a; list[k++] = b; list[k++] = d
                list[k++] = b; list[k++] = c; list[k++] = d
            }
        }
        return list
    }

    private fun classifyFaceRegion(theta: Float, y: Float): AnatomicalRegion {
        if (abs(theta) > 1.32f && y in -0.2f..0.3f) return AnatomicalRegion.EARS
        if (abs(theta) > 1.75f || y > 0.55f) return AnatomicalRegion.HEAD_BASE
        if (y > 0.38f) return AnatomicalRegion.FOREHEAD
        if (y in 0.28f..0.38f && abs(theta) < 0.7f) return AnatomicalRegion.EYEBROWS
        if (y in 0.12f..0.28f && abs(theta) in 0.18f..0.62f) return AnatomicalRegion.EYES
        if (y in -0.14f..0.26f && abs(theta) <= 0.22f) return AnatomicalRegion.NOSE
        if (y in -0.18f..0.15f && abs(theta) in 0.24f..0.85f) return AnatomicalRegion.CHEEKS
        if (y in -0.38f..-0.18f && abs(theta) < 0.42f) return AnatomicalRegion.LIPS
        if (y < -0.25f) return AnatomicalRegion.JAW_CHIN
        return AnatomicalRegion.HEAD_BASE
    }

    private fun classifyHairRegion(theta: Float, y: Float): AnatomicalRegion {
        if (y > 0.65f) return AnatomicalRegion.HAIR_CROWN
        if (cos(theta) > 0.3f) return AnatomicalRegion.HAIR_FRONT
        if (cos(theta) < -0.3f) return AnatomicalRegion.HAIR_BACK
        return AnatomicalRegion.HAIR_SIDES
    }

    private fun buildProceduralFaceDds(w: Int, h: Int): ByteArray {
        val px = IntArray(w * h)
        for (y in 0 until h) {
            val v = y.toFloat() / h
            for (x in 0 until w) {
                val u = x.toFloat() / w
                var r = 216
                var g = 171
                var b = 140

                // Subtle skin pore variation
                val pore = (((x * 13 + y * 29) % 7) - 3) * 2
                r += pore; g += pore; b += pore

                // Eyebrows around u=0.38..0.46 & 0.54..0.62, v=0.35
                val dxL = abs(u - 0.43f)
                val dxR = abs(u - 0.57f)
                val dyBrow = abs(v - 0.36f)
                if ((dxL < 0.045f || dxR < 0.045f) && dyBrow < 0.018f) {
                    r = 45; g = 34; b = 26
                }

                // Eyes around v=0.41
                val dyEye = abs(v - 0.415f)
                if ((abs(u - 0.43f) < 0.032f || abs(u - 0.57f) < 0.032f) && dyEye < 0.018f) {
                    val irisDist = minOf(abs(u - 0.43f), abs(u - 0.57f))
                    if (irisDist < 0.012f) {
                        r = 38; g = 46; b = 52
                    } else {
                        r = 236; g = 232; b = 228
                    }
                }

                // Lips around u=0.5, v=0.61
                if (abs(u - 0.5f) < 0.055f && abs(v - 0.61f) < 0.024f) {
                    r = 178; g = 104; b = 96
                }

                // Subtle cheek blush & nose shading
                val cheekShade = max(0f, 1f - sqrt((u - 0.5f) * (u - 0.5f) + (v - 0.5f) * (v - 0.5f)) * 2f)
                r = (r + (cheekShade * 10).toInt()).coerceIn(0, 255)
                g = g.coerceIn(0, 255)
                b = b.coerceIn(0, 255)
                px[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return DdsAndImageCodec.encodeDds(w, h, px, TextureFormatKind.DDS_DXT5, mipMapCount = 2)
    }

    private fun buildProceduralHairDds(w: Int, h: Int): ByteArray {
        val px = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val strand = (sin(x * 0.45f) * 14f + cos(y * 0.15f) * 6f).toInt()
                val r = (46 + strand).coerceIn(15, 90)
                val g = (34 + strand).coerceIn(10, 75)
                val b = (28 + strand).coerceIn(8, 65)
                px[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return DdsAndImageCodec.encodeDds(w, h, px, TextureFormatKind.DDS_DXT5, mipMapCount = 2)
    }
}
