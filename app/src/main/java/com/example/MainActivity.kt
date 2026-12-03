package com.example

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.pes.binary.TextureFormatKind
import com.example.pes.ui.StudioDestination
import com.example.pes.ui.StudioViewModel
import com.example.pes.ui.screens.*
import com.example.ui.theme.*
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PesStudioTheme {
                PesStudioRoot()
            }
        }
    }
}

private enum class PendingExportKind {
    FACE_BIN,
    HAIR_BIN,
    REBUILT_IMG,
    EDIT_BIN,
    TEXTURE
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PesStudioRoot(
    viewModel: StudioViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    var pendingExportKind by remember { mutableStateOf<PendingExportKind?>(null) }
    var pendingTexFormat by remember { mutableStateOf(TextureFormatKind.DDS_DXT5) }

    val multiFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) viewModel.importFiles(uris)
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let { viewModel.replaceTextureFromUri(it) }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        when (pendingExportKind) {
            PendingExportKind.FACE_BIN -> state.currentFaceBinBytes?.let {
                viewModel.exportBytesToSafUri(uri, it, state.activeFaceFileName)
            }
            PendingExportKind.HAIR_BIN -> state.currentHairBinBytes?.let {
                viewModel.exportBytesToSafUri(uri, it, state.activeHairFileName)
            }
            PendingExportKind.REBUILT_IMG -> state.rebuiltImgFile?.let {
                viewModel.exportFileToSafUri(uri, it, it.name)
            }
            PendingExportKind.EDIT_BIN -> state.currentEditBinBytes?.let {
                viewModel.exportBytesToSafUri(uri, it, "EDIT.bin")
            }
            PendingExportKind.TEXTURE -> viewModel.encodeActiveTextureForExport(pendingTexFormat)?.let {
                viewModel.exportBytesToSafUri(uri, it, "texture.${pendingTexFormat.name.lowercase()}")
            }
            null -> {}
        }
    }

    BackHandler(enabled = state.activeDestination != StudioDestination.HOME) {
        viewModel.navigateTo(StudioDestination.HOME)
    }

    val launchFileImport: () -> Unit = {
        multiFilePicker.launch(arrayOf("*/*"))
    }

    val launchTextureExport: (TextureFormatKind) -> Unit = { fmt ->
        pendingExportKind = PendingExportKind.TEXTURE
        pendingTexFormat = fmt
        val ext = when (fmt) {
            TextureFormatKind.PNG -> "png"
            TextureFormatKind.BMP -> "bmp"
            TextureFormatKind.TGA -> "tga"
            else -> "dds"
        }
        createDocumentLauncher.launch("pes13_texture_export.$ext")
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioBgDeep)
    ) {
        val isWide = maxWidth >= 840.dp

        if (isWide) {
            Scaffold(
                containerColor = StudioBgDeep,
                contentWindowInsets = WindowInsets.safeDrawing
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    NavigationRail(
                        containerColor = StudioBgSurface,
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        StudioDestination.entries.forEach { dest ->
                            NavigationRailItem(
                                selected = state.activeDestination == dest,
                                onClick = { viewModel.navigateTo(dest) },
                                icon = { Icon(iconForDestination(dest), contentDescription = dest.label) },
                                label = { Text(dest.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        StudioStatusHeaderBar(
                            state = state,
                            showMenuButton = false,
                            onMenuClick = {},
                            onDismissError = viewModel::clearError
                        )
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            StudioContentRouter(
                                state = state,
                                viewModel = viewModel,
                                onImportFiles = launchFileImport,
                                onPickPhoto = {
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                onExportTexture = launchTextureExport,
                                onExportFaceBin = {
                                    pendingExportKind = PendingExportKind.FACE_BIN
                                    createDocumentLauncher.launch("edited_${state.activeFaceFileName}")
                                },
                                onExportHairBin = {
                                    pendingExportKind = PendingExportKind.HAIR_BIN
                                    createDocumentLauncher.launch("edited_${state.activeHairFileName}")
                                },
                                onExportRebuiltImg = {
                                    pendingExportKind = PendingExportKind.REBUILT_IMG
                                    createDocumentLauncher.launch(state.rebuiltImgFile?.name ?: "rebuilt_dt0c.img")
                                },
                                onExportEditBin = {
                                    pendingExportKind = PendingExportKind.EDIT_BIN
                                    createDocumentLauncher.launch("edited_EDIT.bin")
                                }
                            )
                        }
                    }
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(drawerContainerColor = StudioBgSurface) {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                "PES 2013 STUDIO",
                                style = MaterialTheme.typography.titleMedium,
                                color = ElectricBlueBright,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                            HorizontalDivider(color = StudioBorder)
                            StudioDestination.entries.forEach { dest ->
                                NavigationDrawerItem(
                                    selected = state.activeDestination == dest,
                                    onClick = {
                                        viewModel.navigateTo(dest)
                                        scope.launch { drawerState.close() }
                                    },
                                    icon = { Icon(iconForDestination(dest), contentDescription = dest.label) },
                                    label = { Text(dest.label) },
                                    modifier = Modifier.testTag("nav_${dest.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            ) {
                Scaffold(
                    containerColor = StudioBgDeep,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    topBar = {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = StudioBgSurface),
                            navigationIcon = {
                                IconButton(
                                    onClick = { scope.launch { drawerState.open() } },
                                    modifier = Modifier.testTag("open_studio_drawer")
                                ) {
                                    Icon(Icons.Filled.Menu, contentDescription = "Open Studio Menu", tint = StudioTextPrimary)
                                }
                            },
                            title = {
                                Column {
                                    Text(
                                        state.activeDestination.label,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = StudioTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "PES 2013 FACE & HAIR STUDIO",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CyanAccent,
                                        maxLines = 1
                                    )
                                }
                            },
                            actions = {
                                IconButton(onClick = launchFileImport) {
                                    Icon(Icons.Filled.FolderOpen, contentDescription = "Import PES files", tint = ElectricBlueBright)
                                }
                                IconButton(onClick = { viewModel.navigateTo(StudioDestination.EXPORT_CENTER) }) {
                                    Icon(Icons.Filled.VerifiedUser, contentDescription = "Export Center", tint = StatusSuccess)
                                }
                            }
                        )
                    }
                ) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        StudioStatusHeaderBar(
                            state = state,
                            showMenuButton = false,
                            onMenuClick = {},
                            onDismissError = viewModel::clearError
                        )
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            StudioContentRouter(
                                state = state,
                                viewModel = viewModel,
                                onImportFiles = launchFileImport,
                                onPickPhoto = {
                                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                onExportTexture = launchTextureExport,
                                onExportFaceBin = {
                                    pendingExportKind = PendingExportKind.FACE_BIN
                                    createDocumentLauncher.launch("edited_${state.activeFaceFileName}")
                                },
                                onExportHairBin = {
                                    pendingExportKind = PendingExportKind.HAIR_BIN
                                    createDocumentLauncher.launch("edited_${state.activeHairFileName}")
                                },
                                onExportRebuiltImg = {
                                    pendingExportKind = PendingExportKind.REBUILT_IMG
                                    createDocumentLauncher.launch(state.rebuiltImgFile?.name ?: "rebuilt_dt0c.img")
                                },
                                onExportEditBin = {
                                    pendingExportKind = PendingExportKind.EDIT_BIN
                                    createDocumentLauncher.launch("edited_EDIT.bin")
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioStatusHeaderBar(
    state: com.example.pes.ui.StudioUiState,
    showMenuButton: Boolean,
    onMenuClick: () -> Unit,
    onDismissError: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (state.isBusy) {
            LinearProgressIndicator(
                progress = { state.progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = CyanAccent,
                trackColor = StudioPanel
            )
        }
        Surface(color = StudioPanel.copy(alpha = 0.85f), modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (showMenuButton) {
                    IconButton(onClick = onMenuClick) {
                        Icon(Icons.Filled.Menu, contentDescription = "Menu")
                    }
                }
                Text(
                    text = state.errorBanner ?: state.statusBanner,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.errorBanner != null) StatusDanger else StudioTextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (state.errorBanner != null) {
                    TextButton(onClick = onDismissError) {
                        Text("Dismiss", color = StatusDanger)
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioContentRouter(
    state: com.example.pes.ui.StudioUiState,
    viewModel: StudioViewModel,
    onImportFiles: () -> Unit,
    onPickPhoto: () -> Unit,
    onExportTexture: (TextureFormatKind) -> Unit,
    onExportFaceBin: () -> Unit,
    onExportHairBin: () -> Unit,
    onExportRebuiltImg: () -> Unit,
    onExportEditBin: () -> Unit
) {
    when (state.activeDestination) {
        StudioDestination.HOME -> HomeScreen(
            state = state,
            onImportFiles = onImportFiles,
            onLoadCalibration = viewModel::loadCalibrationWorkspace,
            onNavigate = viewModel::navigateTo
        )
        StudioDestination.FILE_MANAGER -> FileManagerScreen(
            state = state,
            onImportFiles = onImportFiles,
            onSearchChange = viewModel::updateFileSearch,
            onOpenFile = viewModel::openWorkspaceFile
        )
        StudioDestination.IMG_EXPLORER -> ImgExplorerScreen(
            state = state,
            onSearchChange = viewModel::updateImgSearch,
            onExtractEntry = viewModel::extractAndOpenImgEntry,
            onRebuildImg = {
                viewModel.rebuildImgAndValidate()
                viewModel.navigateTo(StudioDestination.EXPORT_CENTER)
            },
            onImportImg = onImportFiles
        )
        StudioDestination.FACE_STUDIO -> Live3dStudioScreen(
            isHairMode = false,
            state = state,
            viewModel = viewModel,
            onLoadCalibration = viewModel::loadCalibrationWorkspace,
            onOpenHex = { viewModel.navigateTo(StudioDestination.HEX_EDITOR) },
            onOpenTexture = { viewModel.navigateTo(StudioDestination.TEXTURE_EDITOR) }
        )
        StudioDestination.HAIR_STUDIO -> Live3dStudioScreen(
            isHairMode = true,
            state = state,
            viewModel = viewModel,
            onLoadCalibration = viewModel::loadCalibrationWorkspace,
            onOpenHex = { viewModel.navigateTo(StudioDestination.HEX_EDITOR) },
            onOpenTexture = { viewModel.navigateTo(StudioDestination.TEXTURE_EDITOR) }
        )
        StudioDestination.TEXTURE_EDITOR -> TextureEditorScreen(
            state = state,
            viewModel = viewModel,
            onPickReplacementImage = onPickPhoto,
            onExportTexture = onExportTexture
        )
        StudioDestination.HEX_EDITOR -> HexEditorScreen(
            state = state,
            viewModel = viewModel
        )
        StudioDestination.EDIT_BIN_EDITOR -> EditBinEditorScreen(
            state = state,
            viewModel = viewModel,
            onImportEditBin = onImportFiles,
            onExportEditBin = onExportEditBin
        )
        StudioDestination.PROJECT_MANAGER -> ProjectManagerScreen(
            state = state,
            viewModel = viewModel
        )
        StudioDestination.EXPORT_CENTER -> ExportCenterScreen(
            state = state,
            viewModel = viewModel,
            onExportFaceBin = onExportFaceBin,
            onExportHairBin = onExportHairBin,
            onExportRebuiltImg = onExportRebuiltImg,
            onExportEditBin = onExportEditBin
        )
        StudioDestination.SETTINGS -> SettingsScreen(
            state = state,
            viewModel = viewModel
        )
    }
}

private fun iconForDestination(dest: StudioDestination): ImageVector = when (dest) {
    StudioDestination.HOME -> Icons.Filled.Home
    StudioDestination.FILE_MANAGER -> Icons.Filled.SnippetFolder
    StudioDestination.IMG_EXPLORER -> Icons.Filled.Inventory2
    StudioDestination.FACE_STUDIO -> Icons.Filled.Face
    StudioDestination.HAIR_STUDIO -> Icons.Filled.ContentCut
    StudioDestination.TEXTURE_EDITOR -> Icons.Filled.Brush
    StudioDestination.HEX_EDITOR -> Icons.Filled.DataObject
    StudioDestination.EDIT_BIN_EDITOR -> Icons.Filled.Badge
    StudioDestination.PROJECT_MANAGER -> Icons.Filled.History
    StudioDestination.EXPORT_CENTER -> Icons.Filled.VerifiedUser
    StudioDestination.SETTINGS -> Icons.Filled.Tune
}
