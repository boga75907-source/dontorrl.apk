package com.example.pes.studio3d

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.graphics.Bitmap
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.example.pes.binary.DecodedTexture
import com.example.pes.binary.PesMeshModel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

enum class ViewportRenderMode(val label: String) {
    TEXTURED("Textured"),
    SOLID("Solid Clay"),
    WIREFRAME("Wireframe"),
    BEFORE_AFTER("Before / After")
}

enum class StudioBackgroundPreset(
    val label: String,
    val r: Float,
    val g: Float,
    val b: Float
) {
    DARK_STUDIO("Dark Studio", 0.055f, 0.070f, 0.095f),
    CHARCOAL("Charcoal", 0.11f, 0.12f, 0.15f),
    NEUTRAL_SLATE("Neutral Slate", 0.18f, 0.21f, 0.26f),
    PITCH_GREEN("Pitch Studio", 0.06f, 0.14f, 0.10f)
}

data class CameraOrbitState(
    val yawDeg: Float = 18f,
    val pitchDeg: Float = 8f,
    val distance: Float = 3.2f,
    val panX: Float = 0f,
    val panY: Float = 0.05f
)

data class StudioMeshRenderPayload(
    val model: PesMeshModel,
    val texture: DecodedTexture?,
    val tintR: Float = 1f,
    val tintG: Float = 1f,
    val tintB: Float = 1f,
    val highlightRegionOrdinal: Int? = null,
    val selectedVertexIndex: Int? = null
)

@Composable
fun Studio3dViewport(
    facePayload: StudioMeshRenderPayload?,
    hairPayload: StudioMeshRenderPayload?,
    beforeOverlayPayload: StudioMeshRenderPayload?,
    renderMode: ViewportRenderMode,
    backgroundPreset: StudioBackgroundPreset,
    lightIntensity: Float,
    cameraResetNonce: Int,
    modifier: Modifier = Modifier
) {
    val renderer = remember { PesStudioGlRenderer() }

    LaunchedEffect(
        facePayload,
        hairPayload,
        beforeOverlayPayload,
        renderMode,
        backgroundPreset,
        lightIntensity
    ) {
        renderer.updateScene(
            face = facePayload,
            hair = hairPayload,
            beforeOverlay = beforeOverlayPayload,
            renderMode = renderMode,
            background = backgroundPreset,
            lightIntensity = lightIntensity
        )
    }

    LaunchedEffect(cameraResetNonce) {
        if (cameraResetNonce > 0) {
            renderer.resetCamera()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            OrbitGlSurfaceView(ctx, renderer)
        }
    )
}

private class OrbitGlSurfaceView(
    context: Context,
    private val studioRenderer: PesStudioGlRenderer
) : GLSurfaceView(context) {

    private var prevX = 0f
    private var prevY = 0f
    private var prevSpan = 0f
    private var isTwoFinger = false

    init {
        setEGLContextClientVersion(2)
        setRenderer(studioRenderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                prevX = event.x
                prevY = event.y
                isTwoFinger = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    isTwoFinger = true
                    prevSpan = hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1))
                    prevX = (event.getX(0) + event.getX(1)) / 2f
                    prevY = (event.getY(0) + event.getY(1)) / 2f
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val span = hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1))
                    val midX = (event.getX(0) + event.getX(1)) / 2f
                    val midY = (event.getY(0) + event.getY(1)) / 2f
                    val dSpan = span - prevSpan
                    val dx = midX - prevX
                    val dy = midY - prevY
                    studioRenderer.zoomBy(-dSpan * 0.008f)
                    studioRenderer.panBy(-dx * 0.003f, dy * 0.003f)
                    prevSpan = span
                    prevX = midX
                    prevY = midY
                } else if (!isTwoFinger) {
                    val dx = event.x - prevX
                    val dy = event.y - prevY
                    studioRenderer.orbitBy(dx * 0.45f, dy * 0.45f)
                    prevX = event.x
                    prevY = event.y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isTwoFinger = false
            }
        }
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_SCROLL) {
            val vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            studioRenderer.zoomBy(-vScroll * 0.25f)
            return true
        }
        return super.onGenericMotionEvent(event)
    }
}

private class GlMeshBuffers(
    val vertexCount: Int,
    val indexCount: Int,
    val vertexBuf: FloatBuffer,
    val normalBuf: FloatBuffer,
    val uvBuf: FloatBuffer,
    val indexBuf: ShortBuffer,
    val wireIndexBuf: ShortBuffer,
    val wireIndexCount: Int
)

private class PesStudioGlRenderer : GLSurfaceView.Renderer {

