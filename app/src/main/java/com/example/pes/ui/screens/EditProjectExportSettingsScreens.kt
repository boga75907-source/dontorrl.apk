package com.example.pes.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.pes.binary.EditPlayerRecord
import com.example.pes.binary.PesBinaryUtils
import com.example.pes.binary.ValidationStatus
import com.example.pes.studio3d.StudioBackgroundPreset
import com.example.pes.ui.StudioUiState
import com.example.pes.ui.StudioViewModel
import com.example.pes.ui.components.StudioPanelCard
import com.example.pes.ui.components.StudioSectionHeader
import com.example.pes.ui.components.StudioSliderControl
import com.example.pes.ui.components.StudioStatusBadge
import com.example.ui.theme.*

@Composable
fun EditBinEditorScreen(
    state: StudioUiState,
    viewModel: StudioViewModel,
    onImportEditBin: () -> Unit,
    onExportEditBin: () -> Unit
) {
    val doc = state.editBinDoc
    var search by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StudioSectionHeader(
            title = "PES 2013 EDIT.bin Editor",
            subtitle = state.activeEditFileName,
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onImportEditBin, modifier = Modifier.heightIn(min = 48.dp)) { Text("Open") }
                    Button(
                        onClick = onExportEditBin,
                        enabled = doc?.validationStatus == ValidationStatus.VERIFIED,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Export") }
                }
            }
        )

        if (doc == null) {
            StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
                Text("No EDIT.bin loaded", style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
                Text("Import your PES 2013 EDIT.bin or load the Calibration Test Pack from Home.", style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
            }
            return
        }

        StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(doc.formatNote, style = MaterialTheme.typography.bodySmall, color = StudioTextPrimary, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                StudioStatusBadge(doc.validationStatus)
            }
        }

        if (doc.validationStatus != ValidationStatus.VERIFIED) {
            StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
                Text("Read-Only Protection Active", style = MaterialTheme.typography.titleSmall, color = StatusWarning)
                Text(
                    "Encrypted or unmapped EDIT.bin files are never guessed or overwritten. Inspect raw bytes in HEX Editor or register a Parser Plugin in Settings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioTextSecondary
                )
            }
            return
        }

        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            label = { Text("Search player ID, name, or shirt...") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search players") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        val selectedPlayer = doc.players.firstOrNull { it.recordIndex == state.selectedEditPlayerIndex }
        if (selectedPlayer != null) {
            EditPlayerCard(player = selectedPlayer, onSave = viewModel::saveEditPlayer)
        }

        val q = search.trim().lowercase()
        val filtered = doc.players.filter {
            q.isEmpty() || it.name.lowercase().contains(q) || it.playerId.toString().contains(q) || it.shirtName.lowercase().contains(q)
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(filtered, key = { it.recordIndex }) { p ->
                val selected = p.recordIndex == state.selectedEditPlayerIndex
                StudioPanelCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.selectEditPlayer(p.recordIndex) },
                    containerColor = if (selected) ElectricBlueContainer.copy(alpha = 0.7f) else StudioPanel
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("${p.name} (ID ${p.playerId})", style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary)
                            Text(
                                "Shirt: ${p.shirtName} • Face Slot #${p.faceBinId} • Hair Slot #${p.hairBinId}",
                                style = MaterialTheme.typography.labelSmall,
                                color = CyanAccent
                            )
                        }
                        Text("0x%X".format(p.recordOffset), style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun EditPlayerCard(
    player: EditPlayerRecord,
    onSave: (EditPlayerRecord) -> Unit
) {
    var name by remember(player.recordIndex, player.name) { mutableStateOf(player.name) }
    var shirt by remember(player.recordIndex, player.shirtName) { mutableStateOf(player.shirtName) }
    var faceId by remember(player.recordIndex, player.faceBinId) { mutableStateOf(player.faceBinId.toString()) }
    var hairId by remember(player.recordIndex, player.hairBinId) { mutableStateOf(player.hairBinId.toString()) }

    StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
        Text("Edit Player #${player.playerId} @ 0x%X".format(player.recordOffset), style = MaterialTheme.typography.labelMedium, color = CyanAccent)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.weight(1.4f))
            OutlinedTextField(value = shirt, onValueChange = { shirt = it.uppercase() }, label = { Text("Shirt") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = faceId, onValueChange = { faceId = it.filter(Char::isDigit) }, label = { Text("Face ID") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = hairId, onValueChange = { hairId = it.filter(Char::isDigit) }, label = { Text("Hair ID") }, singleLine = true, modifier = Modifier.weight(1f))
            Button(
                onClick = {
                    onSave(
                        player.copy(
                            name = name,
                            shirtName = shirt,
                            faceBinId = faceId.toIntOrNull() ?: player.faceBinId,
                            hairBinId = hairId.toIntOrNull() ?: player.hairBinId
                        )
                    )
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Apply") }
        }
    }
}

@Composable
fun ProjectManagerScreen(
    state: StudioUiState,
    viewModel: StudioViewModel
) {
    var snapName by remember { mutableStateOf("Manual Backup Checkpoint") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StudioSectionHeader(
            title = "Project Manager & Rollback",
            subtitle = "Local private workspace snapshots & pre-edit backups"
        )

        StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Autosave Project Snapshots", style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary)
                    Text("Keeps binary rollback checkpoints inside app workspace", style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
                }
                Switch(
                    checked = state.settings.autosaveEnabled,
                    onCheckedChange = { enabled -> viewModel.updateSettings { it.copy(autosaveEnabled = enabled) } }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = snapName,
                    onValueChange = { snapName = it },
                    label = { Text("Checkpoint label") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { viewModel.createSnapshot(snapName.ifBlank { "Checkpoint" }) },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Snapshot") }
            }
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.snapshots, key = { it.id }) { snap ->
                StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(snap.label, style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary)
                            Text(
                                "${snap.modifiedFileCount} binary file(s) • ${PesBinaryUtils.formatBytes(snap.totalSizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = StudioTextSecondary
                            )
                        }
                        OutlinedButton(
                            onClick = { viewModel.rollbackToSnapshot(snap) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) { Text("Rollback") }
                    }
                }
            }
        }
    }
}

