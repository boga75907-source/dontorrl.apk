package com.example.pes.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.pes.binary.BinaryRegion
import com.example.pes.binary.PesBinaryUtils
import com.example.pes.binary.TextureFormatKind
import com.example.pes.ui.StudioUiState
import com.example.pes.ui.StudioViewModel
import com.example.pes.ui.components.StudioPanelCard
import com.example.pes.ui.components.StudioSectionHeader
import com.example.pes.ui.components.StudioSliderControl
import com.example.ui.theme.*

@Composable
fun TextureEditorScreen(
    state: StudioUiState,
    viewModel: StudioViewModel,
    onPickReplacementImage: () -> Unit,
    onExportTexture: (TextureFormatKind) -> Unit
) {
    val tex = state.activeTexture
    val activeMesh = if (state.activeTextureTarget.contains("Hair", ignoreCase = true)) {
        state.editedHairModel
    } else {
        state.editedFaceModel
    }

    val previewBitmap = remember(tex) {
        tex?.let {
            Bitmap.createBitmap(it.argbPixels, it.width, it.height, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StudioSectionHeader(
            title = "Texture Editor (DDS / PNG / BMP / TGA)",
            subtitle = state.activeTextureTarget
        )

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { viewModel.selectTextureSource(isHair = false) },
                enabled = state.editedFaceModel?.textures?.isNotEmpty() == true,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Face DDS") }
            OutlinedButton(
                onClick = { viewModel.selectTextureSource(isHair = true) },
                enabled = state.editedHairModel?.textures?.isNotEmpty() == true,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Hair DDS") }
            Button(
                onClick = onPickReplacementImage,
                modifier = Modifier.heightIn(min = 48.dp).testTag("replace_texture_photo_picker")
            ) {
                Icon(Icons.Filled.PhotoLibrary, contentDescription = "Pick replacement image")
                Spacer(Modifier.width(6.dp))
                Text("Replace (Photo Picker)")
            }
        }

        if (tex == null || previewBitmap == null) {
            StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
                Text("No texture loaded", style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
                Text(
                    "Open a DDS/PNG/BMP/TGA file or load a Face/Hair BIN containing an embedded DDS texture.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioTextSecondary
                )
            }
            return@Column
        }

        StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${tex.width} x ${tex.height} • ${tex.sourceFormat.label} • Mips: ${tex.mipMapCount}",
                    style = MaterialTheme.typography.labelMedium,
                    color = CyanAccent
                )
                FilterChip(
                    selected = state.showUvOverlay,
                    onClick = { viewModel.setUvOverlay(!state.showUvOverlay) },
                    label = { Text("UV Map") }
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 240.dp, max = 360.dp)
                    .aspectRatio(1f, matchHeightConstraintsFirst = true)
                    .align(Alignment.CenterHorizontally)
                    .clip(RoundedCornerShape(10.dp))
                    .background(StudioBgDeep)
                    .border(1.dp, StudioBorder, RoundedCornerShape(10.dp))
                    .pointerInput(state.brushEnabled, tex.width, tex.height) {
                        if (state.brushEnabled) {
                            detectTapGestures { offset ->
                                viewModel.paintTextureAt(offset.x / size.width, offset.y / size.height)
                            }
                        }
                    }
                    .pointerInput(state.brushEnabled, tex.width, tex.height) {
                        if (state.brushEnabled) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                viewModel.paintTextureAt(
                                    (change.position.x / size.width).coerceIn(0f, 1f),
                                    (change.position.y / size.height).coerceIn(0f, 1f)
                                )
                            }
                        }
                    }
            ) {
                Image(
                    bitmap = previewBitmap,
                    contentDescription = "Active texture preview",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize()
                )
                if (state.showUvOverlay && activeMesh != null && activeMesh.indices.isNotEmpty()) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val uvs = activeMesh.uvs
                        val indices = activeMesh.indices
                        val w = size.width
                        val h = size.height
                        val step = maxOf(3, (indices.size / 1800) * 3)
                        var i = 0
                        while (i + 2 < indices.size) {
                            val a = indices[i].toInt() and 0xFFFF
                            val b = indices[i + 1].toInt() and 0xFFFF
                            val c = indices[i + 2].toInt() and 0xFFFF
                            if (a * 2 + 1 < uvs.size && b * 2 + 1 < uvs.size && c * 2 + 1 < uvs.size) {
                                val p0 = Offset(uvs[a * 2] * w, uvs[a * 2 + 1] * h)
                                val p1 = Offset(uvs[b * 2] * w, uvs[b * 2 + 1] * h)
                                val p2 = Offset(uvs[c * 2] * w, uvs[c * 2 + 1] * h)
                                drawLine(CyanAccent.copy(alpha = 0.45f), p0, p1, strokeWidth = 1f)
                                drawLine(CyanAccent.copy(alpha = 0.45f), p1, p2, strokeWidth = 1f)
                                drawLine(CyanAccent.copy(alpha = 0.45f), p2, p0, strokeWidth = 1f)
                            }
                            i += step
                        }
                    }
                }
            }
        }

        StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("PAINT BRUSH & COLOR GRADING", style = MaterialTheme.typography.labelMedium, color = CyanAccent)
                Switch(
                    checked = state.brushEnabled,
                    onCheckedChange = viewModel::setBrushEnabled
                )
            }
            if (state.brushEnabled) {
                Text("Drag directly on texture preview above to paint", style = MaterialTheme.typography.bodySmall, color = StatusSuccess)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val palette = listOf(
                        0xFFD8A080.toInt(),
                        0xFFB87858.toInt(),
                        0xFF6B4228.toInt(),
                        0xFF221A16.toInt(),
                        0xFFC94A4A.toInt(),
                        0xFFE0D0A8.toInt()
                    )
                    palette.forEach { argb ->
                        val selected = state.brushColorArgb == argb
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(if (selected) 3.dp else 1.dp, if (selected) CyanAccent else StudioBorder, CircleShape)
                                .clickable { viewModel.setBrushColor(argb) }
                        )
                    }
                }
            }

            StudioSliderControl("Brightness", state.texBrightness, -0.4f..0.4f, {
                viewModel.updateTextureAdjustments(it, state.texContrast, state.texSaturation)
            })
            StudioSliderControl("Contrast", state.texContrast, 0.5f..1.6f, {
                viewModel.updateTextureAdjustments(state.texBrightness, it, state.texSaturation)
            })
            StudioSliderControl("Saturation", state.texSaturation, 0f..1.8f, {
                viewModel.updateTextureAdjustments(state.texBrightness, state.texContrast, it)
            })

            Button(
                onClick = viewModel::commitTextureToActiveBin,
                enabled = !state.isBusy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("commit_texture_bin")
            ) {
                Icon(Icons.Filled.Save, contentDescription = "Commit texture to BIN")
                Spacer(Modifier.width(8.dp))
                Text("Encode & Commit Texture to BIN")
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    TextureFormatKind.DDS_DXT5 to "Export DDS",
                    TextureFormatKind.PNG to "Export PNG",
                    TextureFormatKind.BMP to "Export BMP",
                    TextureFormatKind.TGA to "Export TGA"
                ).forEach { (fmt, label) ->
                    OutlinedButton(onClick = { onExportTexture(fmt) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(label)
                    }
                }
            }
        }
    }
}

