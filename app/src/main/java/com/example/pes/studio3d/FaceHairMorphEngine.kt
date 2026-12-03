package com.example.pes.studio3d

import com.example.pes.binary.AnatomicalRegion
import com.example.pes.binary.Pes3dMeshCodec
import com.example.pes.binary.PesMeshModel
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

data class FaceMorphParams(
    val headWidth: Float = 0f,
    val headHeight: Float = 0f,
    val headDepth: Float = 0f,
    val foreheadHeight: Float = 0f,
    val browRidge: Float = 0f,
    val eyebrowArch: Float = 0f,
    val eyebrowSpacing: Float = 0f,
    val eyeSize: Float = 0f,
    val eyeSpacing: Float = 0f,
    val eyeDepth: Float = 0f,
    val noseBridge: Float = 0f,
    val noseWidth: Float = 0f,
    val noseLength: Float = 0f,
    val noseTip: Float = 0f,
    val cheekFullness: Float = 0f,
    val cheekboneHeight: Float = 0f,
    val jawWidth: Float = 0f,
    val chinLength: Float = 0f,
    val chinProtrusion: Float = 0f,
    val mouthWidth: Float = 0f,
    val lipThickness: Float = 0f,
    val mouthVertical: Float = 0f,
    val earSize: Float = 0f,
    val earAngle: Float = 0f,
    val skinToneR: Float = 1f,
    val skinToneG: Float = 1f,
    val skinToneB: Float = 1f,
    val textureDetail: Float = 1f,
    val normalMapStrength: Float = 0.5f
) {
    fun isDefault(): Boolean = this == FaceMorphParams()
}

enum class HairStylePreset(
    val label: String,
    val hairlineHeight: Float,
    val frontVolume: Float,
    val topVolume: Float,
    val sideThickness: Float,
    val backLength: Float,
    val overallScale: Float
) {
    ORIGINAL("Original BIN", 0f, 0f, 0f, 0f, 0f, 1f),
    SHORT_CROP("Short Crop", 0.04f, -0.06f, -0.08f, -0.08f, -0.10f, 0.96f),
    UNDERCUT_FADE("Undercut Fade", 0.02f, 0.14f, 0.18f, -0.14f, -0.08f, 1.00f),
    CLASSIC_TAPER("Classic Taper", 0.00f, 0.05f, 0.06f, -0.03f, 0.02f, 1.01f),
    SLICK_BACK("Slick Back", 0.05f, 0.08f, 0.12f, -0.05f, 0.12f, 1.02f),
    CURLY_AFRO("Curly Afro", -0.06f, 0.22f, 0.26f, 0.22f, 0.20f, 1.12f),
    LONG_LAYERED("Long Layered", -0.04f, 0.10f, 0.10f, 0.14f, 0.34f, 1.06f)
}

data class HairMorphParams(
    val preset: HairStylePreset = HairStylePreset.ORIGINAL,
    val hairlineHeight: Float = 0f,
    val frontVolume: Float = 0f,
    val topVolume: Float = 0f,
    val sideThickness: Float = 0f,
    val backLength: Float = 0f,
    val overallScale: Float = 1f,
    val offsetY: Float = 0f,
    val offsetZ: Float = 0f,
    val hairTintR: Float = 1f,
    val hairTintG: Float = 1f,
    val hairTintB: Float = 1f
)

data class VertexDelta(
    val dx: Float = 0f,
    val dy: Float = 0f,
    val dz: Float = 0f,
    val du: Float = 0f,
    val dv: Float = 0f
)

object FaceHairMorphEngine {