@Composable
fun ExportCenterScreen(
    state: StudioUiState,
    viewModel: StudioViewModel,
    onExportFaceBin: () -> Unit,
    onExportHairBin: () -> Unit,
    onExportRebuiltImg: () -> Unit,
    onExportEditBin: () -> Unit
) {
    val report = state.lastValidationReport
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StudioSectionHeader(
            title = "Safe Save & Export Center",
            subtitle = "Non-destructive export with header, offset, index, and SHA-256 verification"
        )

        StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
            Text("STRUCTURAL VALIDATION", style = MaterialTheme.typography.labelMedium, color = CyanAccent)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.validateActiveFaceOrHairBin(isHair = false) },
                    enabled = state.currentFaceBinBytes != null,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) { Text("Verify Face BIN") }
                OutlinedButton(
                    onClick = { viewModel.validateActiveFaceOrHairBin(isHair = true) },
                    enabled = state.currentHairBinBytes != null,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) { Text("Verify Hair BIN") }
                Button(
                    onClick = viewModel::rebuildImgAndValidate,
                    enabled = state.activeImgEntry != null && !state.isBusy,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("export_rebuild_img")
                ) { Text("Rebuild & Verify IMG") }
            }

            if (report != null) {
                HorizontalDivider(color = StudioBorder)
                ValidationCheckRow("Header Signature Valid", report.headerValid)
                ValidationCheckRow("File Size Consistent", report.sizeValid)
                ValidationCheckRow("Binary Offsets Within Bounds", report.offsetsValid)
                ValidationCheckRow("IMG Index / Mesh Index Valid", report.indexValid)
                ValidationCheckRow("Binary Structure Integrity", report.structureValid)

                Text(
                    "Before: ${PesBinaryUtils.formatBytes(report.beforeSize)} (${report.beforeSha256.take(12)}...)",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioTextSecondary
                )
                Text(
                    "After:  ${PesBinaryUtils.formatBytes(report.afterSize)} (${report.afterSha256.take(12)}...)",
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanAccent
                )
                report.messages.forEach { msg ->
                    Text("• $msg", style = MaterialTheme.typography.bodySmall, color = StudioTextPrimary)
                }
            }
        }

        StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
            Text("EXPORT AS NEW FILE (NEVER OVERWRITES ORIGINALS)", style = MaterialTheme.typography.labelMedium, color = StatusSuccess)
            Text(
                "Note: Structural checks verify container headers, offsets, and alignment. Always test exported files in PES 2013 PC before replacing your original game directory.",
                style = MaterialTheme.typography.bodySmall,
                color = StatusWarning
            )
            Button(
                onClick = onExportFaceBin,
                enabled = state.currentFaceBinBytes != null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text("Export Face .BIN (${state.activeFaceFileName})") }

            Button(
                onClick = onExportHairBin,
                enabled = state.currentHairBinBytes != null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text("Export Hair .BIN (${state.activeHairFileName})") }

            Button(
                onClick = onExportRebuiltImg,
                enabled = state.rebuiltImgFile != null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text("Export Rebuilt .IMG Archive") }

            OutlinedButton(
                onClick = onExportEditBin,
                enabled = state.currentEditBinBytes != null && state.editBinDoc?.validationStatus == ValidationStatus.VERIFIED,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text("Export Modified EDIT.bin") }
        }
    }
}

