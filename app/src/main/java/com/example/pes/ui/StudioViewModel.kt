package com.example.pes.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.pes.binary.*
import com.example.pes.studio3d.*
import com.example.pes.workspace.ProjectSnapshot
import com.example.pes.workspace.ProjectWorkspaceManager
import com.example.pes.workspace.WorkspaceFileEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

enum class StudioDestination(val label: String) {
    HOME("HOME"),
    FILE_MANAGER("FILE MANAGER"),
    IMG_EXPLORER("IMG EXPLORER"),
    FACE_STUDIO("FACE STUDIO"),
    HAIR_STUDIO("HAIR STUDIO"),
    TEXTURE_EDITOR("TEXTURE EDITOR"),
    HEX_EDITOR("HEX EDITOR"),
    EDIT_BIN_EDITOR("EDIT.BIN EDITOR"),
    PROJECT_MANAGER("PROJECT MANAGER"),
    EXPORT_CENTER("EXPORT CENTER"),
    SETTINGS("SETTINGS")
}

data class EditHistoryEvent(
    val id: Long,
    val description: String,
    val target: String,
    val faceParams: FaceMorphParams,
    val hairParams: HairMorphParams,
    val faceVertexDeltas: Map<Int, VertexDelta>,
    val hairVertexDeltas: Map<Int, VertexDelta>
)

data class StudioSettings(
    val autosaveEnabled: Boolean = true,
    val lightIntensity: Float = 1.0f,
    val defaultBackground: StudioBackgroundPreset = StudioBackgroundPreset.DARK_STUDIO,
    val showHeadWithHair: Boolean = true,
    val preserveMipmaps: Boolean = true
)