    fun applyFaceMorph(
        base: PesMeshModel,
        params: FaceMorphParams,
        vertexDeltas: Map<Int, VertexDelta> = emptyMap()
    ): PesMeshModel {
        if (base.vertexCount == 0) return base
        val out = base.cloneGeometry()
        val v = out.vertices
        val uv = out.uvs
        val reg = out.vertexRegions

        for (i in 0 until out.vertexCount) {
            val baseIdx = i * 3
            var x = v[baseIdx]
            var y = v[baseIdx + 1]
            var z = v[baseIdx + 2]

            // Global head proportions
            x *= (1f + params.headWidth * 0.28f)
            y *= (1f + params.headHeight * 0.24f)
            z *= (1f + params.headDepth * 0.28f)

            val region = AnatomicalRegion.entries.getOrElse(reg[i]) { AnatomicalRegion.HEAD_BASE }
            val sideSign = if (x >= 0f) 1f else -1f

            when (region) {
                AnatomicalRegion.FOREHEAD -> {
                    y += params.foreheadHeight * 0.12f
                    z += params.browRidge * 0.10f
                }
                AnatomicalRegion.EYEBROWS -> {
                    y += params.eyebrowArch * 0.08f
                    x += sideSign * params.eyebrowSpacing * 0.06f
                    z += params.browRidge * 0.07f
                }
                AnatomicalRegion.EYES -> {
                    val eyeScale = 1f + params.eyeSize * 0.18f
                    y = 0.20f + (y - 0.20f) * eyeScale
                    x += sideSign * params.eyeSpacing * 0.08f
                    z += params.eyeDepth * 0.09f
                }
                AnatomicalRegion.NOSE -> {
                    x *= (1f + params.noseWidth * 0.35f)
                    y -= params.noseLength * 0.10f
                    z += params.noseBridge * 0.10f
                    if (y < 0.05f) {
                        z += params.noseTip * 0.12f
                    }
                }
                AnatomicalRegion.CHEEKS -> {
                    x += sideSign * params.cheekFullness * 0.10f
                    z += params.cheekFullness * 0.08f
                    y += params.cheekboneHeight * 0.08f
                }
                AnatomicalRegion.JAW_CHIN -> {
                    x *= (1f + params.jawWidth * 0.32f)
                    y -= params.chinLength * 0.12f
                    z += params.chinProtrusion * 0.12f
                }
                AnatomicalRegion.LIPS -> {
                    x *= (1f + params.mouthWidth * 0.28f)
                    y += params.mouthVertical * 0.08f
                    val lipCenterY = -0.30f + params.mouthVertical * 0.08f
                    y = lipCenterY + (y - lipCenterY) * (1f + params.lipThickness * 0.40f)
                    z += params.lipThickness * 0.07f
                }
                AnatomicalRegion.EARS -> {
                    val earScale = 1f + params.earSize * 0.32f
                    y = 0.06f + (y - 0.06f) * earScale
                    x += sideSign * params.earAngle * 0.12f
                }
                else -> {}
            }

            vertexDeltas[i]?.let { d ->
                x += d.dx
                y += d.dy
                z += d.dz
                uv[i * 2] = (uv[i * 2] + d.du).coerceIn(0f, 1f)
                uv[i * 2 + 1] = (uv[i * 2 + 1] + d.dv).coerceIn(0f, 1f)
            }

            v[baseIdx] = x
            v[baseIdx + 1] = y
            v[baseIdx + 2] = z
        }

        val norms = Pes3dMeshCodec.recomputeVertexNormals(v, out.indices)
        norms.copyInto(out.normals)
        return out
    }

    fun applyHairMorph(
        base: PesMeshModel,
        params: HairMorphParams,
        vertexDeltas: Map<Int, VertexDelta> = emptyMap()
    ): PesMeshModel {
        if (base.vertexCount == 0) return base
        val out = base.cloneGeometry()
        val v = out.vertices
        val uv = out.uvs
        val reg = out.vertexRegions

        for (i in 0 until out.vertexCount) {
            val baseIdx = i * 3
            var x = v[baseIdx] * params.overallScale
            var y = v[baseIdx + 1] * params.overallScale + params.offsetY
            var z = v[baseIdx + 2] * params.overallScale + params.offsetZ

            val region = AnatomicalRegion.entries.getOrElse(reg[i]) { AnatomicalRegion.HAIR_CROWN }
            val sideSign = if (x >= 0f) 1f else -1f

            when (region) {
                AnatomicalRegion.HAIR_CROWN -> {
                    y += params.topVolume * 0.25f
                    x *= (1f + params.topVolume * 0.10f)
                    if (params.preset == HairStylePreset.CURLY_AFRO) {
                        val ripple = 0.03f * sin(x * 16f) * cos(z * 16f)
                        y += abs(ripple)
                    }
                }
                AnatomicalRegion.HAIR_FRONT -> {
                    y += params.hairlineHeight * 0.18f
                    z += params.frontVolume * 0.22f
                    y += params.frontVolume * 0.08f
                }
                AnatomicalRegion.HAIR_SIDES -> {
                    x += sideSign * params.sideThickness * 0.18f
                }
                AnatomicalRegion.HAIR_BACK -> {
                    y -= params.backLength * 0.35f
                    z -= params.backLength * 0.12f
                }
                else -> {
                    y += params.topVolume * 0.12f
                }
            }

            vertexDeltas[i]?.let { d ->
                x += d.dx
                y += d.dy
                z += d.dz
                uv[i * 2] = (uv[i * 2] + d.du).coerceIn(0f, 1f)
                uv[i * 2 + 1] = (uv[i * 2 + 1] + d.dv).coerceIn(0f, 1f)
            }

            v[baseIdx] = x
            v[baseIdx + 1] = y
            v[baseIdx + 2] = z
        }

        val norms = Pes3dMeshCodec.recomputeVertexNormals(v, out.indices)
        norms.copyInto(out.normals)
        return out
    }
}