@Composable
private fun ValidationCheckRow(label: String, passed: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = StudioTextPrimary)
        Icon(
            imageVector = if (passed) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = if (passed) "Passed" else "Failed",
            tint = if (passed) StatusSuccess else StatusDanger
        )
    }
}

@Composable
fun SettingsScreen(
    state: StudioUiState,
    viewModel: StudioViewModel
) {
    var pluginName by remember { mutableStateOf("") }
    var pluginMagic by remember { mutableStateOf("") }
    var pluginDesc by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StudioSectionHeader(
            title = "Studio Settings & Parser Plugins",
            subtitle = "Configure 3D viewport lighting, background, and modular binary parsers"
        )

        StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
            Text("3D VIEWPORT SETTINGS", style = MaterialTheme.typography.labelMedium, color = CyanAccent)
            StudioSliderControl(
                label = "Studio Key Light Intensity",
                value = state.settings.lightIntensity,
                valueRange = 0.4f..1.6f,
                onValueChange = { v -> viewModel.updateSettings { it.copy(lightIntensity = v) } }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudioBackgroundPreset.entries.forEach { bg ->
                    FilterChip(
                        selected = state.settings.defaultBackground == bg,
                        onClick = { viewModel.updateSettings { it.copy(defaultBackground = bg) } },
                        label = { Text(bg.label) }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Render Head Model in Hair Studio", style = MaterialTheme.typography.bodySmall, color = StudioTextPrimary)
                Switch(
                    checked = state.settings.showHeadWithHair,
                    onCheckedChange = { v -> viewModel.updateSettings { it.copy(showHeadWithHair = v) } }
                )
            }
        }

        StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
            Text("MODULAR PARSER PLUGIN REGISTRY", style = MaterialTheme.typography.labelMedium, color = CyanAccent)
            state.plugins.forEach { plugin ->
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(plugin.name, style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary, fontWeight = FontWeight.Medium)
                        Text(plugin.magicHex, style = MaterialTheme.typography.labelSmall, color = CyanAccent)
                    }
                    Text(plugin.description, style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
                }
                HorizontalDivider(color = StudioBorder)
            }

            Text("Register Custom Format Signature Plugin", style = MaterialTheme.typography.labelMedium, color = ElectricBlueBright)
            OutlinedTextField(value = pluginName, onValueChange = { pluginName = it }, label = { Text("Format Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = pluginMagic, onValueChange = { pluginMagic = it }, label = { Text("Header Magic Hex (e.g. 50 45 53 31)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = pluginDesc, onValueChange = { pluginDesc = it }, label = { Text("Structure Notes") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(
                onClick = {
                    if (pluginName.isNotBlank() && pluginMagic.isNotBlank()) {
                        viewModel.registerCustomPlugin(pluginName, pluginMagic, 0, pluginDesc)
                        pluginName = ""; pluginMagic = ""; pluginDesc = ""
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text("Register Parser Plugin") }
        }
    }
}