@Composable
fun HexEditorScreen(
    state: StudioUiState,
    viewModel: StudioViewModel
) {
    val bytes = state.hexBytes
    val orig = state.hexOriginalBytes
    val bytesPerRow = 16
    val rowsPerPage = 64
    val totalRows = (bytes.size + bytesPerRow - 1) / bytesPerRow
    val maxPage = maxOf(0, (totalRows - 1) / rowsPerPage)
    val page = state.hexOffsetPage.coerceIn(0, maxPage)
    val startRow = page * rowsPerPage
    val endRow = minOf(totalRows, startRow + rowsPerPage)

    var patchHexInput by remember(state.hexSelectedOffset) {
        val cur = state.hexSelectedOffset?.takeIf { it in bytes.indices }?.let { "%02X".format(bytes[it].toInt() and 0xFF) } ?: "00"
        mutableStateOf(cur)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        StudioSectionHeader(
            title = "HEX & Binary Structure Viewer",
            subtitle = "${state.hexTargetName} • ${PesBinaryUtils.formatBytes(bytes.size.toLong())}"
        )

        // Parsed Regions Jump Chips
        if (state.hexRegions.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                state.hexRegions.forEach { reg ->
                    FilterChip(
                        selected = false,
                        onClick = {
                            val targetRow = (reg.startOffset / bytesPerRow).toInt()
                            viewModel.setHexPage(targetRow / rowsPerPage)
                            viewModel.selectHexOffset(reg.startOffset.toInt())
                        },
                        label = {
                            Text("${reg.name} @ 0x%X".format(reg.startOffset), style = MaterialTheme.typography.labelSmall)
                        }
                    )
                }
            }
        }

        // Search & Page Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = state.hexSearchQuery,
                onValueChange = viewModel::setHexSearch,
                label = { Text("Jump 0xOffset or ASCII") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    val q = state.hexSearchQuery.trim()
                    if (q.startsWith("0x", ignoreCase = true)) {
                        q.substring(2).toIntOrNull(16)?.let { off ->
                            if (off in bytes.indices) {
                                viewModel.setHexPage((off / bytesPerRow) / rowsPerPage)
                                viewModel.selectHexOffset(off)
                            }
                        }
                    } else if (q.isNotEmpty()) {
                        val needle = q.toByteArray(Charsets.US_ASCII)
                        val found = findSubArray(bytes, needle)
                        if (found >= 0) {
                            viewModel.setHexPage((found / bytesPerRow) / rowsPerPage)
                            viewModel.selectHexOffset(found)
                        }
                    }
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Find") }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = { viewModel.setHexPage(page - 1) },
                enabled = page > 0,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Prev") }
            Text("Page ${page + 1} / ${maxPage + 1}", style = MaterialTheme.typography.labelMedium, color = CyanAccent)
            OutlinedButton(
                onClick = { viewModel.setHexPage(page + 1) },
                enabled = page < maxPage,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Next") }
        }

        state.hexSelectedOffset?.takeIf { it in bytes.indices }?.let { selOff ->
            StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Offset 0x%06X".format(selOff),
                        style = MaterialTheme.typography.labelMedium,
                        color = CyanAccent
                    )
                    OutlinedTextField(
                        value = patchHexInput,
                        onValueChange = { if (it.length <= 2) patchHexInput = it.uppercase() },
                        label = { Text("Hex") },
                        singleLine = true,
                        modifier = Modifier.width(96.dp)
                    )
                    Button(
                        onClick = {
                            patchHexInput.toIntOrNull(16)?.let { b ->
                                viewModel.patchHexByte(selOff, b.toByte())
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Patch Byte") }
                }
            }
        }

        // Virtualized Hex Rows
        Surface(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            color = StudioBgDeep,
            shape = RoundedCornerShape(10.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, StudioBorder)
        ) {
            if (bytes.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No binary buffer loaded.", color = StudioTextSecondary)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items((startRow until endRow).toList()) { rowIdx ->
                        val rowOff = rowIdx * bytesPerRow
                        val rowLen = minOf(bytesPerRow, bytes.size - rowOff)
                        val rowChanged = (0 until rowLen).any { k ->
                            val idx = rowOff + k
                            idx < orig.size && orig[idx] != bytes[idx]
                        }
                        val hexStr = buildString {
                            for (k in 0 until rowLen) {
                                append("%02X ".format(bytes[rowOff + k].toInt() and 0xFF))
                            }
                        }.trimEnd()
                        val asciiStr = buildString {
                            for (k in 0 until rowLen) {
                                val c = bytes[rowOff + k].toInt() and 0xFF
                                append(if (c in 32..126) c.toChar() else '.')
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (rowChanged) StatusWarning.copy(alpha = 0.14f) else Color.Transparent,
                                    RoundedCornerShape(4.dp)
                                )
                                .clickable { viewModel.selectHexOffset(rowOff) }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "%06X".format(rowOff),
                                style = MaterialTheme.typography.labelSmall,
                                color = ElectricBlueBright,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                hexStr,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (rowChanged) StatusWarning else StudioTextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                asciiStr,
                                style = MaterialTheme.typography.labelSmall,
                                color = CyanAccent
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun findSubArray(haystack: ByteArray, needle: ByteArray): Int {
    if (needle.isEmpty() || needle.size > haystack.size) return -1
    outer@ for (i in 0..(haystack.size - needle.size)) {
        for (j in needle.indices) {
            if (haystack[i + j] != needle[j]) continue@outer
        }
        return i
    }
    return -1
}
