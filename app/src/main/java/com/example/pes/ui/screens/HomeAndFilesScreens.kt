package com.example.pes.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.pes.binary.*
import com.example.pes.ui.StudioDestination
import com.example.pes.ui.StudioUiState
import com.example.pes.ui.components.StudioPanelCard
import com.example.pes.ui.components.StudioSectionHeader
import com.example.pes.ui.components.StudioStatusBadge
import com.example.ui.theme.*
import com.example.pes.workspace.WorkspaceFileEntry

@Composable
fun HomeScreen(
    state: StudioUiState,
    onImportFiles: () -> Unit,
    onLoadCalibration: () -> Unit,
    onNavigate: (StudioDestination) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        brush = Brush.linearGradient(
                            colors = listOf(ElectricBlueContainer, StudioPanel, CyanContainer.copy(alpha = 0.55f))
                        ),
                        shape = MaterialTheme.shapes.large
                    )
                    .padding(20.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "PES 2013 FACE & HAIR STUDIO",
                        style = MaterialTheme.typography.displaySmall,
                        color = StudioTextPrimary
                    )
                    Text(
                        text = "Real-time 3D Face & Hair editor with modular AFS IMG, WESYS Zlib, DDS (DXT1/3/5), EDIT.bin, and direct binary serialization.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = StudioTextSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onImportFiles,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("home_import_button")
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = "Import PES files")
                            Spacer(Modifier.width(8.dp))
                            Text("Import IMG / BIN")
                        }
                        OutlinedButton(
                            onClick = onLoadCalibration,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("home_calibration_button")
                        ) {
                            Icon(Icons.Filled.Science, contentDescription = "Load calibration workspace")
                            Spacer(Modifier.width(8.dp))
                            Text("Load Test Pack")
                        }
                    }
                }
            }
        }

        item {
            StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
                StudioSectionHeader(
                    title = "Active Pipeline Status",
                    subtitle = "IMG -> BIN -> 3D Studio -> Direct BIN -> Safe Save Export"
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PipelineStatChip("Files", "${state.files.size}", Modifier.weight(1f))
                    PipelineStatChip("IMG Slots", "${state.afsArchive?.fileCount ?: 0}", Modifier.weight(1f))
                    PipelineStatChip("Face Diffs", "${state.faceDiffRanges.size}", Modifier.weight(1f))
                    PipelineStatChip("Snapshots", "${state.snapshots.size}", Modifier.weight(1f))
                }
            }
        }

        item {
            StudioSectionHeader(title = "Studio Modules", subtitle = "All 11 integrated PES 2013 modding workspaces")
        }

        val moduleCards = listOf(
            Triple(StudioDestination.FILE_MANAGER, Icons.Filled.SnippetFolder, "Import & detect IMG, BIN, EDIT.bin, DDS, PNG, BMP, TGA"),
            Triple(StudioDestination.IMG_EXPLORER, Icons.Filled.Inventory2, "Browse AFS\\0 TOC, extract BIN entries, rebuild 2048B aligned IMG"),
            Triple(StudioDestination.FACE_STUDIO, Icons.Filled.Face, "3D Face sculpt, vertex/UV edit, skin tone & live Direct BIN sync"),
            Triple(StudioDestination.HAIR_STUDIO, Icons.Filled.ContentCut, "3D Hair with head alignment, presets, hairline & volume editing"),
            Triple(StudioDestination.TEXTURE_EDITOR, Icons.Filled.Brush, "DDS DXT1/3/5, PNG/BMP/TGA viewer, UV overlay, paint & replace"),
            Triple(StudioDestination.HEX_EDITOR, Icons.Filled.DataObject, "Binary structure map, hex/ASCII search & live diff highlights"),
            Triple(StudioDestination.EDIT_BIN_EDITOR, Icons.Filled.Badge, "Inspect player IDs, names & face/hair slot mappings"),
            Triple(StudioDestination.PROJECT_MANAGER, Icons.Filled.History, "Autosave snapshots & instant binary rollback"),
            Triple(StudioDestination.EXPORT_CENTER, Icons.Filled.VerifiedUser, "Header/offset validation, SHA-256 compare & safe SAF export"),
            Triple(StudioDestination.SETTINGS, Icons.Filled.Tune, "Viewport defaults & extensible parser plugin registry")
        )

        items(moduleCards.chunked(2)) { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pair.forEach { (dest, icon, desc) ->
                    ModuleQuickCard(
                        title = dest.label,
                        description = desc,
                        icon = icon,
                        onClick = { onNavigate(dest) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PipelineStatChip(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(StudioBgDeep, RoundedCornerShape(8.dp))
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, style = MaterialTheme.typography.titleMedium, color = CyanAccent, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = StudioTextSecondary)
    }
}

@Composable
private fun ModuleQuickCard(
    title: String,
    description: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    StudioPanelCard(
        modifier = modifier
            .clickable(onClick = onClick)
            .testTag("module_card_${title.lowercase().replace(" ", "_")}")
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, contentDescription = title, tint = ElectricBlueBright)
            Text(title, style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(description, style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun FileManagerScreen(
    state: StudioUiState,
    onImportFiles: () -> Unit,
    onSearchChange: (String) -> Unit,
    onOpenFile: (WorkspaceFileEntry) -> Unit
) {
    val filtered = state.files.filter {
        val q = state.fileSearchQuery.trim().lowercase()
        q.isEmpty() || it.name.lowercase().contains(q) || it.detectedFormat.displayName.lowercase().contains(q)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StudioSectionHeader(
            title = "PES 2013 File Manager",
            subtitle = "Multi-file SAF streaming import with automatic backups",
            trailing = {
                Button(
                    onClick = onImportFiles,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("file_manager_import")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Add files")
                    Spacer(Modifier.width(6.dp))
                    Text("Import")
                }
            }
        )

        OutlinedTextField(
            value = state.fileSearchQuery,
            onValueChange = onSearchChange,
            label = { Text("Search by filename or format...") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search files") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("file_search_input")
        )

        if (filtered.isEmpty()) {
            StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
                Text("No files imported yet", style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
                Text(
                    "Import .img, .bin, EDIT.bin, .dds, .png, .bmp, or .tga files from Android storage, or load the Calibration Test Pack from Home.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioTextSecondary
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(filtered, key = { it.id }) { entry ->
                    StudioPanelCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenFile(entry) }
                            .testTag("workspace_file_${entry.name}")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.name, style = MaterialTheme.typography.titleSmall, color = StudioTextPrimary)
                                Text(
                                    "${entry.detectedFormat.displayName} • ${PesBinaryUtils.formatBytes(entry.sizeBytes)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StudioTextSecondary
                                )
                                Text(
                                    if (entry.isCalibrationSample) "Calibration Sample (Backed up)" else "Original backed up safely",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CyanAccent
                                )
                            }
                            StudioStatusBadge(entry.validationStatus)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ImgExplorerScreen(
    state: StudioUiState,
    onSearchChange: (String) -> Unit,
    onExtractEntry: (AfsEntry) -> Unit,
    onRebuildImg: () -> Unit,
    onImportImg: () -> Unit
) {
    val archive = state.afsArchive
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StudioSectionHeader(
            title = "IMG Explorer (AFS\\0)",
            subtitle = state.activeImgEntry?.name ?: "No IMG archive loaded",
            trailing = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onImportImg, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Open IMG")
                    }
                    Button(
                        onClick = onRebuildImg,
                        enabled = archive != null && !state.isBusy,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("rebuild_img_button")
                    ) {
                        Text("Rebuild IMG")
                    }
                }
            }
        )

        if (archive == null) {
            StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
                Text("No AFS IMG loaded", style = MaterialTheme.typography.titleMedium, color = StudioTextPrimary)
                Text("Select a PES 2013 .img archive (e.g., dt0c.img) via File Manager or Open IMG.", style = MaterialTheme.typography.bodySmall, color = StudioTextSecondary)
            }
        } else {
            StudioPanelCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            "Entries: ${archive.fileCount} • Total: ${PesBinaryUtils.formatBytes(archive.totalFileSize)}",
                            style = MaterialTheme.typography.titleSmall,
                            color = StudioTextPrimary
                        )
                        Text(
                            "Staged BIN updates: ${state.stagedImgReplacements.size} • Filename Dir: ${if (archive.filenameDirOffset != null) "Present" else "Index-only"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = CyanAccent
                        )
                    }
                    StudioStatusBadge(archive.validationStatus)
                }
            }

            OutlinedTextField(
                value = state.imgSearchQuery,
                onValueChange = onSearchChange,
                label = { Text("Search by name, #ID, or hex offset...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search IMG entries") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("img_search_input")
            )

            val q = state.imgSearchQuery.trim().lowercase()
            val filtered = archive.entries.filter { e ->
                q.isEmpty() ||
                    e.name.lowercase().contains(q) ||
                    e.index.toString() == q ||
                    "0x%x".format(e.offset).contains(q)
            }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered, key = { it.index }) { entry ->
                    val isStaged = state.stagedImgReplacements.containsKey(entry.index)
                    StudioPanelCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onExtractEntry(entry) }
                            .testTag("afs_entry_${entry.index}")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "#${entry.index} • ${entry.name}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (isStaged) StatusSuccess else StudioTextPrimary
                                )
                                Text(
                                    "Offset 0x%08X • Size %s • %s".format(
                                        entry.offset,
                                        PesBinaryUtils.formatBytes(entry.size),
                                        entry.detectedFormat.displayName
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StudioTextSecondary
                                )
                            }
                            FilledTonalButton(
                                onClick = { onExtractEntry(entry) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(if (isStaged) "Edited" else "Extract")
                            }
                        }
                    }
                }
            }
        }
    }
}