    @Volatile private var camera = CameraOrbitState()
    @Volatile private var pendingFace: StudioMeshRenderPayload? = null
    @Volatile private var pendingHair: StudioMeshRenderPayload? = null
    @Volatile private var pendingBefore: StudioMeshRenderPayload? = null
    @Volatile private var renderMode = ViewportRenderMode.TEXTURED
    @Volatile private var bgPreset = StudioBackgroundPreset.DARK_STUDIO
    @Volatile private var lightIntensity = 1.0f
    @Volatile private var sceneDirty = true

    private var program = 0
    private var aPos = 0
    private var aNorm = 0
    private var aUv = 0
    private var uMvp = 0
    private var uModel = 0
    private var uLightDir = 0
    private var uLightIntensity = 0
    private var uTint = 0
    private var uUseTex = 0
    private var uWireColor = 0
    private var uUseWire = 0
    private var uTexSampler = 0

    private var faceBuffers: GlMeshBuffers? = null
    private var hairBuffers: GlMeshBuffers? = null
    private var beforeBuffers: GlMeshBuffers? = null
    private var faceTexId = 0
    private var hairTexId = 0
    private var uploadedFaceTexRef: DecodedTexture? = null
    private var uploadedHairTexRef: DecodedTexture? = null

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    fun updateScene(
        face: StudioMeshRenderPayload?,
        hair: StudioMeshRenderPayload?,
        beforeOverlay: StudioMeshRenderPayload?,
        renderMode: ViewportRenderMode,
        background: StudioBackgroundPreset,
        lightIntensity: Float
    ) {
        this.pendingFace = face
        this.pendingHair = hair
        this.pendingBefore = beforeOverlay
        this.renderMode = renderMode
        this.bgPreset = background
        this.lightIntensity = lightIntensity
        this.sceneDirty = true
    }

    fun orbitBy(dYaw: Float, dPitch: Float) {
        val c = camera
        camera = c.copy(
            yawDeg = c.yawDeg + dYaw,
            pitchDeg = (c.pitchDeg + dPitch).coerceIn(-80f, 80f)
        )
    }

    fun zoomBy(delta: Float) {
        val c = camera
        camera = c.copy(distance = (c.distance + delta).coerceIn(1.3f, 8.5f))
    }

    fun panBy(dx: Float, dy: Float) {
        val c = camera
        camera = c.copy(
            panX = (c.panX + dx).coerceIn(-1.5f, 1.5f),
            panY = (c.panY + dy).coerceIn(-1.5f, 1.5f)
        )
    }