data class StudioUiState(
    val activeDestination: StudioDestination = StudioDestination.HOME,
    val isBusy: Boolean = false,
    val progress: Float = 0f,
    val statusBanner: String = "Ready. Import PES 2013 files or load the Calibration Test Pack.",
    val errorBanner: String? = null,
    val files: List<WorkspaceFileEntry> = emptyList(),
    val fileSearchQuery: String = "",

    // IMG Explorer
    val activeImgEntry: WorkspaceFileEntry? = null,
    val afsArchive: AfsArchive? = null,
    val imgSearchQuery: String = "",
    val stagedImgReplacements: Map<Int, ByteArray> = emptyMap(),
    val activeFaceImgSlotIndex: Int? = null,
    val activeHairImgSlotIndex: Int? = null,

    // Face & Hair 3D Studio
    val activeFaceFileName: String = "None loaded",
    val originalFaceBinBytes: ByteArray? = null,
    val currentFaceBinBytes: ByteArray? = null,
    val baseFaceModel: PesMeshModel? = null,
    val editedFaceModel: PesMeshModel? = null,
    val faceMorph: FaceMorphParams = FaceMorphParams(),
    val faceVertexDeltas: Map<Int, VertexDelta> = emptyMap(),
    val selectedFaceRegion: AnatomicalRegion = AnatomicalRegion.NOSE,
    val selectedFaceVertexIdx: Int = 0,

    val activeHairFileName: String = "None loaded",
    val originalHairBinBytes: ByteArray? = null,
    val currentHairBinBytes: ByteArray? = null,
    val baseHairModel: PesMeshModel? = null,
    val editedHairModel: PesMeshModel? = null,
    val hairMorph: HairMorphParams = HairMorphParams(),
    val hairVertexDeltas: Map<Int, VertexDelta> = emptyMap(),
    val selectedHairRegion: AnatomicalRegion = AnatomicalRegion.HAIR_FRONT,
    val selectedHairVertexIdx: Int = 0,

    val renderMode: ViewportRenderMode = ViewportRenderMode.TEXTURED,
    val backgroundPreset: StudioBackgroundPreset = StudioBackgroundPreset.DARK_STUDIO,
    val cameraResetNonce: Int = 0,

    // Direct BIN Diffs
    val faceDiffRanges: List<BinaryDiffRange> = emptyList(),
    val hairDiffRanges: List<BinaryDiffRange> = emptyList(),

    // Texture Editor
    val activeTextureTarget: String = "Face Skin DDS",
    val activeTexture: DecodedTexture? = null,
    val originalTexture: DecodedTexture? = null,
    val texBrightness: Float = 0f,
    val texContrast: Float = 1f,
    val texSaturation: Float = 1f,
    val showUvOverlay: Boolean = true,
    val brushEnabled: Boolean = false,
    val brushColorArgb: Int = 0xFFD8A080.toInt(),
    val brushRadiusPx: Int = 4,

    // HEX Editor
    val hexTargetName: String = "No file loaded",
    val hexOriginalBytes: ByteArray = ByteArray(0),
    val hexBytes: ByteArray = ByteArray(0),
    val hexRegions: List<BinaryRegion> = emptyList(),
    val hexOffsetPage: Int = 0,
    val hexSearchQuery: String = "",
    val hexSelectedOffset: Int? = null,

    // EDIT.bin Editor
    val activeEditFileName: String = "None loaded",
    val originalEditBinBytes: ByteArray? = null,
    val currentEditBinBytes: ByteArray? = null,
    val editBinDoc: EditBinDocument? = null,
    val selectedEditPlayerIndex: Int? = null,

    // Project & Export Center
    val history: List<EditHistoryEvent> = emptyList(),
    val redoHistory: List<EditHistoryEvent> = emptyList(),
    val snapshots: List<ProjectSnapshot> = emptyList(),
    val lastValidationReport: ValidationReport? = null,
    val rebuiltImgFile: File? = null,

    // Settings & Plugins
    val settings: StudioSettings = StudioSettings(),
    val plugins: List<ParserPluginDescriptor> = PesSignatureDetector.allPlugins()
)

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val workspace = ProjectWorkspaceManager(application)
    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    fun navigateTo(dest: StudioDestination) {
        _uiState.update { it.copy(activeDestination = dest, errorBanner = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorBanner = null) }
    }

    fun updateFileSearch(query: String) {
        _uiState.update { it.copy(fileSearchQuery = query) }
    }

    fun updateImgSearch(query: String) {
        _uiState.update { it.copy(imgSearchQuery = query) }
    }

    fun importFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, progress = 0f, errorBanner = null, statusBanner = "Importing ${uris.size} file(s)...") }
            try {
                val imported = withContext(Dispatchers.IO) {
                    val cr = getApplication<Application>().contentResolver
                    uris.mapIndexed { idx, uri ->
                        workspace.importFromUri(cr, uri) { p ->
                            val overall = (idx + p) / uris.size.toFloat()
                            _uiState.update { s -> s.copy(progress = overall) }
                        }
                    }
                }
                _uiState.update { s ->
                    s.copy(
                        isBusy = false,
                        progress = 1f,
                        files = imported + s.files,
                        statusBanner = "Imported ${imported.size} file(s) with automatic backups."
                    )
                }
                imported.firstOrNull()?.let { openWorkspaceFile(it) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorBanner = "Import failed: ${e.message}") }
            }
        }
    }

    fun loadCalibrationWorkspace() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, progress = 0.2f, errorBanner = null, statusBanner = "Building Calibration Test Workspace...") }
            try {
                val entries = withContext(Dispatchers.IO) { workspace.createCalibrationWorkspaceFiles() }
                _uiState.update { s ->
                    s.copy(
                        isBusy = false,
                        progress = 1f,
                        files = entries + s.files,
                        statusBanner = "Loaded Calibration Test Pack (AFS IMG + WESYS Face/Hair BIN + EDIT.bin)."
                    )
                }
                val imgEntry = entries.first { it.detectedFormat == PesFileFormat.AFS_IMG }
                val faceEntry = entries.first { it.detectedFormat == PesFileFormat.PES_3D_FACE_BIN }
                val hairEntry = entries.first { it.detectedFormat == PesFileFormat.PES_3D_HAIR_BIN }
                val editEntry = entries.first { it.detectedFormat == PesFileFormat.PES_EDIT_BIN }
                openImgFile(imgEntry, navigate = false)
                loadFaceBytes(faceEntry.name, faceEntry.file.readBytes(), imgSlotIndex = 0, navigate = false)
                loadHairBytes(hairEntry.name, hairEntry.file.readBytes(), imgSlotIndex = 1, navigate = false)
                loadEditBytes(editEntry.name, editEntry.file.readBytes(), navigate = false)
                createSnapshot("Initial Calibration Pack")
                _uiState.update { it.copy(activeDestination = StudioDestination.FACE_STUDIO) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorBanner = "Failed to generate calibration pack: ${e.message}") }
            }
        }
    }

    fun openWorkspaceFile(entry: WorkspaceFileEntry) {
        viewModelScope.launch {
            try {
                when (entry.detectedFormat) {
                    PesFileFormat.AFS_IMG -> openImgFile(entry, navigate = true)
                    PesFileFormat.PES_3D_FACE_BIN -> {
                        val bytes = withContext(Dispatchers.IO) { entry.file.readBytes() }
                        loadFaceBytes(entry.name, bytes, imgSlotIndex = null, navigate = true)
                    }
                    PesFileFormat.PES_3D_HAIR_BIN -> {
                        val bytes = withContext(Dispatchers.IO) { entry.file.readBytes() }
                        loadHairBytes(entry.name, bytes, imgSlotIndex = null, navigate = true)
                    }
                    PesFileFormat.PES_EDIT_BIN -> {
                        val bytes = withContext(Dispatchers.IO) { entry.file.readBytes() }
                        loadEditBytes(entry.name, bytes, navigate = true)
                    }
                    PesFileFormat.DDS_TEXTURE, PesFileFormat.PNG_IMAGE, PesFileFormat.BMP_IMAGE, PesFileFormat.TGA_IMAGE -> {
                        val bytes = withContext(Dispatchers.IO) { entry.file.readBytes() }
                        val decoded = workspace.decodeImageWithBitmapFallback(bytes, entry.name)
                        if (decoded != null) {
                            _uiState.update {
                                it.copy(
                                    activeTextureTarget = entry.name,
                                    activeTexture = decoded,
                                    originalTexture = decoded.copy(argbPixels = decoded.argbPixels.copyOf()),
                                    texBrightness = 0f,
                                    texContrast = 1f,
                                    texSaturation = 1f,
                                    activeDestination = StudioDestination.TEXTURE_EDITOR,
                                    statusBanner = "Opened texture ${entry.name} (${decoded.width}x${decoded.height} ${decoded.sourceFormat.label})"
                                )
                            }
                        } else {
                            openInHexEditor(entry.name, bytes, PesSignatureDetector.buildBasicRegions(bytes, entry.detectedFormat))
                        }
                    }
                    else -> {
                        val bytes = withContext(Dispatchers.IO) {
                            val maxRead = minOf(entry.file.length(), 4L * 1024L * 1024L).toInt()
                            ByteArray(maxRead).also { buf -> entry.file.inputStream().use { it.read(buf) } }
                        }
                        val meshProbe = Pes3dMeshCodec.parse(bytes)
                        if (meshProbe.textures.isNotEmpty() || meshProbe.validationStatus == ValidationStatus.VERIFIED) {
                            loadFaceBytes(entry.name, bytes, imgSlotIndex = null, navigate = true)
                        } else {
                            openInHexEditor(entry.name, bytes, meshProbe.regions)
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorBanner = "Could not open ${entry.name}: ${e.message}") }
            }
        }
    }

    private fun openImgFile(entry: WorkspaceFileEntry, navigate: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusBanner = "Indexing AFS IMG ${entry.name}...") }
            val archive = withContext(Dispatchers.IO) { AfsImgParser.parseFromFile(entry.file) }
            _uiState.update {
                it.copy(
                    isBusy = false,
                    activeImgEntry = entry,
                    afsArchive = archive,
                    stagedImgReplacements = emptyMap(),
                    rebuiltImgFile = null,
                    activeDestination = if (navigate) StudioDestination.IMG_EXPLORER else it.activeDestination,
                    statusBanner = "Indexed ${archive.fileCount} entries in ${entry.name} (${archive.validationStatus.label})."
                )
            }
        }
    }

    fun extractAndOpenImgEntry(entry: AfsEntry) {
        val imgFile = _uiState.value.activeImgEntry?.file ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusBanner = "Extracting ${entry.name}...") }
            try {
                val rawBytes = withContext(Dispatchers.IO) {
                    _uiState.value.stagedImgReplacements[entry.index] ?: AfsImgParser.extractEntry(imgFile, entry)
                }
                val fileRecord = withContext(Dispatchers.IO) {
                    workspace.writeExtractedBinEntry(entry.name, rawBytes)
                }
                _uiState.update { s ->
                    s.copy(
                        isBusy = false,
                        files = listOf(fileRecord) + s.files
                    )
                }
                val unwrappedFmt = PesSignatureDetector.detectUnwrappedFormat(rawBytes, entry.name)
                when (unwrappedFmt) {
                    PesFileFormat.PES_3D_FACE_BIN -> loadFaceBytes(entry.name, rawBytes, entry.index, navigate = true)
                    PesFileFormat.PES_3D_HAIR_BIN -> loadHairBytes(entry.name, rawBytes, entry.index, navigate = true)
                    PesFileFormat.PES_EDIT_BIN -> loadEditBytes(entry.name, rawBytes, navigate = true)
                    else -> {
                        val mesh = Pes3dMeshCodec.parse(rawBytes)
                        if (mesh.role == MeshRole.HAIR) {
                            loadHairBytes(entry.name, rawBytes, entry.index, navigate = true)
                        } else if (mesh.validationStatus != ValidationStatus.UNKNOWN_FORMAT) {
                            loadFaceBytes(entry.name, rawBytes, entry.index, navigate = true)
                        } else {
                            openInHexEditor(entry.name, rawBytes, mesh.regions)
                        }
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorBanner = "Extraction failed: ${e.message}") }
            }
        }
    }

    private fun loadFaceBytes(name: String, rawBytes: ByteArray, imgSlotIndex: Int?, navigate: Boolean) {
        val parsed = Pes3dMeshCodec.parse(rawBytes)
        val firstTex = parsed.textures.firstOrNull()
        _uiState.update {
            it.copy(
                activeFaceFileName = name,
                originalFaceBinBytes = rawBytes,
                currentFaceBinBytes = rawBytes,
                baseFaceModel = parsed,
                editedFaceModel = parsed,
                faceMorph = FaceMorphParams(),
                faceVertexDeltas = emptyMap(),
                faceDiffRanges = emptyList(),
                activeFaceImgSlotIndex = imgSlotIndex ?: it.activeFaceImgSlotIndex,
                activeTextureTarget = if (firstTex != null) "$name (Face Texture)" else it.activeTextureTarget,
                activeTexture = firstTex ?: it.activeTexture,
                originalTexture = firstTex?.copy(argbPixels = firstTex.argbPixels.copyOf()) ?: it.originalTexture,
                hexTargetName = name,
                hexOriginalBytes = parsed.rawDecompressedBytes,
                hexBytes = parsed.rawDecompressedBytes,
                hexRegions = parsed.regions,
                activeDestination = if (navigate) StudioDestination.FACE_STUDIO else it.activeDestination,
                statusBanner = parsed.notes.firstOrNull() ?: "Loaded $name (${parsed.validationStatus.label})"
            )
        }
    }

    private fun loadHairBytes(name: String, rawBytes: ByteArray, imgSlotIndex: Int?, navigate: Boolean) {
        val parsed = Pes3dMeshCodec.parse(rawBytes)
        val firstTex = parsed.textures.firstOrNull()
        _uiState.update {
            it.copy(
                activeHairFileName = name,
                originalHairBinBytes = rawBytes,
                currentHairBinBytes = rawBytes,
                baseHairModel = parsed,
                editedHairModel = parsed,
                hairMorph = HairMorphParams(),
                hairVertexDeltas = emptyMap(),
                hairDiffRanges = emptyList(),
                activeHairImgSlotIndex = imgSlotIndex ?: it.activeHairImgSlotIndex,
                activeTextureTarget = if (navigate && firstTex != null) "$name (Hair Texture)" else it.activeTextureTarget,
                activeTexture = if (navigate && firstTex != null) firstTex else it.activeTexture,
                originalTexture = if (navigate && firstTex != null) firstTex.copy(argbPixels = firstTex.argbPixels.copyOf()) else it.originalTexture,
                hexTargetName = if (navigate) name else it.hexTargetName,
                hexOriginalBytes = if (navigate) parsed.rawDecompressedBytes else it.hexOriginalBytes,
                hexBytes = if (navigate) parsed.rawDecompressedBytes else it.hexBytes,
                hexRegions = if (navigate) parsed.regions else it.hexRegions,
                activeDestination = if (navigate) StudioDestination.HAIR_STUDIO else it.activeDestination,
                statusBanner = parsed.notes.firstOrNull() ?: "Loaded $name (${parsed.validationStatus.label})"
            )
        }
    }

    private fun loadEditBytes(name: String, rawBytes: ByteArray, navigate: Boolean) {
        val doc = EditBinParser.parse(rawBytes)
        _uiState.update {
            it.copy(
                activeEditFileName = name,
                originalEditBinBytes = rawBytes,
                currentEditBinBytes = rawBytes,
                editBinDoc = doc,
                selectedEditPlayerIndex = doc.players.firstOrNull()?.recordIndex,
                hexTargetName = if (navigate) name else it.hexTargetName,
                hexOriginalBytes = if (navigate) doc.rawDecompressedBytes else it.hexOriginalBytes,
                hexBytes = if (navigate) doc.rawDecompressedBytes else it.hexBytes,
                hexRegions = if (navigate) doc.regions else it.hexRegions,
                activeDestination = if (navigate) StudioDestination.EDIT_BIN_EDITOR else it.activeDestination,
                statusBanner = doc.formatNote
            )
        }
    }

    fun openInHexEditor(name: String, bytes: ByteArray, regions: List<BinaryRegion>) {
        _uiState.update {
            it.copy(
                hexTargetName = name,
                hexOriginalBytes = bytes,
                hexBytes = bytes,
                hexRegions = regions,
                hexOffsetPage = 0,
                hexSelectedOffset = null,
                activeDestination = StudioDestination.HEX_EDITOR,
                statusBanner = "Inspecting $name in HEX & Binary Structure Viewer (${bytes.size} bytes)."
            )
        }
    }

    fun updateFaceMorph(label: String, updater: (FaceMorphParams) -> FaceMorphParams) {
        val state = _uiState.value
        val base = state.baseFaceModel ?: return
        if (base.validationStatus != ValidationStatus.VERIFIED) {
            _uiState.update { it.copy(errorBanner = "Direct 3D->BIN editing is locked because format is ${base.validationStatus.label}.") }
            return
        }
        val nextParams = updater(state.faceMorph)
        val historyEntry = EditHistoryEvent(
            id = System.nanoTime(),
            description = label,
            target = "Face",
            faceParams = state.faceMorph,
            hairParams = state.hairMorph,
            faceVertexDeltas = state.faceVertexDeltas,
            hairVertexDeltas = state.hairVertexDeltas
        )
        val deformed = FaceHairMorphEngine.applyFaceMorph(base, nextParams, state.faceVertexDeltas)
        val serialized = Pes3dMeshCodec.serializeToBin(deformed)
        val orig = state.originalFaceBinBytes ?: serialized
        val diffs = PesBinaryUtils.computeDiffRanges(orig, serialized, "Face Vertex/Normal Update")
        val slotIdx = state.activeFaceImgSlotIndex
        val nextStaged = if (slotIdx != null) state.stagedImgReplacements + (slotIdx to serialized) else state.stagedImgReplacements

        _uiState.update {
            it.copy(
                faceMorph = nextParams,
                editedFaceModel = deformed,
                currentFaceBinBytes = serialized,
                faceDiffRanges = diffs,
                stagedImgReplacements = nextStaged,
                hexTargetName = state.activeFaceFileName,
                hexOriginalBytes = base.rawDecompressedBytes,
                hexBytes = PesZlibCodec.unwrapIfCompressed(serialized).decompressedBytes,
                history = (listOf(historyEntry) + state.history).take(30),
                redoHistory = emptyList()
            )
        }
    }

    fun nudgeFaceVertex(vertexIndex: Int, dx: Float, dy: Float, dz: Float, du: Float = 0f, dv: Float = 0f) {
        val state = _uiState.value
        val base = state.baseFaceModel ?: return
        if (base.validationStatus != ValidationStatus.VERIFIED || vertexIndex !in 0 until base.vertexCount) return
        val prev = state.faceVertexDeltas[vertexIndex] ?: VertexDelta()
        val updatedDelta = VertexDelta(prev.dx + dx, prev.dy + dy, prev.dz + dz, prev.du + du, prev.dv + dv)
        val nextDeltas = state.faceVertexDeltas + (vertexIndex to updatedDelta)
        val historyEntry = EditHistoryEvent(
            id = System.nanoTime(),
            description = "Vertex #$vertexIndex Edit",
            target = "Face Mesh",
            faceParams = state.faceMorph,
            hairParams = state.hairMorph,
            faceVertexDeltas = state.faceVertexDeltas,
            hairVertexDeltas = state.hairVertexDeltas
        )
        val deformed = FaceHairMorphEngine.applyFaceMorph(base, state.faceMorph, nextDeltas)
        val serialized = Pes3dMeshCodec.serializeToBin(deformed)
        val orig = state.originalFaceBinBytes ?: serialized
        val diffs = PesBinaryUtils.computeDiffRanges(orig, serialized, "Direct Vertex #$vertexIndex")
        val slotIdx = state.activeFaceImgSlotIndex
        val nextStaged = if (slotIdx != null) state.stagedImgReplacements + (slotIdx to serialized) else state.stagedImgReplacements

        _uiState.update {
            it.copy(
                faceVertexDeltas = nextDeltas,
                editedFaceModel = deformed,
                currentFaceBinBytes = serialized,
                faceDiffRanges = diffs,
                stagedImgReplacements = nextStaged,
                history = (listOf(historyEntry) + state.history).take(30),
                redoHistory = emptyList()
            )
        }
    }

    fun selectFaceRegion(region: AnatomicalRegion) {
        val base = _uiState.value.baseFaceModel
        val firstMatch = base?.vertexRegions?.indexOfFirst { it == region.ordinal }?.takeIf { it >= 0 } ?: 0
        _uiState.update { it.copy(selectedFaceRegion = region, selectedFaceVertexIdx = firstMatch) }
    }

    fun selectFaceVertex(idx: Int) {
        _uiState.update { it.copy(selectedFaceVertexIdx = idx) }
    }

    fun applyHairPreset(preset: HairStylePreset) {
        updateHairMorph("Preset: ${preset.label}") {
            it.copy(
                preset = preset,
                hairlineHeight = preset.hairlineHeight,
                frontVolume = preset.frontVolume,
                topVolume = preset.topVolume,
                sideThickness = preset.sideThickness,
                backLength = preset.backLength,
                overallScale = preset.overallScale
            )
        }
    }

    fun updateHairMorph(label: String, updater: (HairMorphParams) -> HairMorphParams) {
        val state = _uiState.value
        val base = state.baseHairModel ?: return
        if (base.validationStatus != ValidationStatus.VERIFIED) {
            _uiState.update { it.copy(errorBanner = "Direct 3D->BIN editing is locked because format is ${base.validationStatus.label}.") }
            return
        }
        val nextParams = updater(state.hairMorph)
        val historyEntry = EditHistoryEvent(
            id = System.nanoTime(),
            description = label,
            target = "Hair",
            faceParams = state.faceMorph,
            hairParams = state.hairMorph,
            faceVertexDeltas = state.faceVertexDeltas,
            hairVertexDeltas = state.hairVertexDeltas
        )
        val deformed = FaceHairMorphEngine.applyHairMorph(base, nextParams, state.hairVertexDeltas)
        val serialized = Pes3dMeshCodec.serializeToBin(deformed)
        val orig = state.originalHairBinBytes ?: serialized
        val diffs = PesBinaryUtils.computeDiffRanges(orig, serialized, "Hair Vertex/Normal Update")
        val slotIdx = state.activeHairImgSlotIndex
        val nextStaged = if (slotIdx != null) state.stagedImgReplacements + (slotIdx to serialized) else state.stagedImgReplacements

        _uiState.update {
            it.copy(
                hairMorph = nextParams,
                editedHairModel = deformed,
                currentHairBinBytes = serialized,
                hairDiffRanges = diffs,
                stagedImgReplacements = nextStaged,
                hexTargetName = state.activeHairFileName,
                hexOriginalBytes = base.rawDecompressedBytes,
                hexBytes = PesZlibCodec.unwrapIfCompressed(serialized).decompressedBytes,
                history = (listOf(historyEntry) + state.history).take(30),
                redoHistory = emptyList()
            )
        }
    }

    fun nudgeHairVertex(vertexIndex: Int, dx: Float, dy: Float, dz: Float) {
        val state = _uiState.value
        val base = state.baseHairModel ?: return
        if (base.validationStatus != ValidationStatus.VERIFIED || vertexIndex !in 0 until base.vertexCount) return
        val prev = state.hairVertexDeltas[vertexIndex] ?: VertexDelta()
        val updatedDelta = VertexDelta(prev.dx + dx, prev.dy + dy, prev.dz + dz)
        val nextDeltas = state.hairVertexDeltas + (vertexIndex to updatedDelta)
        val deformed = FaceHairMorphEngine.applyHairMorph(base, state.hairMorph, nextDeltas)
        val serialized = Pes3dMeshCodec.serializeToBin(deformed)
        val orig = state.originalHairBinBytes ?: serialized
        val diffs = PesBinaryUtils.computeDiffRanges(orig, serialized, "Hair Vertex #$vertexIndex")
        val slotIdx = state.activeHairImgSlotIndex
        val nextStaged = if (slotIdx != null) state.stagedImgReplacements + (slotIdx to serialized) else state.stagedImgReplacements
        _uiState.update {
            it.copy(
                hairVertexDeltas = nextDeltas,
                editedHairModel = deformed,
                currentHairBinBytes = serialized,
                hairDiffRanges = diffs,
                stagedImgReplacements = nextStaged
            )
        }
    }

    fun selectHairVertex(idx: Int) {
        _uiState.update { it.copy(selectedHairVertexIdx = idx) }
    }

    fun undoEdit() {
        val state = _uiState.value
        val last = state.history.firstOrNull() ?: return
        val currentAsRedo = EditHistoryEvent(
            id = System.nanoTime(),
            description = last.description,
            target = last.target,
            faceParams = state.faceMorph,
            hairParams = state.hairMorph,
            faceVertexDeltas = state.faceVertexDeltas,
            hairVertexDeltas = state.hairVertexDeltas
        )
        restoreMorphState(last, state.history.drop(1), listOf(currentAsRedo) + state.redoHistory)
    }

    fun redoEdit() {
        val state = _uiState.value
        val next = state.redoHistory.firstOrNull() ?: return
        val currentAsUndo = EditHistoryEvent(
            id = System.nanoTime(),
            description = next.description,
            target = next.target,
            faceParams = state.faceMorph,
            hairParams = state.hairMorph,
            faceVertexDeltas = state.faceVertexDeltas,
            hairVertexDeltas = state.hairVertexDeltas
        )
        restoreMorphState(next, listOf(currentAsUndo) + state.history, state.redoHistory.drop(1))
    }

    private fun restoreMorphState(
        target: EditHistoryEvent,
        newHistory: List<EditHistoryEvent>,
        newRedo: List<EditHistoryEvent>
    ) {
        val state = _uiState.value
        val nextFace = state.baseFaceModel?.takeIf { it.validationStatus == ValidationStatus.VERIFIED }?.let {
            FaceHairMorphEngine.applyFaceMorph(it, target.faceParams, target.faceVertexDeltas)
        }
        val nextHair = state.baseHairModel?.takeIf { it.validationStatus == ValidationStatus.VERIFIED }?.let {
            FaceHairMorphEngine.applyHairMorph(it, target.hairParams, target.hairVertexDeltas)
        }
        val faceBin = nextFace?.let { Pes3dMeshCodec.serializeToBin(it) }
        val hairBin = nextHair?.let { Pes3dMeshCodec.serializeToBin(it) }
        _uiState.update {
            it.copy(
                faceMorph = target.faceParams,
                hairMorph = target.hairParams,
                faceVertexDeltas = target.faceVertexDeltas,
                hairVertexDeltas = target.hairVertexDeltas,
                editedFaceModel = nextFace ?: it.editedFaceModel,
                editedHairModel = nextHair ?: it.editedHairModel,
                currentFaceBinBytes = faceBin ?: it.currentFaceBinBytes,
                currentHairBinBytes = hairBin ?: it.currentHairBinBytes,
                history = newHistory,
                redoHistory = newRedo
            )
        }
    }

    fun setRenderMode(mode: ViewportRenderMode) {
        _uiState.update { it.copy(renderMode = mode) }
    }

    fun setBackgroundPreset(bg: StudioBackgroundPreset) {
        _uiState.update { it.copy(backgroundPreset = bg) }
    }

    fun resetCamera() {
        _uiState.update { it.copy(cameraResetNonce = it.cameraResetNonce + 1) }
    }

    // Texture Editor operations
    fun selectTextureSource(isHair: Boolean) {
        val state = _uiState.value
        val model = if (isHair) state.editedHairModel else state.editedFaceModel
        val tex = model?.textures?.firstOrNull() ?: return
        _uiState.update {
            it.copy(
                activeTextureTarget = if (isHair) "${state.activeHairFileName} (Hair)" else "${state.activeFaceFileName} (Face)",
                activeTexture = tex,
                originalTexture = tex.copy(argbPixels = tex.argbPixels.copyOf()),
                texBrightness = 0f,
                texContrast = 1f,
                texSaturation = 1f
            )
        }
    }

    fun updateTextureAdjustments(brightness: Float, contrast: Float, saturation: Float) {
        val orig = _uiState.value.originalTexture ?: return
        val adjusted = IntArray(orig.argbPixels.size)
        for (i in orig.argbPixels.indices) {
            val c = orig.argbPixels[i]
            val a = (c ushr 24) and 0xFF
            var r = ((c ushr 16) and 0xFF) / 255f
            var g = ((c ushr 8) and 0xFF) / 255f
            var b = (c and 0xFF) / 255f

            r = (r - 0.5f) * contrast + 0.5f + brightness
            g = (g - 0.5f) * contrast + 0.5f + brightness
            b = (b - 0.5f) * contrast + 0.5f + brightness

            val luma = 0.299f * r + 0.587f * g + 0.114f * b
            r = luma + (r - luma) * saturation
            g = luma + (g - luma) * saturation
            b = luma + (b - luma) * saturation

            val ri = (r * 255f).roundToInt().coerceIn(0, 255)
            val gi = (g * 255f).roundToInt().coerceIn(0, 255)
            val bi = (b * 255f).roundToInt().coerceIn(0, 255)
            adjusted[i] = (a shl 24) or (ri shl 16) or (gi shl 8) or bi
        }
        _uiState.update {
            it.copy(
                texBrightness = brightness,
                texContrast = contrast,
                texSaturation = saturation,
                activeTexture = orig.copy(argbPixels = adjusted)
            )
        }
    }

    fun paintTextureAt(normX: Float, normY: Float) {
        val state = _uiState.value
        val tex = state.activeTexture ?: return
        val cx = (normX * tex.width).toInt().coerceIn(0, tex.width - 1)
        val cy = (normY * tex.height).toInt().coerceIn(0, tex.height - 1)
        val r = state.brushRadiusPx
        val px = tex.argbPixels.copyOf()
        val color = state.brushColorArgb
        for (dy in -r..r) {
            val y = cy + dy
            if (y !in 0 until tex.height) continue
            for (dx in -r..r) {
                val x = cx + dx
                if (x !in 0 until tex.width) continue
                if (dx * dx + dy * dy <= r * r) {
                    px[y * tex.width + x] = color
                }
            }
        }
        _uiState.update { it.copy(activeTexture = tex.copy(argbPixels = px)) }
    }

    fun setBrushEnabled(enabled: Boolean) = _uiState.update { it.copy(brushEnabled = enabled) }
    fun setBrushColor(argb: Int) = _uiState.update { it.copy(brushColorArgb = argb) }
    fun setUvOverlay(show: Boolean) = _uiState.update { it.copy(showUvOverlay = show) }

    fun replaceTextureFromUri(uri: Uri) {
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Failed to read image")
                }
                val decoded = workspace.decodeImageWithBitmapFallback(bytes) ?: error("Unsupported image format")
                val target = _uiState.value.activeTexture
                val resized = if (target != null && (decoded.width != target.width || decoded.height != target.height)) {
                    scaleTextureNearest(decoded, target.width, target.height, target.sourceFormat, target.mipMapCount, target.embeddedOffset)
                } else {
                    decoded.copy(
                        sourceFormat = target?.sourceFormat ?: decoded.sourceFormat,
                        mipMapCount = target?.mipMapCount ?: 1,
                        embeddedOffset = target?.embeddedOffset ?: 0L
                    )
                }
                _uiState.update {
                    it.copy(
                        activeTexture = resized,
                        originalTexture = resized.copy(argbPixels = resized.argbPixels.copyOf()),
                        statusBanner = "Replaced texture (${resized.width}x${resized.height}). Click 'Commit Texture to BIN' to write binary DDS."
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorBanner = "Texture replacement failed: ${e.message}") }
            }
        }
    }

    fun commitTextureToActiveBin() {
        val state = _uiState.value
        val tex = state.activeTexture ?: return
        val isHair = state.activeTextureTarget.contains("Hair", ignoreCase = true)
        val model = if (isHair) state.editedHairModel else state.editedFaceModel
        val targetFmt = when (tex.sourceFormat) {
            TextureFormatKind.DDS_DXT1, TextureFormatKind.DDS_DXT3, TextureFormatKind.DDS_DXT5,
            TextureFormatKind.DDS_RGBA8888, TextureFormatKind.DDS_BGRA8888 -> tex.sourceFormat
            else -> TextureFormatKind.DDS_DXT5
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusBanner = "Encoding ${targetFmt.label} with mipmaps...") }
            try {
                val ddsBytes = withContext(Dispatchers.Default) {
                    DdsAndImageCodec.encodeDds(tex.width, tex.height, tex.argbPixels, targetFmt, tex.mipMapCount)
                }
                if (model != null && model.validationStatus == ValidationStatus.VERIFIED) {
                    val updatedBin = Pes3dMeshCodec.serializeToBin(model, updatedTextureDds = ddsBytes)
                    val updatedTex = tex.copy(originalBytes = ddsBytes)
                    val updatedModel = model.copy(textures = listOf(updatedTex))
                    if (isHair) {
                        val orig = state.originalHairBinBytes ?: updatedBin
                        val slot = state.activeHairImgSlotIndex
                        _uiState.update {
                            it.copy(
                                isBusy = false,
                                editedHairModel = updatedModel,
                                currentHairBinBytes = updatedBin,
                                hairDiffRanges = PesBinaryUtils.computeDiffRanges(orig, updatedBin, "Hair DDS Texture Payload"),
                                stagedImgReplacements = if (slot != null) it.stagedImgReplacements + (slot to updatedBin) else it.stagedImgReplacements,
                                statusBanner = "Committed DDS texture (${ddsBytes.size} B) into Hair BIN!"
                            )
                        }
                    } else {
                        val orig = state.originalFaceBinBytes ?: updatedBin
                        val slot = state.activeFaceImgSlotIndex
                        _uiState.update {
                            it.copy(
                                isBusy = false,
                                editedFaceModel = updatedModel,
                                currentFaceBinBytes = updatedBin,
                                faceDiffRanges = PesBinaryUtils.computeDiffRanges(orig, updatedBin, "Face DDS Texture Payload"),
                                stagedImgReplacements = if (slot != null) it.stagedImgReplacements + (slot to updatedBin) else it.stagedImgReplacements,
                                statusBanner = "Committed DDS texture (${ddsBytes.size} B) into Face BIN!"
                            )
                        }
                    }
                } else {
                    _uiState.update {
                        it.copy(isBusy = false, statusBanner = "Encoded ${ddsBytes.size} B DDS texture ready for export.")
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorBanner = "DDS commit failed: ${e.message}") }
            }
        }
    }

    // HEX Editor controls
    fun setHexPage(page: Int) = _uiState.update { it.copy(hexOffsetPage = maxOf(0, page)) }
    fun setHexSearch(query: String) = _uiState.update { it.copy(hexSearchQuery = query) }
    fun selectHexOffset(offset: Int?) = _uiState.update { it.copy(hexSelectedOffset = offset) }

    fun patchHexByte(offset: Int, newByte: Byte) {
        val bytes = _uiState.value.hexBytes
        if (offset !in bytes.indices) return
        val copy = bytes.copyOf()
        copy[offset] = newByte
        _uiState.update {
            it.copy(
                hexBytes = copy,
                statusBanner = "Patched byte at 0x%06X -> %02X".format(offset, newByte.toInt() and 0xFF)
            )
        }
    }

    // EDIT.bin operations
    fun selectEditPlayer(recordIndex: Int) = _uiState.update { it.copy(selectedEditPlayerIndex = recordIndex) }

    fun saveEditPlayer(updated: EditPlayerRecord) {
        val doc = _uiState.value.editBinDoc ?: return
        if (doc.validationStatus != ValidationStatus.VERIFIED) {
            _uiState.update { it.copy(errorBanner = "Cannot modify unverified/encrypted EDIT.bin") }
            return
        }
        val nextDoc = EditBinParser.updatePlayer(doc, updated)
        val serialized = EditBinParser.serialize(nextDoc)
        _uiState.update {
            it.copy(
                editBinDoc = nextDoc,
                currentEditBinBytes = serialized,
                hexBytes = nextDoc.rawDecompressedBytes,
                statusBanner = "Updated player #${updated.playerId} (${updated.name}) in EDIT.bin."
            )
        }
    }

    // Project Snapshots & Rollback
    fun createSnapshot(label: String) {
        val s = _uiState.value
        val snap = workspace.saveProjectSnapshot(label, s.currentFaceBinBytes, s.currentHairBinBytes, s.currentEditBinBytes)
        _uiState.update {
            it.copy(
                snapshots = listOf(snap) + it.snapshots,
                statusBanner = "Saved project snapshot '${snap.label}'."
            )
        }
    }

    fun rollbackToSnapshot(snap: ProjectSnapshot) {
        snap.faceBinSnapshot?.let { loadFaceBytes(_uiState.value.activeFaceFileName, it, _uiState.value.activeFaceImgSlotIndex, navigate = false) }
        snap.hairBinSnapshot?.let { loadHairBytes(_uiState.value.activeHairFileName, it, _uiState.value.activeHairImgSlotIndex, navigate = false) }
        snap.editBinSnapshot?.let { loadEditBytes(_uiState.value.activeEditFileName, it, navigate = false) }
        _uiState.update { it.copy(statusBanner = "Rolled back binary workspace to '${snap.label}'.") }
    }

    // IMG Rebuild & Safe Save Validation
    fun rebuildImgAndValidate() {
        val state = _uiState.value
        val srcEntry = state.activeImgEntry ?: run {
            _uiState.update { it.copy(errorBanner = "No IMG archive is active to rebuild.") }
            return
        }
        val archive = state.afsArchive ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, progress = 0f, statusBanner = "Rebuilding AFS\\0 archive with sector alignment...") }
            try {
                val outFile = File(workspace.getExportDir(), "rebuilt_${srcEntry.name}")
                val report = withContext(Dispatchers.IO) {
                    AfsImgParser.rebuildStreaming(
                        sourceFile = srcEntry.file,
                        archive = archive,
                        replacements = state.stagedImgReplacements,
                        outputFile = outFile
                    ) { p ->
                        _uiState.update { it.copy(progress = p) }
                    }
                }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        progress = 1f,
                        rebuiltImgFile = outFile,
                        lastValidationReport = report,
                        statusBanner = if (report.isAllValid) "IMG rebuilt & structurally verified (${PesBinaryUtils.formatBytes(report.afterSize)})." else "IMG rebuild completed with warnings."
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorBanner = "IMG rebuild failed: ${e.message}") }
            }
        }
    }

    fun validateActiveFaceOrHairBin(isHair: Boolean): ValidationReport? {
        val state = _uiState.value
        val orig = if (isHair) state.originalHairBinBytes else state.originalFaceBinBytes
        val cur = if (isHair) state.currentHairBinBytes else state.currentFaceBinBytes
        if (orig == null || cur == null) return null
        val reparsed = Pes3dMeshCodec.parse(cur)
        val report = ValidationReport(
            headerValid = reparsed.validationStatus == ValidationStatus.VERIFIED,
            sizeValid = cur.isNotEmpty(),
            offsetsValid = reparsed.vertexBufferOffset >= 0 && reparsed.indexBufferOffset > reparsed.vertexBufferOffset,
            indexValid = reparsed.indices.isNotEmpty(),
            structureValid = reparsed.validationStatus == ValidationStatus.VERIFIED,
            messages = reparsed.notes,
            beforeSize = orig.size.toLong(),
            afterSize = cur.size.toLong(),
            beforeSha256 = PesBinaryUtils.sha256Hex(orig),
            afterSha256 = PesBinaryUtils.sha256Hex(cur),
            changedRanges = PesBinaryUtils.computeDiffRanges(orig, cur, if (isHair) "Hair BIN Diff" else "Face BIN Diff")
        )
        _uiState.update { it.copy(lastValidationReport = report) }
        return report
    }

    fun exportBytesToSafUri(uri: Uri, bytes: ByteArray, label: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                    } ?: error("Cannot open destination URI")
                }
                _uiState.update { it.copy(statusBanner = "Safely exported $label (${PesBinaryUtils.formatBytes(bytes.size.toLong())}).") }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorBanner = "Export failed: ${e.message}") }
            }
        }
    }

    fun exportFileToSafUri(uri: Uri, sourceFile: File, label: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusBanner = "Streaming export $label...") }
            try {
                withContext(Dispatchers.IO) {
                    val buf = ByteArray(65536)
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        sourceFile.inputStream().use { ins ->
                            var r: Int
                            while (ins.read(buf).also { r = it } > 0) out.write(buf, 0, r)
                        }
                    } ?: error("Cannot open destination URI")
                }
                _uiState.update { it.copy(isBusy = false, statusBanner = "Safely exported $label (${PesBinaryUtils.formatBytes(sourceFile.length())}).") }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorBanner = "Export failed: ${e.message}") }
            }
        }
    }

    fun encodeActiveTextureForExport(format: TextureFormatKind): ByteArray? {
        val tex = _uiState.value.activeTexture ?: return null
        return when (format) {
            TextureFormatKind.PNG -> workspace.encodeTextureToPng(tex)
            TextureFormatKind.BMP -> DdsAndImageCodec.encodeBmp(tex.width, tex.height, tex.argbPixels)
            TextureFormatKind.TGA -> DdsAndImageCodec.encodeTga(tex.width, tex.height, tex.argbPixels)
            else -> DdsAndImageCodec.encodeDds(tex.width, tex.height, tex.argbPixels, format, tex.mipMapCount)
        }
    }

    fun updateSettings(updater: (StudioSettings) -> StudioSettings) {
        _uiState.update { s ->
            val next = updater(s.settings)
            s.copy(settings = next, backgroundPreset = next.defaultBackground)
        }
    }

    fun registerCustomPlugin(name: String, magicHex: String, offset: Int, desc: String) {
        val plugin = ParserPluginDescriptor(
            id = "custom_${System.currentTimeMillis()}",
            name = name.ifBlank { "Custom PES Format" },
            magicHex = magicHex.uppercase(),
            magicOffset = offset,
            description = desc,
            builtIn = false
        )
        PesSignatureDetector.registerCustomPlugin(plugin)
        _uiState.update {
            it.copy(
                plugins = PesSignatureDetector.allPlugins(),
                statusBanner = "Registered parser plugin '${plugin.name}'."
            )
        }
    }

    private fun scaleTextureNearest(
        src: DecodedTexture,
        dstW: Int,
        dstH: Int,
        fmt: TextureFormatKind,
        mips: Int,
        embeddedOffset: Long
    ): DecodedTexture {
        val out = IntArray(dstW * dstH)
        for (y in 0 until dstH) {
            val sy = (y * src.height / dstH).coerceIn(0, src.height - 1)
            for (x in 0 until dstW) {
                val sx = (x * src.width / dstW).coerceIn(0, src.width - 1)
                out[y * dstW + x] = src.argbPixels[sy * src.width + sx]
            }
        }
        return DecodedTexture(dstW, dstH, out, fmt, mips, "", ByteArray(0), embeddedOffset)
    }
}
