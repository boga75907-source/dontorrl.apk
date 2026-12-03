package com.example.pes.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.pes.binary.AnatomicalRegion
import com.example.pes.binary.ValidationStatus
import com.example.pes.studio3d.*
import com.example.pes.ui.StudioUiState
import com.example.pes.ui.StudioViewModel
import com.example.pes.ui.components.BinaryDiffSummaryCard
import com.example.pes.ui.components.StudioPanelCard
import com.example.pes.ui.components.StudioSliderControl
import com.example.pes.ui.components.StudioStatusBadge
import com.example.ui.theme.*

@Composable
fun Live3dStudioScreen(
    isHairMode: Boolean,
    state: StudioUiState,
    viewModel: StudioViewModel,
    onLoadCalibration: () -> Unit,
    onOpenHex: () -> Unit,
    onOpenTexture: () -> Unit
) {
    var leftPanelOpen by remember { mutableStateOf(true) }
    var rightPanelOpen by remember { mutableStateOf(true) }
    var bottomPanelOpen by remember { mutableStateOf(false) }
    var compactTab by remember { mutableIntStateOf(0) } // 0: Sculpt, 1: Parts/Vertex, 2: Direct BIN, 3: History

    val faceModel = state.editedFaceModel
    val hairModel = state.editedHairModel
    val activeModel = if (isHairMode) hairModel else faceModel

    val facePayload = faceModel?.takeIf {
        (!isHairMode || state.settings.showHeadWithHair) && it.vertexCount > 0
    }?.let { m ->
        StudioMeshRenderPayload(
            model = m,
            texture = m.textures.firstOrNull(),
            tintR = state.faceMorph.skinToneR,
            tintG = state.faceMorph.skinToneG,
            tintB = state.faceMorph.skinToneB
        )
    }

    val hairPayload = hairModel?.takeIf {
        (isHairMode || state.hairMorph.preset != HairStylePreset.ORIGINAL || it.vertexCount > 0) && it.vertexCount > 0
    }?.let { m ->
        StudioMeshRenderPayload(
            model = m,
            texture = m.textures.firstOrNull(),
            tintR = state.hairMorph.hairTintR,
            tintG = state.hairMorph.hairTintG,
            tintB = state.hairMorph.hairTintB
        )
    }

    val beforePayload = (if (isHairMode) state.baseHairModel else state.baseFaceModel)?.takeIf { it.vertexCount > 0 }?.let { m ->
        StudioMeshRenderPayload(model = m, texture = m.textures.firstOrNull())
    }

    if (activeModel == null || activeModel.vertexCount == 0) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            StudioPanelCard(modifier = Modifier.widthIn(max = 520.dp)) {
                Text(
                    if (isHairMode) "Hair Studio — No 3D Hair BIN Loaded" else "Face Studio — No 3D Face BIN Loaded",
                    style = MaterialTheme.typography.headlineSmall,
                    color = StudioTextPrimary
                )
                Text(
                    if (activeModel?.validationStatus == ValidationStatus.UNKNOWN_FORMAT)
                        "UNKNOWN FORMAT: This binary's 3D vertex schema is unrecognized. Automatic 3D->BIN mutation is disabled to protect original game bytes. Use HEX Editor or Texture Editor."
                    else
                        "Extract a face/hair .bin from IMG Explorer, import a .bin file, or load the Calibration Test Pack to begin live 3D sculpting.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = StudioTextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onLoadCalibration, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Load Calibration Pack")
                    }
                    if (activeModel != null) {
                        OutlinedButton(onClick = onOpenHex, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Inspect in HEX")
                        }
                    }
                }
            }
        }
        return
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideStudio = maxWidth >= 840.dp

        if (isWideStudio) {
            // Professional 4-zone PC/Tablet Studio Layout (Left Parts, Center 3D, Right Inspector, Bottom History)
            Column(modifier = Modifier.fillMaxSize()) {
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (leftPanelOpen) {
                        Surface(
                            modifier = Modifier.width(240.dp).fillMaxHeight(),
                            color = StudioPanel.copy(alpha = 0.95f),
                            tonalElevation = 2.dp
                        ) {
                            PartsAndVertexPanel(
                                isHairMode = isHairMode,
                                state = state,
                                viewModel = viewModel,
                                modifier = Modifier.fillMaxSize().padding(12.dp)
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        Studio3dViewport(
                            facePayload = facePayload,
                            hairPayload = hairPayload,
                            beforeOverlayPayload = beforePayload,
                            renderMode = state.renderMode,
                            backgroundPreset = state.backgroundPreset,
                            lightIntensity = state.settings.lightIntensity,
                            cameraResetNonce = state.cameraResetNonce,
                            modifier = Modifier.fillMaxSize()
                        )
                        ViewportFloatingToolbar(
                            isHairMode = isHairMode,
                            state = state,
                            viewModel = viewModel,
                            leftOpen = leftPanelOpen,
                            rightOpen = rightPanelOpen,
                            bottomOpen = bottomPanelOpen,
                            onToggleLeft = { leftPanelOpen = !leftPanelOpen },
                            onToggleRight = { rightPanelOpen = !rightPanelOpen },
                            onToggleBottom = { bottomPanelOpen = !bottomPanelOpen },
                            modifier = Modifier.align(Alignment.TopCenter).padding(10.dp)
                        )
                    }

                    if (rightPanelOpen) {
                        Surface(
                            modifier = Modifier.width(300.dp).fillMaxHeight(),
                            color = StudioPanel.copy(alpha = 0.95f),
                            tonalElevation = 2.dp
                        ) {
                            SculptAndDirectBinPanel(
                                isHairMode = isHairMode,
                                state = state,
                                viewModel = viewModel,
                                onOpenTexture = onOpenTexture,
                                modifier = Modifier.fillMaxSize().padding(12.dp)
                            )
                        }
                    }
                }

                if (bottomPanelOpen) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().height(128.dp),
                        color = StudioBgSurface,
                        tonalElevation = 3.dp
                    ) {
                        TimelineHistoryStrip(
                            state = state,
                            onUndo = viewModel::undoEdit,
                            onRedo = viewModel::redoEdit,
                            onSnapshot = { viewModel.createSnapshot(if (isHairMode) "Hair Checkpoint" else "Face Checkpoint") }
                        )
                    }
                }
            }
        } else {
            // Responsive Mobile Android Layout: Upper Live 3D Viewport + Lower Tabbed Studio Deck
            Column(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.weight(0.46f).fillMaxWidth()) {
                    Studio3dViewport(
                        facePayload = facePayload,
                        hairPayload = hairPayload,
                        beforeOverlayPayload = beforePayload,
                        renderMode = state.renderMode,
                        backgroundPreset = state.backgroundPreset,
                        lightIntensity = state.settings.lightIntensity,
                        cameraResetNonce = state.cameraResetNonce,
                        modifier = Modifier.fillMaxSize()
                    )
                    ViewportCompactOverlay(
                        state = state,
                        viewModel = viewModel,
                        modifier = Modifier.align(Alignment.TopCenter).padding(8.dp)
                    )
                }

                Surface(
                    modifier = Modifier.weight(0.54f).fillMaxWidth(),
                    color = StudioBgSurface
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        ScrollableTabRow(
                            selectedTabIndex = compactTab,
                            containerColor = StudioPanel,
                            contentColor = ElectricBlueBright,
                            edgePadding = 8.dp
                        ) {
                            listOf("Sculpt", "Parts & Vertex", "Direct BIN", "History").forEachIndexed { idx, title ->
                                Tab(
                                    selected = compactTab == idx,
                                    onClick = { compactTab = idx },
                                    text = { Text(title, maxLines = 1) }
                                )
                            }
                        }

                        Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(12.dp)) {
                            when (compactTab) {
                                0 -> SculptAndDirectBinPanel(
                                    isHairMode = isHairMode,
                                    state = state,
                                    viewModel = viewModel,
                                    onOpenTexture = onOpenTexture,
                                    includeDiffCard = false,
                                    modifier = Modifier.fillMaxSize()
                                )
                                1 -> PartsAndVertexPanel(
                                    isHairMode = isHairMode,
                                    state = state,
                                    viewModel = viewModel,
                                    modifier = Modifier.fillMaxSize()
                                )
                                2 -> DirectBinInspectorPanel(
                                    isHairMode = isHairMode,
                                    state = state,
                                    onOpenHex = onOpenHex,
                                    onCommitToImg = { viewModel.rebuildImgAndValidate() },
                                    modifier = Modifier.fillMaxSize()
                                )
                                else -> TimelineHistoryStrip(
                                    state = state,
                                    onUndo = viewModel::undoEdit,
                                    onRedo = viewModel::redoEdit,
                                    onSnapshot = { viewModel.createSnapshot(if (isHairMode) "Hair Checkpoint" else "Face Checkpoint") }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewportFloatingToolbar(
    isHairMode: Boolean,
    state: StudioUiState,
    viewModel: StudioViewModel,
    leftOpen: Boolean,
    rightOpen: Boolean,
    bottomOpen: Boolean,
    onToggleLeft: () -> Unit,
    onToggleRight: () -> Unit,
    onToggleBottom: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = StudioBgDeep.copy(alpha = 0.82f),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(selected = leftOpen, onClick = onToggleLeft, label = { Text("Parts") })
            ViewportRenderMode.entries.forEach { mode ->
                FilterChip(
                    selected = state.renderMode == mode,
                    onClick = { viewModel.setRenderMode(mode) },
                    label = { Text(mode.label) }
                )
            }
            if (isHairMode) {
                FilterChip(
                    selected = state.settings.showHeadWithHair,
                    onClick = { viewModel.updateSettings { it.copy(showHeadWithHair = !it.showHeadWithHair) } },
                    label = { Text("Show Head") }
                )
            }
            IconButton(onClick = viewModel::resetCamera) {
                Icon(Icons.Filled.CenterFocusStrong, contentDescription = "Reset Camera", tint = CyanAccent)
            }
            IconButton(onClick = viewModel::undoEdit, enabled = state.history.isNotEmpty()) {
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
            }
            IconButton(onClick = viewModel::redoEdit, enabled = state.redoHistory.isNotEmpty()) {
                Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo")
            }
            FilterChip(selected = bottomOpen, onClick = onToggleBottom, label = { Text("Timeline") })
            FilterChip(selected = rightOpen, onClick = onToggleRight, label = { Text("Inspector") })
        }
    }
}

@Composable
private fun ViewportCompactOverlay(
    state: StudioUiState,
    viewModel: StudioViewModel,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ViewportRenderMode.entries.forEach { mode ->
            FilterChip(
                selected = state.renderMode == mode,
                onClick = { viewModel.setRenderMode(mode) },
                label = { Text(mode.label) },
                colors = FilterChipDefaults.filterChipColors(containerColor = StudioBgDeep.copy(alpha = 0.85f))
            )
        }
        FilledTonalIconButton(onClick = viewModel::resetCamera) {
            Icon(Icons.Filled.CenterFocusStrong, contentDescription = "Reset Camera", tint = CyanAccent)
        }
        FilledTonalIconButton(onClick = viewModel::undoEdit, enabled = state.history.isNotEmpty()) {
            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo")
        }
    }
}

@Composable
private fun PartsAndVertexPanel(
    isHairMode: Boolean,
    state: StudioUiState,
    viewModel: StudioViewModel,
    modifier: Modifier = Modifier
) {
    val regions = if (isHairMode) {
        listOf(AnatomicalRegion.HAIR_CROWN, AnatomicalRegion.HAIR_FRONT, AnatomicalRegion.HAIR_SIDES, AnatomicalRegion.HAIR_BACK)
    } else {
        listOf(
            AnatomicalRegion.HEAD_BASE, AnatomicalRegion.FOREHEAD, AnatomicalRegion.EYEBROWS,
            AnatomicalRegion.EYES, AnatomicalRegion.NOSE, AnatomicalRegion.CHEEKS,
            AnatomicalRegion.JAW_CHIN, AnatomicalRegion.LIPS, AnatomicalRegion.EARS
        )
    }
    val model = if (isHairMode) state.editedHairModel else state.editedFaceModel
    val selectedIdx = if (isHairMode) state.selectedHairVertexIdx else state.selectedFaceVertexIdx

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (isHairMode) {
            Text("HAIR PRESETS", style = MaterialTheme.typography.labelMedium, color = CyanAccent)
            HairStylePreset.entries.forEach { preset ->
                val selected = state.hairMorph.preset == preset
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.applyHairPreset(preset) }
                        .testTag("hair_preset_${preset.name}"),
                    color = if (selected) ElectricBlueContainer else StudioBgDeep,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        preset.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) ElectricBlueBright else StudioTextPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                    )
                }
            }
        } else {
            Text("ANATOMICAL PARTS", style = MaterialTheme.typography.labelMedium, color = CyanAccent)
            regions.forEach { reg ->
                val selected = state.selectedFaceRegion == reg
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.selectFaceRegion(reg) },
                    color = if (selected) ElectricBlueContainer else StudioBgDeep,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        reg.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) ElectricBlueBright else StudioTextPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                    )
                }
            }
        }

        HorizontalDivider(color = StudioBorder)
        Text("DIRECT VERTEX & UV NUDGE", style = MaterialTheme.typography.labelMedium, color = CyanAccent)
        if (model != null && model.vertexCount > 0) {
            val clampedIdx = selectedIdx.coerceIn(0, model.vertexCount - 1)
            val vx = model.vertices[clampedIdx * 3]
            val vy = model.vertices[clampedIdx * 3 + 1]
            val vz = model.vertices[clampedIdx * 3 + 2]
            val u = model.uvs[clampedIdx * 2]
            val v = model.uvs[clampedIdx * 2 + 1]

            Text(
                "Vertex #$clampedIdx / ${model.vertexCount - 1}",
                style = MaterialTheme.typography.labelSmall,
                color = StudioTextPrimary
            )
            Text(
                "XYZ(%.3f, %.3f, %.3f) UV(%.2f, %.2f)".format(vx, vy, vz, u, v),
                style = MaterialTheme.typography.labelSmall,
                color = CyanAccent
            )
            Slider(
                value = clampedIdx.toFloat(),
                onValueChange = { idx ->
                    if (isHairMode) viewModel.selectHairVertex(idx.toInt()) else viewModel.selectFaceVertex(idx.toInt())
                },
                valueRange = 0f..(model.vertexCount - 1).toFloat()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = { if (isHairMode) viewModel.nudgeHairVertex(clampedIdx, -0.03f, 0f, 0f) else viewModel.nudgeFaceVertex(clampedIdx, -0.03f, 0f, 0f) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) { Text("-X") }
                OutlinedButton(
                    onClick = { if (isHairMode) viewModel.nudgeHairVertex(clampedIdx, 0.03f, 0f, 0f) else viewModel.nudgeFaceVertex(clampedIdx, 0.03f, 0f, 0f) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) { Text("+X") }
                OutlinedButton(
                    onClick = { if (isHairMode) viewModel.nudgeHairVertex(clampedIdx, 0f, 0.03f, 0f) else viewModel.nudgeFaceVertex(clampedIdx, 0f, 0.03f, 0f) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) { Text("+Y") }
                OutlinedButton(
                    onClick = { if (isHairMode) viewModel.nudgeHairVertex(clampedIdx, 0f, 0f, 0.03f) else viewModel.nudgeFaceVertex(clampedIdx, 0f, 0f, 0.03f) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) { Text("+Z") }
            }
        }
    }
}

@Composable
private fun SculptAndDirectBinPanel(
    isHairMode: Boolean,
    state: StudioUiState,
    viewModel: StudioViewModel,
    onOpenTexture: () -> Unit,
    includeDiffCard: Boolean = true,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (isHairMode) {
            val h = state.hairMorph
            Text("HAIR SCULPTING", style = MaterialTheme.typography.labelMedium, color = CyanAccent)
            StudioSliderControl("Hairline Height", h.hairlineHeight, -0.4f..0.4f, { v -> viewModel.updateHairMorph("Hairline") { it.copy(hairlineHeight = v) } })
            StudioSliderControl("Front Volume", h.frontVolume, -0.4f..0.5f, { v -> viewModel.updateHairMorph("Front Hair") { it.copy(frontVolume = v) } })
            StudioSliderControl("Top / Crown Volume", h.topVolume, -0.4f..0.6f, { v -> viewModel.updateHairMorph("Top Hair") { it.copy(topVolume = v) } })
            StudioSliderControl("Side Thickness", h.sideThickness, -0.4f..0.5f, { v -> viewModel.updateHairMorph("Side Hair") { it.copy(sideThickness = v) } })
            StudioSliderControl("Back Length", h.backLength, -0.3f..0.6f, { v -> viewModel.updateHairMorph("Back Hair") { it.copy(backLength = v) } })
            StudioSliderControl("Hair Scale", h.overallScale, 0.85f..1.25f, { v -> viewModel.updateHairMorph("Hair Scale") { it.copy(overallScale = v) } })
            StudioSliderControl("Position Y", h.offsetY, -0.25f..0.25f, { v -> viewModel.updateHairMorph("Hair Y") { it.copy(offsetY = v) } })
            StudioSliderControl("Hair Tint Red", h.hairTintR, 0.2f..1.5f, { v -> viewModel.updateHairMorph("Hair Tint R") { it.copy(hairTintR = v) } })
            StudioSliderControl("Hair Tint Green", h.hairTintG, 0.2f..1.5f, { v -> viewModel.updateHairMorph("Hair Tint G") { it.copy(hairTintG = v) } })
            StudioSliderControl("Hair Tint Blue", h.hairTintB, 0.2f..1.5f, { v -> viewModel.updateHairMorph("Hair Tint B") { it.copy(hairTintB = v) } })
        } else {
            val f = state.faceMorph
            Text("FACE & HEAD SCULPTING", style = MaterialTheme.typography.labelMedium, color = CyanAccent)
            StudioSliderControl("Head Width", f.headWidth, -0.6f..0.6f, { v -> viewModel.updateFaceMorph("Head Width") { it.copy(headWidth = v) } })
            StudioSliderControl("Head Height", f.headHeight, -0.6f..0.6f, { v -> viewModel.updateFaceMorph("Head Height") { it.copy(headHeight = v) } })
            StudioSliderControl("Forehead Height", f.foreheadHeight, -0.6f..0.6f, { v -> viewModel.updateFaceMorph("Forehead") { it.copy(foreheadHeight = v) } })
            StudioSliderControl("Eyebrow Arch", f.eyebrowArch, -0.6f..0.6f, { v -> viewModel.updateFaceMorph("Eyebrows") { it.copy(eyebrowArch = v) } })
            StudioSliderControl("Eye Size", f.eyeSize, -0.6f..0.6f, { v -> viewModel.updateFaceMorph("Eye Size") { it.copy(eyeSize = v) } })
            StudioSliderControl("Eye Spacing", f.eyeSpacing, -0.6f..0.6f, { v -> viewModel.updateFaceMorph("Eye Spacing") { it.copy(eyeSpacing = v) } })
            StudioSliderControl("Nose Bridge", f.noseBridge, -0.6f..0.6f, { v -> viewModel.updateFaceMorph("Nose Bridge") { it.copy(noseBridge = v) } })
            StudioSliderControl("Nose Width", f.noseWidth, -0.6f..0.6f, { v -> viewModel.updateFaceMorph("Nose Width") { it.copy(noseWidth = v) } })
            StudioSliderControl("Nose Length", f.noseLength, -0.6f..0.6f, { v -> viewModel.updateFaceMorph("Nose Length") { it.copy(noseLength = v) } })
            StudioSliderControl("Cheek Fullness", f.cheekFullness, -0.6f..0.6f, { v -> viewModel.updateFaceMorph("Cheeks") { it.copy(cheekFullness = v) } })
            StudioSliderControl("Jaw Width", f.jawWidth, -0.6f..0.6f, { v -> viewModel.updateFaceMorph("Jaw Width") { it.copy(jawWidth = v) } })
            StudioSliderControl("Chin Length", f.chinLength, -0.6f..0.6f, { v -> viewModel.updateFaceMorph("Chin Length") { it.copy(chinLength = v) } })
            StudioSliderControl("Mouth Width", f.mouthWidth, -0.6f..0.6f, { v -> viewModel.updateFaceMorph("Mouth Width") { it.copy(mouthWidth = v) } })
            StudioSliderControl("Lip Thickness", f.lipThickness, -0.6f..0.6f, { v -> viewModel.updateFaceMorph("Lips") { it.copy(lipThickness = v) } })
            StudioSliderControl("Ear Size", f.earSize, -0.6f..0.6f, { v -> viewModel.updateFaceMorph("Ears") { it.copy(earSize = v) } })
            StudioSliderControl("Skin Warmth (R)", f.skinToneR, 0.6f..1.3f, { v -> viewModel.updateFaceMorph("Skin R") { it.copy(skinToneR = v) } })
            StudioSliderControl("Skin Tone (G)", f.skinToneG, 0.6f..1.3f, { v -> viewModel.updateFaceMorph("Skin G") { it.copy(skinToneG = v) } })
            StudioSliderControl("Skin Tone (B)", f.skinToneB, 0.6f..1.3f, { v -> viewModel.updateFaceMorph("Skin B") { it.copy(skinToneB = v) } })
        }

        OutlinedButton(
            onClick = {
                viewModel.selectTextureSource(isHairMode)
                onOpenTexture()
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) {
            Icon(Icons.Filled.Brush, contentDescription = "Edit Texture")
            Spacer(Modifier.width(8.dp))
            Text("Edit Embedded DDS Texture")
        }

        if (includeDiffCard) {
            val origLen = (if (isHairMode) state.originalHairBinBytes?.size else state.originalFaceBinBytes?.size)?.toLong() ?: 0L
            val curLen = (if (isHairMode) state.currentHairBinBytes?.size else state.currentFaceBinBytes?.size)?.toLong() ?: 0L
            val diffs = if (isHairMode) state.hairDiffRanges else state.faceDiffRanges
            val status = (if (isHairMode) state.editedHairModel?.validationStatus else state.editedFaceModel?.validationStatus) ?: ValidationStatus.UNKNOWN_FORMAT
            BinaryDiffSummaryCard(
                fileName = if (isHairMode) state.activeHairFileName else state.activeFaceFileName,
                status = status,
                beforeSize = origLen,
                afterSize = curLen,
                diffs = diffs
            )
        }
    }
}

@Composable
private fun DirectBinInspectorPanel(
    isHairMode: Boolean,
    state: StudioUiState,
    onOpenHex: () -> Unit,
    onCommitToImg: () -> Unit,
    modifier: Modifier = Modifier
) {
    val model = if (isHairMode) state.editedHairModel else state.editedFaceModel
    val origLen = (if (isHairMode) state.originalHairBinBytes?.size else state.originalFaceBinBytes?.size)?.toLong() ?: 0L
    val curLen = (if (isHairMode) state.currentHairBinBytes?.size else state.currentFaceBinBytes?.size)?.toLong() ?: 0L
    val diffs = if (isHairMode) state.hairDiffRanges else state.faceDiffRanges

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        BinaryDiffSummaryCard(
            fileName = if (isHairMode) state.activeHairFileName else state.activeFaceFileName,
            status = model?.validationStatus ?: ValidationStatus.UNKNOWN_FORMAT,
            beforeSize = origLen,
            afterSize = curLen,
            diffs = diffs
        )
        if (model != null) {
            StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
                Text("BINARY STRUCTURE MAP", style = MaterialTheme.typography.labelMedium, color = CyanAccent)
                model.regions.forEach { reg ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(reg.name, style = MaterialTheme.typography.bodySmall, color = StudioTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text("0x%05X (%d B)".format(reg.startOffset, reg.length), style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onOpenHex, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text("View in HEX")
            }
            Button(
                onClick = onCommitToImg,
                enabled = state.activeImgEntry != null,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
            ) {
                Text("Rebuild IMG")
            }
        }
    }
}

@Composable
private fun TimelineHistoryStrip(
    state: StudioUiState,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onSnapshot: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("EDIT HISTORY TIMELINE (${state.history.size})", style = MaterialTheme.typography.labelMedium, color = CyanAccent)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onUndo, enabled = state.history.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Undo")
                }
                OutlinedButton(onClick = onRedo, enabled = state.redoHistory.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Redo")
                }
                Button(onClick = onSnapshot, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Save Snapshot")
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (state.history.isEmpty()) {
                Text("No edits recorded yet.", style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
            } else {
                state.history.forEach { ev ->
                    Surface(
                        color = StudioPanelElevated,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text(ev.description, style = MaterialTheme.typography.labelMedium, color = StudioTextPrimary)
                            Text(ev.target, style = MaterialTheme.typography.labelSmall, color = ElectricBlueBright)
                        }
                    }
                }
            }
        }
    }
}