    fun resetCamera() {
        camera = CameraOrbitState()
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        program = buildShaderProgram()
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aNorm = GLES20.glGetAttribLocation(program, "aNorm")
        aUv = GLES20.glGetAttribLocation(program, "aUv")
        uMvp = GLES20.glGetUniformLocation(program, "uMvp")
        uModel = GLES20.glGetUniformLocation(program, "uModel")
        uLightDir = GLES20.glGetUniformLocation(program, "uLightDir")
        uLightIntensity = GLES20.glGetUniformLocation(program, "uLightIntensity")
        uTint = GLES20.glGetUniformLocation(program, "uTint")
        uUseTex = GLES20.glGetUniformLocation(program, "uUseTex")
        uWireColor = GLES20.glGetUniformLocation(program, "uWireColor")
        uUseWire = GLES20.glGetUniformLocation(program, "uUseWire")
        uTexSampler = GLES20.glGetUniformLocation(program, "uTexSampler")
        sceneDirty = true
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        val aspect = width.toFloat() / maxOf(1, height).toFloat()
        Matrix.perspectiveM(projMatrix, 0, 42f, aspect, 0.1f, 50f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val bg = bgPreset
        GLES20.glClearColor(bg.r, bg.g, bg.b, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        if (sceneDirty) {
            syncBuffers()
            sceneDirty = false
        }

        GLES20.glUseProgram(program)

        val cam = camera
        val yawRad = Math.toRadians(cam.yawDeg.toDouble())
        val pitchRad = Math.toRadians(cam.pitchDeg.toDouble())
        val eyeX = cam.panX + (cam.distance * cos(pitchRad) * sin(yawRad)).toFloat()
        val eyeY = cam.panY + (cam.distance * sin(pitchRad)).toFloat()
        val eyeZ = (cam.distance * cos(pitchRad) * cos(yawRad)).toFloat()

        Matrix.setLookAtM(viewMatrix, 0, eyeX, eyeY, eyeZ, cam.panX, cam.panY, 0f, 0f, 1f, 0f)
        Matrix.setIdentityM(modelMatrix, 0)
        val vm = FloatArray(16)
        Matrix.multiplyMM(vm, 0, viewMatrix, 0, modelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, vm, 0)

        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
        GLES20.glUniform3f(uLightDir, 0.45f, 0.65f, 0.85f)
        GLES20.glUniform1f(uLightIntensity, lightIntensity)

        val mode = renderMode
        val face = pendingFace
        val hair = pendingHair

        if (mode == ViewportRenderMode.BEFORE_AFTER && beforeBuffers != null) {
            // Draw Before ghost on left offset, After on right offset
            drawOffsetModel(beforeBuffers!!, -0.82f, faceTexId, face?.tintR ?: 0.85f, face?.tintG ?: 0.85f, face?.tintB ?: 0.85f, useTex = faceTexId != 0, wireOnly = false)
            faceBuffers?.let {
                drawOffsetModel(it, 0.82f, faceTexId, face?.tintR ?: 1f, face?.tintG ?: 1f, face?.tintB ?: 1f, useTex = faceTexId != 0, wireOnly = false)
            }
            hairBuffers?.let {
                drawOffsetModel(it, 0.82f, hairTexId, hair?.tintR ?: 1f, hair?.tintG ?: 1f, hair?.tintB ?: 1f, useTex = hairTexId != 0, wireOnly = false)
            }
            return
        }

        // Standard centered view
        faceBuffers?.let { buf ->
            val useTex = (mode == ViewportRenderMode.TEXTURED) && faceTexId != 0
            if (mode == ViewportRenderMode.WIREFRAME) {
                drawMesh(buf, 0, 0.16f, 0.20f, 0.28f, useTex = false, drawTriangles = true, drawWire = true, wireR = 0.16f, wireG = 0.62f, wireB = 1.0f)
            } else {
                drawMesh(
                    buf,
                    faceTexId,
                    face?.tintR ?: 1f,
                    face?.tintG ?: 1f,
                    face?.tintB ?: 1f,
                    useTex = useTex,
                    drawTriangles = true,
                    drawWire = false
                )
            }
        }

        hairBuffers?.let { buf ->
            val useTex = (mode == ViewportRenderMode.TEXTURED) && hairTexId != 0
            if (mode == ViewportRenderMode.WIREFRAME) {
                drawMesh(buf, 0, 0.14f, 0.16f, 0.22f, useTex = false, drawTriangles = true, drawWire = true, wireR = 0.0f, wireG = 0.90f, wireB = 1.0f)
            } else {
                drawMesh(
                    buf,
                    hairTexId,
                    hair?.tintR ?: 0.28f,
                    hair?.tintG ?: 0.22f,
                    hair?.tintB ?: 0.18f,
                    useTex = useTex,
                    drawTriangles = true,
                    drawWire = false
                )
            }
        }
    }

    private fun drawOffsetModel(
        buf: GlMeshBuffers,
        offsetX: Float,
        texId: Int,
        tintR: Float,
        tintG: Float,
        tintB: Float,
        useTex: Boolean,
        wireOnly: Boolean
    ) {
        val shiftedModel = FloatArray(16)
        Matrix.setIdentityM(shiftedModel, 0)
        Matrix.translateM(shiftedModel, 0, offsetX, 0f, 0f)
        val vm = FloatArray(16)
        val mvp = FloatArray(16)
        Matrix.multiplyMM(vm, 0, viewMatrix, 0, shiftedModel, 0)
        Matrix.multiplyMM(mvp, 0, projMatrix, 0, vm, 0)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(uModel, 1, false, shiftedModel, 0)
        drawMesh(buf, texId, tintR, tintG, tintB, useTex, drawTriangles = !wireOnly, drawWire = wireOnly)
    }

    private fun drawMesh(
        buf: GlMeshBuffers,
        texId: Int,
        tintR: Float,
        tintG: Float,
        tintB: Float,
        useTex: Boolean,
        drawTriangles: Boolean,
        drawWire: Boolean,
        wireR: Float = 0.16f,
        wireG: Float = 0.62f,
        wireB: Float = 1.0f
    ) {
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, buf.vertexBuf)

        GLES20.glEnableVertexAttribArray(aNorm)
        GLES20.glVertexAttribPointer(aNorm, 3, GLES20.GL_FLOAT, false, 0, buf.normalBuf)

        GLES20.glEnableVertexAttribArray(aUv)
        GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 0, buf.uvBuf)

        if (drawTriangles) {
            GLES20.glUniform1i(uUseWire, 0)
            GLES20.glUniform1i(uUseTex, if (useTex && texId != 0) 1 else 0)
            GLES20.glUniform3f(uTint, tintR, tintG, tintB)
            if (useTex && texId != 0) {
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
                GLES20.glUniform1i(uTexSampler, 0)
            }
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, buf.indexCount, GLES20.GL_UNSIGNED_SHORT, buf.indexBuf)
        }

        if (drawWire) {
            GLES20.glUniform1i(uUseWire, 1)
            GLES20.glUniform3f(uWireColor, wireR, wireG, wireB)
            GLES20.glLineWidth(1.5f)
            GLES20.glDrawElements(GLES20.GL_LINES, buf.wireIndexCount, GLES20.GL_UNSIGNED_SHORT, buf.wireIndexBuf)
        }

        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aNorm)
        GLES20.glDisableVertexAttribArray(aUv)
    }

    private fun syncBuffers() {
        faceBuffers = pendingFace?.model?.takeIf { it.vertexCount > 0 && it.indices.isNotEmpty() }?.let { buildGlBuffers(it) }
        hairBuffers = pendingHair?.model?.takeIf { it.vertexCount > 0 && it.indices.isNotEmpty() }?.let { buildGlBuffers(it) }
        beforeBuffers = pendingBefore?.model?.takeIf { it.vertexCount > 0 && it.indices.isNotEmpty() }?.let { buildGlBuffers(it) }

        val fTex = pendingFace?.texture
        if (fTex != null && fTex !== uploadedFaceTexRef) {
            faceTexId = uploadTexture(fTex, faceTexId)
            uploadedFaceTexRef = fTex
        }
        val hTex = pendingHair?.texture
        if (hTex != null && hTex !== uploadedHairTexRef) {
            hairTexId = uploadTexture(hTex, hairTexId)
            uploadedHairTexRef = hTex
        }
    }

    private fun buildGlBuffers(model: PesMeshModel): GlMeshBuffers {
        val vBuf = ByteBuffer.allocateDirect(model.vertices.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(model.vertices); position(0)
        }
        val nBuf = ByteBuffer.allocateDirect(model.normals.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(model.normals); position(0)
        }
        val uBuf = ByteBuffer.allocateDirect(model.uvs.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(model.uvs); position(0)
        }
        val iBuf = ByteBuffer.allocateDirect(model.indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().apply {
            put(model.indices); position(0)
        }
        // Build edge list for wireframe rendering
        val wireCount = (model.indices.size / 3) * 6
        val wireArray = ShortArray(wireCount)
        var wi = 0
        for (t in 0 until model.indices.size step 3) {
            if (t + 2 >= model.indices.size) break
            val i0 = model.indices[t]
            val i1 = model.indices[t + 1]
            val i2 = model.indices[t + 2]
            wireArray[wi++] = i0; wireArray[wi++] = i1
            wireArray[wi++] = i1; wireArray[wi++] = i2
            wireArray[wi++] = i2; wireArray[wi++] = i0
        }
        val wBuf = ByteBuffer.allocateDirect(wi * 2).order(ByteOrder.nativeOrder()).asShortBuffer().apply {
            put(wireArray, 0, wi); position(0)
        }
        return GlMeshBuffers(model.vertexCount, model.indices.size, vBuf, nBuf, uBuf, iBuf, wBuf, wi)
    }

    private fun uploadTexture(tex: DecodedTexture, existingId: Int): Int {
        val ids = IntArray(1)
        if (existingId != 0) {
            ids[0] = existingId
        } else {
            GLES20.glGenTextures(1, ids, 0)
        }
        val bmp = Bitmap.createBitmap(tex.argbPixels, tex.width, tex.height, Bitmap.Config.ARGB_8888)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
        return ids[0]
    }

    private fun buildShaderProgram(): Int {
        val vsCode = """
            attribute vec3 aPos;
            attribute vec3 aNorm;
            attribute vec2 aUv;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            varying vec3 vNorm;
            varying vec2 vUv;
            void main() {
                vNorm = normalize((uModel * vec4(aNorm, 0.0)).xyz);
                vUv = aUv;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """.trimIndent()

        val fsCode = """
            precision mediump float;
            varying vec3 vNorm;
            varying vec2 vUv;
            uniform vec3 uLightDir;
            uniform float uLightIntensity;
            uniform vec3 uTint;
            uniform int uUseTex;
            uniform int uUseWire;
            uniform vec3 uWireColor;
            uniform sampler2D uTexSampler;
            void main() {
                if (uUseWire == 1) {
                    gl_FragColor = vec4(uWireColor, 1.0);
                    return;
                }
                vec3 n = normalize(vNorm);
                vec3 keyDir = normalize(uLightDir);
                vec3 fillDir = normalize(vec3(-0.6, 0.2, 0.4));
                float diffKey = max(dot(n, keyDir), 0.0);
                float diffFill = max(dot(n, fillDir), 0.0) * 0.35;
                float rim = pow(1.0 - max(dot(n, vec3(0.0, 0.0, 1.0)), 0.0), 2.5) * 0.25;
                float lighting = clamp((0.36 + (diffKey * 0.72 + diffFill) * uLightIntensity + rim), 0.2, 1.45);
                vec3 baseColor = (uUseTex == 1) ? texture2D(uTexSampler, vUv).rgb : vec3(0.76, 0.68, 0.62);
                gl_FragColor = vec4(baseColor * uTint * lighting, 1.0);
            }
        """.trimIndent()

        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vsCode)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsCode)
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }
}
