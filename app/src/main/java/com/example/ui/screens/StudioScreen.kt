package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.BlurOff
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.data.local.EnhancedHistoryEntity
import com.example.data.local.SavedProjectRecord
import com.example.engine.MobileTempStorageStats
import com.example.engine.VideoMetadataExtractor
import com.example.engine.VideoStorageRepository
import com.example.model.AppThemeMode
import com.example.model.DeblurMode
import com.example.model.EnhanceUiState
import com.example.model.StabilizationMode
import com.example.model.TargetResolution
import com.example.model.VideoMetadata
import com.example.ui.EnhanceViewModel
import com.example.ui.UiEvent
import com.example.ui.components.BatchQueueSection
import com.example.ui.components.CompletedStudioSection
import com.example.ui.components.EditToolTab
import com.example.ui.components.EditToolsSheetContent
import com.example.ui.components.EnhanceActionButtonsSection
import com.example.ui.components.EnhancementTuningPanel
import com.example.ui.components.ErrorDiagnosticCard
import com.example.ui.components.ExportConfigDialog
import com.example.ui.components.FrameExtractorSheetContent
import com.example.ui.components.HardwareTelemetryHudOverlay
import com.example.ui.components.MobileStorageAndDraftsCard
import com.example.ui.components.ProcessingConsoleCard
import com.example.ui.components.QuickEditToolsBar
import com.example.ui.components.QuickPreviewLaunchCard
import com.example.ui.components.QuickPreviewSheetContent
import com.example.ui.components.RecentHistorySection
import com.example.ui.components.SavedProjectDraftsSection
import com.example.ui.components.ShowTelemetryHudChip
import com.example.ui.components.SingleVideoPreviewCard
import com.example.ui.components.ThermalLimitCard
import com.example.ui.theme.CapCutAqua
import com.example.ui.theme.CapCutDarkInk
import com.example.ui.theme.CapCutMint
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioScreen(
    viewModel: EnhanceViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val configState by viewModel.configState.collectAsStateWithLifecycle()
    val customLuts by viewModel.customLuts.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val liveThermal by viewModel.liveThermal.collectAsStateWithLifecycle()
    val liveTelemetry by viewModel.liveTelemetry.collectAsStateWithLifecycle()
    val telemetryHistory by viewModel.telemetryHistory.collectAsStateWithLifecycle()
    val hudEnabled by viewModel.hudEnabled.collectAsStateWithLifecycle()
    val hudExpanded by viewModel.hudExpanded.collectAsStateWithLifecycle()
    val recentHistory by viewModel.recentHistory.collectAsStateWithLifecycle()
    val savedProjects by viewModel.savedProjects.collectAsStateWithLifecycle()
    val tempStorageStats by viewModel.tempStorageStats.collectAsStateWithLifecycle()
    val backgroundExportEnabled by viewModel.backgroundExportEnabled.collectAsStateWithLifecycle()
    val frameExportState by viewModel.frameExportState.collectAsStateWithLifecycle()
    val remuxState by viewModel.remuxState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Render proceeds smoothly regardless of notification permission outcome */ }

    val ensureNotificationPermissionIfNeeded: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var showThermalSheet by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var frameExtractorInitialMs by remember { mutableStateOf<Long?>(null) }
    var activeEditTab by remember { mutableStateOf<EditToolTab?>(null) }
    var pendingTabOnReady by remember { mutableStateOf<EditToolTab?>(null) }
    var quickPreviewInitialMs by remember { mutableStateOf<Long?>(null) }
    var metadataViewerRequest by remember { mutableStateOf<MetadataViewerRequest?>(null) }
    var exportDialogRequest by remember { mutableStateOf<ExportDialogRequest?>(null) }

    val colors = StudioTheme.colors
    val isDarkTheme = StudioTheme.isDark
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !isDarkTheme
                controller.isAppearanceLightNavigationBars = !isDarkTheme
            }
        }
    }

    LaunchedEffect(uiState, pendingTabOnReady) {
        val queuedTab = pendingTabOnReady
        if (uiState is EnhanceUiState.Ready && queuedTab != null) {
            pendingTabOnReady = null
            activeEditTab = queuedTab
        } else if (uiState !is EnhanceUiState.Empty && uiState !is EnhanceUiState.Ready) {
            pendingTabOnReady = null
        }
    }

    // Return to Batch Queue on system Back when viewing an individual completed batch item
    val completedFromBatch = (uiState as? EnhanceUiState.Completed)?.fromBatchQueue == true
    BackHandler(enabled = completedFromBatch) {
        viewModel.returnToBatchQueue()
    }

    // Zero-permission Android Photo Picker (single video selection — Batch removed)
    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.onVideoSelected(uri, persistPermission = true)
        } else {
            pendingTabOnReady = null
        }
    }

    // Zero-permission SAF single-file picker for MP4 / MOV / WebM files on device storage
    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.onVideoSelected(uri, persistPermission = true)
        } else {
            pendingTabOnReady = null
        }
    }

    // Zero-permission SAF OpenDocument launcher for importing custom .cube 3D LUT files
    val cubeLutPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importCustomCubeLut(uri)
        }
    }

    // Zero-permission CreateDocument launcher for "Save As" and API < 29 fallback (supports MP4 & MKV)
    val createSaveDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { activityResult ->
        if (activityResult.resultCode == Activity.RESULT_OK) {
            activityResult.data?.data?.let { destUri ->
                viewModel.saveToDocumentUri(destUri)
            }
        }
    }

    val launchVideoSavePicker: (String, String) -> Unit = { suggestedName, mimeType ->
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType
            putExtra(Intent.EXTRA_TITLE, suggestedName)
        }
        createSaveDocumentLauncher.launch(intent)
    }

    // Zero-permission CreateDocument launcher for PNG frame fallback on API < 29
    val createPngDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { destUri ->
        if (destUri != null) {
            viewModel.extractFramePngToUri(destUri)
        }
    }

    // Zero-permission SAF CreateDocument launcher supporting dynamic MP4/MOV/WebM MIME types
    val createRemuxDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { activityResult ->
        if (activityResult.resultCode == Activity.RESULT_OK) {
            activityResult.data?.data?.let { destUri ->
                viewModel.saveRemuxToUri(destUri)
            }
        }
    }

    val launchRemuxSavePicker: (String, String) -> Unit = { suggestedName, mimeType ->
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType
            putExtra(Intent.EXTRA_TITLE, suggestedName)
        }
        createRemuxDocumentLauncher.launch(intent)
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is UiEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                is UiEvent.LaunchLegacySavePicker -> launchVideoSavePicker(event.suggestedName, event.mimeType)
                is UiEvent.LaunchLegacyPngSavePicker -> createPngDocumentLauncher.launch(event.suggestedName)
                is UiEvent.LaunchLegacyRemuxSavePicker -> launchRemuxSavePicker(event.suggestedName, event.mimeType)
            }
        }
    }

    val launchGalleryPicker: (EditToolTab?) -> Unit = { openTabAfterPick ->
        pendingTabOnReady = openTabAfterPick
        galleryPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
        )
    }

    val launchFileBrowser: () -> Unit = {
        pendingTabOnReady = null
        documentPickerLauncher.launch(
            arrayOf("video/mp4", "video/quicktime", "video/webm", "video/*")
        )
    }

    val shareFileAtUri: (android.net.Uri?, String, String) -> Unit = { shareUri, shareTitle, mimeType ->
        if (shareUri != null) {
            val chooserIntent = VideoStorageRepository.buildShareVideoChooserIntent(
                shareUri = shareUri,
                title = shareTitle,
                mimeType = mimeType
            )
            runCatching {
                context.startActivity(chooserIntent)
            }.onFailure {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("No compatible app found to share this video.")
                }
            }
        } else {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("Processed video file is no longer on device storage.")
            }
        }
    }

    Scaffold(
        containerColor = colors.void,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.navigationBarsPadding()
            )
        }
    ) { innerPadding ->
        val activeMetadataViewer = metadataViewerRequest
        if (activeMetadataViewer != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                VideoMetadataViewerScreen(
                    request = activeMetadataViewer,
                    powerProfile = configState.resolvePowerProfile(),
                    onBack = { metadataViewerRequest = null },
                    onCopyMessage = { msg ->
                        coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                )
            }
        } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.void)
                .drawBehind {
                    if (isDarkTheme && uiState !is EnhanceUiState.Empty) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(CapCutAqua.copy(alpha = 0.06f), Color.Transparent),
                                center = Offset(size.width * 0.5f, size.height * 0.02f),
                                radius = size.width * 0.85f
                            ),
                            radius = size.width * 0.85f,
                            center = Offset(size.width * 0.5f, size.height * 0.02f)
                        )
                    }
                }
                .padding(innerPadding)
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                val isExpandedLayout = maxWidth >= 840.dp
                val containerWidthPx = constraints.maxWidth.toFloat()
                val containerHeightPx = constraints.maxHeight.toFloat()
                val isUpscalingActive = uiState is EnhanceUiState.Processing ||
                    (uiState as? EnhanceUiState.BatchQueue)?.isRunning == true

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = if (isExpandedLayout) 1100.dp else 600.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        val currentUiState = uiState
                        val showExportOption = currentUiState is EnhanceUiState.Ready ||
                            (currentUiState is EnhanceUiState.BatchQueue && !currentUiState.isRunning)
                        StudioTopBar(
                            themeMode = themeMode,
                            showExportButton = showExportOption,
                            onToggleTheme = viewModel::toggleThemeMode,
                            onExportClick = {
                                when (val current = uiState) {
                                    is EnhanceUiState.Ready -> {
                                        exportDialogRequest = ExportDialogRequest(
                                            source = current.source,
                                            config = current.config,
                                            initialTarget = TargetResolution.RES_4K,
                                            confirmLabel = "Export"
                                        )
                                    }
                                    is EnhanceUiState.BatchQueue -> {
                                        if (!current.isRunning) {
                                            if (backgroundExportEnabled) ensureNotificationPermissionIfNeeded()
                                            viewModel.startBatchEnhancement(current.targetResolution)
                                        }
                                    }
                                    else -> Unit
                                }
                            }
                        )

                        when (val state = uiState) {
                            is EnhanceUiState.Empty -> {
                                EmptyStudioLanding(
                                    errorMessage = state.errorMessage,
                                    recentHistory = recentHistory,
                                    savedProjects = savedProjects,
                                    tempStorageStats = tempStorageStats,
                                    powerSaveActive = configState.powerSaveMode,
                                    onPickGallery = { launchGalleryPicker(null) },
                                    onBrowseFiles = { launchFileBrowser() },
                                    onQuickToolPick = { tab -> launchGalleryPicker(tab) },
                                    onQuickDeshakePick = {
                                        viewModel.setStabilizationMode(StabilizationMode.STANDARD)
                                        launchGalleryPicker(null)
                                    },
                                    onQuickDeblurPick = {
                                        viewModel.setDeblurMode(DeblurMode.BALANCED)
                                        launchGalleryPicker(null)
                                    },
                                    onOpenThermalSettings = {
                                        viewModel.refreshThermalSnapshot()
                                        showThermalSheet = true
                                    },
                                    onResumeSavedProject = viewModel::openSavedProject,
                                    onDeleteSavedProject = viewModel::deleteSavedProject,
                                    onClearTempStorage = viewModel::clearTempStorage,
                                    onRefreshTempStorage = viewModel::refreshTempStorageStats,
                                    onOpenHistoryEntry = viewModel::openHistoryEntry,
                                    onShareHistoryEntry = { entry ->
                                        shareFileAtUri(
                                            viewModel.getShareUriForFile(entry.processedFilePath),
                                            "${entry.title} (${entry.targetResolution.badge})",
                                            VideoStorageRepository.resolveVideoMimeType(entry.processedFilePath)
                                        )
                                    },
                                    onDeleteHistoryEntry = viewModel::deleteHistoryEntry,
                                    onCopyPathMessage = { msg ->
                                        coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                    },
                                    onViewAllHistory = {
                                        viewModel.refreshTempStorageStats()
                                        showHistorySheet = true
                                    }
                                )
                            }

                            is EnhanceUiState.Ready -> {
                                ReadyStudioContent(
                                    state = state,
                                    isExpandedLayout = isExpandedLayout,
                                    viewModel = viewModel,
                                    onBrowseAnother = { launchFileBrowser() },
                                    onOpenEditTool = { tab -> activeEditTab = tab },
                                    onOpenQuickPreview = { currentPosMs ->
                                        quickPreviewInitialMs = currentPosMs
                                    },
                                    onOpenExportConfig = { target ->
                                        exportDialogRequest = ExportDialogRequest(
                                            source = state.source,
                                            config = state.config,
                                            initialTarget = target,
                                            confirmLabel = "Export"
                                        )
                                    },
                                    onOpenMetadataViewer = {
                                        metadataViewerRequest = MetadataViewerRequest(
                                            originalUri = state.source.uri,
                                            originalName = state.source.displayName,
                                            originalSizeBytes = state.source.fileSizeBytes,
                                            enhancedFile = null
                                        )
                                    }
                                )
                            }

                            is EnhanceUiState.BatchQueue -> {
                                BatchQueueSection(
                                    state = state,
                                    onAddMoreVideos = { launchGalleryPicker(null) },
                                    onStartBatch = viewModel::startBatchEnhancement,
                                    onCancelBatch = viewModel::cancelBatchProcessing,
                                    onRetryFailed = viewModel::retryFailedBatchItems,
                                    onSaveAllToGallery = viewModel::saveAllCompletedBatchToGallery,
                                    onOpenCompletedItem = viewModel::openBatchResult,
                                    onRemoveItem = viewModel::removeBatchItem,
                                    onMoveItemUp = viewModel::moveBatchItemUp,
                                    onMoveItemDown = viewModel::moveBatchItemDown,
                                    onAutoSaveToggle = viewModel::setBatchAutoSave,
                                    onClearQueue = viewModel::clearBatchQueue,
                                    onStrengthChange = viewModel::updateStrength,
                                    onLanczosToggle = viewModel::setLanczosEnabled,
                                    onStabilizationChange = viewModel::setStabilizationMode,
                                    onDeblurChange = viewModel::setDeblurMode,
                                    onAutoUnsharpToggle = viewModel::setAutoUnsharpEnabled,
                                    onSharpenChange = viewModel::updateSharpen,
                                    onDenoiseChange = viewModel::updateDenoise,
                                    onContrastChange = viewModel::updateContrast,
                                    onSaturationChange = viewModel::updateSaturation,
                                    onBrightnessChange = viewModel::updateBrightness,
                                    onQualityChange = viewModel::setExportQuality,
                                    onPreserveAudioToggle = viewModel::setPreserveAudio,
                                    onResetFilters = viewModel::resetFilters
                                )
                            }

                            is EnhanceUiState.Processing -> {
                                ProcessingConsoleCard(
                                    state = state,
                                    onCancel = { viewModel.cancelProcessing() },
                                    backgroundExportEnabled = backgroundExportEnabled,
                                    onBackgroundExportToggle = { enabled ->
                                        if (enabled) ensureNotificationPermissionIfNeeded()
                                        viewModel.setBackgroundExportEnabled(enabled)
                                    },
                                    onMinimizeToBackground = {
                                        (context as? Activity)?.moveTaskToBack(true)
                                    }
                                )
                            }

                            is EnhanceUiState.Completed -> {
                                CompletedStudioSection(
                                    state = state,
                                    onSaveToGallery = { viewModel.saveToGallery() },
                                    onSaveToFolder = {
                                        val (suggestedName, mimeType) = viewModel.getSuggestedExportFileNameAndMime()
                                        launchVideoSavePicker(suggestedName, mimeType)
                                    },
                                    onShare = {
                                        shareFileAtUri(
                                            viewModel.getShareUri(),
                                            "${state.source.displayName} (${state.result.targetResolution.badge})",
                                            VideoStorageRepository.resolveVideoMimeType(state.result.outputFile.absolutePath)
                                        )
                                    },
                                    onExtractFramePng = { currentPosMs ->
                                        viewModel.resetFrameExportSession()
                                        frameExtractorInitialMs = currentPosMs
                                    },
                                    onOpenMetadataViewer = {
                                        metadataViewerRequest = MetadataViewerRequest(
                                            originalUri = if (state.result.originalAvailable) state.source.uri else null,
                                            originalName = state.source.displayName,
                                            originalSizeBytes = state.source.fileSizeBytes,
                                            enhancedFile = state.result.outputFile,
                                            enhancedBadge = state.result.targetResolution.badge
                                        )
                                    },
                                    onEnhanceAgain = { viewModel.returnToReady() },
                                    onPickNewVideo = { launchGalleryPicker(null) },
                                    onOpenExportConfig = if (state.result.originalAvailable) {
                                        {
                                            exportDialogRequest = ExportDialogRequest(
                                                source = state.source,
                                                config = state.result.appliedConfig,
                                                initialTarget = state.result.targetResolution,
                                                confirmLabel = "Re-Export"
                                            )
                                        }
                                    } else null,
                                    onBackToBatch = if (state.fromBatchQueue) {
                                        { viewModel.returnToBatchQueue() }
                                    } else null
                                )
                            }

                            is EnhanceUiState.Error -> {
                                ErrorDiagnosticCard(
                                    state = state,
                                    onRetry2K = { viewModel.startEnhancement(TargetResolution.RES_2K) },
                                    onBackToSettings = { viewModel.returnToReady() },
                                    onPickDifferentVideo = { launchGalleryPicker(null) }
                                )
                            }
                        }

                        Spacer(
                            modifier = Modifier.height(
                                if (isUpscalingActive && hudEnabled) {
                                    if (hudExpanded) 236.dp else 72.dp
                                } else {
                                    16.dp
                                }
                            )
                        )
                    }
                }

                // Real-time floating Hardware Telemetry HUD overlay during active upscaling
                AnimatedVisibility(
                    visible = isUpscalingActive && hudEnabled,
                    enter = fadeIn() + slideInVertically { it / 2 },
                    exit = fadeOut() + slideOutVertically { it / 2 },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    HardwareTelemetryHudOverlay(
                        telemetry = liveTelemetry,
                        history = telemetryHistory,
                        expanded = hudExpanded,
                        onToggleExpanded = viewModel::toggleHudExpanded,
                        onDismiss = { viewModel.setHudEnabled(false) },
                        containerWidthPx = containerWidthPx,
                        containerHeightPx = containerHeightPx
                    )
                }

                // Compact restore pill shown when user dismisses the HUD during upscaling
                AnimatedVisibility(
                    visible = isUpscalingActive && !hudEnabled,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    ShowTelemetryHudChip(
                        onClick = { viewModel.setHudEnabled(true) }
                    )
                }
            }
        }
        }
    }

    if (showThermalSheet) {
        ModalBottomSheet(
            onDismissRequest = { showThermalSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.panel,
            contentColor = colors.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Studio & Performance",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary
                )

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.card,
                    border = BorderStroke(1.dp, colors.border.copy(alpha = 0.7f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Appearance",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = "Switch between bright Day canvas and dark Night studio",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ThemeModeChoicePill(
                                label = "Day Mode",
                                icon = Icons.Rounded.LightMode,
                                selected = themeMode == AppThemeMode.DAY,
                                onClick = { viewModel.setThemeMode(AppThemeMode.DAY) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_theme_day")
                            )
                            ThemeModeChoicePill(
                                label = "Night Mode",
                                icon = Icons.Rounded.DarkMode,
                                selected = themeMode == AppThemeMode.NIGHT,
                                onClick = { viewModel.setThemeMode(AppThemeMode.NIGHT) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_theme_night")
                            )
                        }
                    }
                }

                ThermalLimitCard(
                    performanceMode = configState.performanceMode,
                    powerSaveMode = configState.powerSaveMode,
                    autoThermalGuard = configState.autoThermalGuard,
                    thermalSnapshot = liveThermal,
                    onPerformanceModeChange = viewModel::setPerformanceMode,
                    onPowerSaveModeToggle = viewModel::setPowerSaveMode,
                    onAutoThermalGuardToggle = viewModel::setAutoThermalGuard
                )
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showHistorySheet) {
        ModalBottomSheet(
            onDismissRequest = { showHistorySheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.panel,
            contentColor = colors.textPrimary
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MobileStorageAndDraftsCard(
                    storageStats = tempStorageStats,
                    onClearTempClick = viewModel::clearTempStorage,
                    onRefreshClick = viewModel::refreshTempStorageStats,
                    initiallyExpanded = true
                )
                SavedProjectDraftsSection(
                    projects = savedProjects,
                    maxVisible = 30,
                    onResumeProject = { project ->
                        showHistorySheet = false
                        viewModel.openSavedProject(project)
                    },
                    onDeleteProject = viewModel::deleteSavedProject
                )
                RecentHistorySection(
                    entries = recentHistory,
                    maxVisible = 25,
                    onOpenEntry = { entry ->
                        showHistorySheet = false
                        viewModel.openHistoryEntry(entry)
                    },
                    onShareEntry = { entry ->
                        shareFileAtUri(
                            viewModel.getShareUriForFile(entry.processedFilePath),
                            "${entry.title} (${entry.targetResolution.badge})",
                            VideoStorageRepository.resolveVideoMimeType(entry.processedFilePath)
                        )
                    },
                    onDeleteEntry = viewModel::deleteHistoryEntry,
                    onCopyPathMessage = { msg ->
                        coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                    },
                    onClearAllClick = { viewModel.clearAllHistory() }
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    val activeCompleted = uiState as? EnhanceUiState.Completed
    val initialExtractorMs = frameExtractorInitialMs
    if (activeCompleted != null && initialExtractorMs != null) {
        ModalBottomSheet(
            onDismissRequest = { frameExtractorInitialMs = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.panel,
            contentColor = colors.textPrimary
        ) {
            FrameExtractorSheetContent(
                result = activeCompleted.result,
                aspectRatio = activeCompleted.source.aspectRatio,
                initialTimestampMs = initialExtractorMs,
                isSavingFrame = frameExportState.isSaving,
                lastSavedFrame = frameExportState.lastSaved,
                savedFrameCount = frameExportState.savedCount,
                onSaveFramePng = viewModel::extractFramePngToGallery
            )
        }
    }

    val activeReady = uiState as? EnhanceUiState.Ready
    val openedEditTab = activeEditTab
    if (activeReady != null && openedEditTab != null) {
        ModalBottomSheet(
            onDismissRequest = { activeEditTab = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.panel,
            contentColor = colors.textPrimary
        ) {
            EditToolsSheetContent(
                source = activeReady.source,
                config = activeReady.config,
                remuxState = remuxState,
                customLuts = customLuts,
                initialTab = openedEditTab,
                onUpdateTrimRange = viewModel::updateTrimRange,
                onResetTrim = viewModel::resetTrimRange,
                onPlaybackSpeedChange = viewModel::updatePlaybackSpeed,
                onPreserveAudioPitchToggle = viewModel::setPreserveAudioPitch,
                onResetSpeed = viewModel::resetSpeedEdits,
                onSelectCropPreset = viewModel::selectCropPreset,
                onUpdateCropRect = viewModel::updateCropRect,
                onRotate90 = viewModel::rotate90Degrees,
                onToggleFlipH = viewModel::toggleFlipHorizontal,
                onToggleFlipV = viewModel::toggleFlipVertical,
                onResetGeometry = viewModel::resetGeometryEdits,
                onBrightnessChange = viewModel::updateBrightness,
                onContrastChange = viewModel::updateContrast,
                onSaturationChange = viewModel::updateSaturation,
                onWarmthChange = viewModel::updateWarmth,
                onSelectCinemaLut = viewModel::selectCinemaLut,
                onSelectCustomLut = viewModel::selectCustomCinemaLut,
                onImportCubeLut = { cubeLutPickerLauncher.launch(arrayOf("*/*")) },
                onSaveCustomLut = { name, params, editingId ->
                    viewModel.saveCustomLutPreset(name, params, editingId)
                },
                onDeleteCustomLut = viewModel::deleteCustomLutPreset,
                onCinemaLutIntensityChange = viewModel::updateCinemaLutIntensity,
                onApplyColorGradingPreset = viewModel::applyColorGradingPreset,
                onResetColors = viewModel::resetColorEdits,
                onPreserveAudioToggle = viewModel::setPreserveAudio,
                onAudioGainChange = viewModel::updateAudioGainDb,
                onAudioNormalizationChange = viewModel::setAudioNormalization,
                onAudioDenoiseChange = viewModel::setAudioDenoiseMode,
                onVocalClarityChange = viewModel::setVocalClarityMode,
                onApplyAudioCleanupPreset = viewModel::applyAudioCleanupPreset,
                onResetAudio = viewModel::resetAudioEdits,
                onUpdateMetadata = viewModel::updateMetadataEdit,
                onInspectForRemux = viewModel::inspectSourceForRemux,
                onSelectRemuxTarget = viewModel::selectRemuxTarget,
                onRemuxIncludeAudioToggle = viewModel::setRemuxIncludeAudio,
                onRemuxApplyTrimToggle = viewModel::setRemuxApplyTrim,
                onStartRemux = viewModel::startContainerRemux,
                onCancelRemux = viewModel::cancelContainerRemux,
                onSaveRemuxToGallery = viewModel::saveRemuxToGallery,
                onSaveRemuxAs = {
                    viewModel.getSuggestedRemuxFileNameAndMime()?.let { (name, mime) ->
                        launchRemuxSavePicker(name, mime)
                    }
                },
                onShareRemux = {
                    val sharePair = viewModel.getRemuxShareUriAndMime()
                    if (sharePair != null) {
                        val (shareUri, mime) = sharePair
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = mime
                            putExtra(Intent.EXTRA_STREAM, shareUri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(intent, "Share Converted Video"))
                    } else {
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar("Converted video file is no longer available.")
                        }
                    }
                },
                onDone = { activeEditTab = null }
            )
        }
    }

    val previewTimestampMs = quickPreviewInitialMs
    if (activeReady != null && previewTimestampMs != null) {
        ModalBottomSheet(
            onDismissRequest = { quickPreviewInitialMs = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.panel,
            contentColor = colors.textPrimary
        ) {
            QuickPreviewSheetContent(
                source = activeReady.source,
                config = activeReady.config,
                initialTimestampMs = previewTimestampMs,
                onDismiss = { quickPreviewInitialMs = null },
                onStartEnhance = { target ->
                    quickPreviewInitialMs = null
                    exportDialogRequest = ExportDialogRequest(
                        source = activeReady.source,
                        config = activeReady.config,
                        initialTarget = target,
                        confirmLabel = "Export"
                    )
                },
                onTemporalDenoiseChange = viewModel::updateTemporalDenoise,
                onTemporalDenoisePreviewToggle = viewModel::setTemporalDenoisePreviewEnabled
            )
        }
    }

    val activeExportDialog = exportDialogRequest
    if (activeExportDialog != null) {
        ExportConfigDialog(
            source = activeExportDialog.source,
            initialConfig = activeExportDialog.config,
            initialTarget = activeExportDialog.initialTarget,
            confirmButtonLabel = activeExportDialog.confirmLabel,
            onDismiss = { exportDialogRequest = null },
            onConfirmExport = { target, bitrateMbps, audioCodec, containerFormat, hardwareMode, targetFrameRate, interpolationMode, videoCodec ->
                exportDialogRequest = null
                if (backgroundExportEnabled) ensureNotificationPermissionIfNeeded()
                viewModel.applyExportConfigAndStart(
                    target = target,
                    customBitrateMbps = bitrateMbps,
                    audioCodec = audioCodec,
                    containerFormat = containerFormat,
                    hardwareMode = hardwareMode,
                    targetFrameRate = targetFrameRate,
                    frameInterpolationMode = interpolationMode,
                    videoCodec = videoCodec
                )
            }
        )
    }
}

private data class ExportDialogRequest(
    val source: VideoMetadata,
    val config: com.example.model.EnhancementConfig,
    val initialTarget: TargetResolution,
    val confirmLabel: String = "Export"
)

@Composable
private fun ThemeModeChoicePill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    val containerColor = if (selected) colors.accentCyan.copy(alpha = 0.16f) else colors.panel
    val borderColor = if (selected) colors.accentCyan else colors.border
    val contentColor = if (selected) colors.accentCyan else colors.textSecondary

    Row(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .background(containerColor)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) colors.textPrimary else colors.textSecondary,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun StudioTopBar(
    themeMode: AppThemeMode,
    showExportButton: Boolean,
    onToggleTheme: () -> Unit,
    onExportClick: () -> Unit
) {
    val colors = StudioTheme.colors
    val isDark = StudioTheme.isDark
    val primaryInk = colors.textPrimary
    val iconTint = colors.textPrimary

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.card)
                    .border(
                        width = 1.dp,
                        color = if (isDark) CapCutAqua.copy(alpha = 0.7f) else colors.border,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .testTag("app_brand_logo"),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_ultra_enhance_logo_1795974202195),
                    contentDescription = "4K Ultra Enhance brand logo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Text(
                text = "4K Ultra Enhance",
                style = MaterialTheme.typography.titleMedium,
                color = primaryInk,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = onToggleTheme,
                modifier = Modifier.testTag("top_theme_toggle_button")
            ) {
                Icon(
                    imageVector = if (themeMode == AppThemeMode.NIGHT) {
                        Icons.Rounded.LightMode
                    } else {
                        Icons.Rounded.DarkMode
                    },
                    contentDescription = if (themeMode == AppThemeMode.NIGHT) {
                        "Switch to Day Mode"
                    } else {
                        "Switch to Night Mode"
                    },
                    tint = if (themeMode == AppThemeMode.NIGHT) colors.warning else iconTint,
                    modifier = Modifier.size(22.dp)
                )
            }

            if (showExportButton) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Brush.horizontalGradient(listOf(CapCutAqua, CapCutMint)))
                        .clickable(onClick = onExportClick)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("top_export_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Export",
                        style = MaterialTheme.typography.labelLarge,
                        color = CapCutDarkInk,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyStudioLanding(
    errorMessage: String?,
    recentHistory: List<EnhancedHistoryEntity>,
    savedProjects: List<SavedProjectRecord>,
    tempStorageStats: MobileTempStorageStats,
    powerSaveActive: Boolean,
    onPickGallery: () -> Unit,
    onBrowseFiles: () -> Unit,
    onQuickToolPick: (EditToolTab) -> Unit,
    onQuickDeshakePick: () -> Unit,
    onQuickDeblurPick: () -> Unit,
    onOpenThermalSettings: () -> Unit,
    onResumeSavedProject: (SavedProjectRecord) -> Unit,
    onDeleteSavedProject: (SavedProjectRecord) -> Unit,
    onClearTempStorage: () -> Unit,
    onRefreshTempStorage: () -> Unit = {},
    onOpenHistoryEntry: (EnhancedHistoryEntity) -> Unit,
    onShareHistoryEntry: (EnhancedHistoryEntity) -> Unit,
    onDeleteHistoryEntry: (EnhancedHistoryEntity) -> Unit,
    onCopyPathMessage: (String) -> Unit,
    onViewAllHistory: () -> Unit
) {
    val colors = StudioTheme.colors
    val isDark = StudioTheme.isDark
    val primaryInk = colors.textPrimary
    val secondaryInk = colors.textSecondary
    val heroGlowBrush = if (isDark) {
        Brush.linearGradient(
            colors = listOf(
                Color(0xFF1F1610),
                Color(0xFF13151B),
                Color(0xFF0E1015)
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                Color(0xFF241B14),
                Color(0xFF1A1D24),
                Color(0xFF14161B)
            )
        )
    }
    val amberCtaBrush = Brush.horizontalGradient(
        colors = listOf(CapCutAqua, CapCutMint)
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        if (errorMessage != null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.errorContainer,
                border = BorderStroke(1.dp, colors.error.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = "File error",
                        tint = colors.error,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = primaryInk
                    )
                }
            }
        }

        // Cinema Pro Architectural Hero Workspace (No BG image, No Batch button)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(heroGlowBrush)
                .border(
                    width = 1.dp,
                    color = if (isDark) CapCutAqua.copy(alpha = 0.35f) else Color(0xFF3A2D22),
                    shape = RoundedCornerShape(24.dp)
                )
        ) {
            // Subtle architectural film-gate corner ticks + diagonal studio sheen
            Canvas(modifier = Modifier.matchParentSize()) {
                val strokeW = 1.5.dp.toPx()
                val tick = 16.dp.toPx()
                val inset = 14.dp.toPx()
                val cornerColor = StudioAmber.copy(alpha = 0.42f)

                // Top-left gate tick
                drawLine(cornerColor, Offset(inset, inset), Offset(inset + tick, inset), strokeWidth = strokeW, cap = StrokeCap.Round)
                drawLine(cornerColor, Offset(inset, inset), Offset(inset, inset + tick), strokeWidth = strokeW, cap = StrokeCap.Round)
                // Top-right gate tick
                drawLine(cornerColor, Offset(size.width - inset, inset), Offset(size.width - inset - tick, inset), strokeWidth = strokeW, cap = StrokeCap.Round)
                drawLine(cornerColor, Offset(size.width - inset, inset), Offset(size.width - inset, inset + tick), strokeWidth = strokeW, cap = StrokeCap.Round)
                // Bottom-left gate tick
                drawLine(cornerColor, Offset(inset, size.height - inset), Offset(inset + tick, size.height - inset), strokeWidth = strokeW, cap = StrokeCap.Round)
                drawLine(cornerColor, Offset(inset, size.height - inset), Offset(inset, size.height - inset - tick), strokeWidth = strokeW, cap = StrokeCap.Round)
                // Bottom-right gate tick
                drawLine(cornerColor, Offset(size.width - inset, size.height - inset), Offset(size.width - inset - tick, size.height - inset), strokeWidth = strokeW, cap = StrokeCap.Round)
                drawLine(cornerColor, Offset(size.width - inset, size.height - inset), Offset(size.width - inset, size.height - inset - tick), strokeWidth = strokeW, cap = StrokeCap.Round)

                // Subtle warm corner radiance
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(StudioAmber.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width * 0.88f, size.height * 0.18f),
                        radius = size.width * 0.55f
                    ),
                    center = Offset(size.width * 0.88f, size.height * 0.18f),
                    radius = size.width * 0.55f
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(CapCutAqua.copy(alpha = 0.14f))
                            .border(1.dp, CapCutAqua.copy(alpha = 0.4f), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(CapCutMint)
                        )
                        Text(
                            text = "OFFLINE 2K / 4K  •  3D LUT SUITE",
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            letterSpacing = 0.8.sp,
                            color = CapCutMint,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Text(
                        text = "Cinema Color &\nUpscale Studio",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color(0xFFF6F7FA),
                        fontWeight = FontWeight.Bold,
                        lineHeight = 33.sp
                    )
                    Text(
                        text = "Grade with custom 3D LUTs, inspect live RGB scopes, and master up to 4K 120 FPS offline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF9BA3B4),
                        lineHeight = 19.sp
                    )
                }

                // Dual Action Row: Bold Amber "New Video" + Sleek "Browse Files"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1.38f)
                            .minimumInteractiveComponentSize()
                            .height(54.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(amberCtaBrush)
                            .clickable(onClick = onPickGallery)
                            .padding(horizontal = 16.dp)
                            .testTag("pick_from_gallery_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(CapCutDarkInk),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Pick video from gallery",
                                tint = CapCutMint,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "New Video",
                            style = MaterialTheme.typography.titleSmall,
                            fontSize = 15.sp,
                            color = CapCutDarkInk,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .height(54.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF1F2530))
                            .border(1.dp, Color(0xFF333B4B), RoundedCornerShape(16.dp))
                            .clickable(onClick = onBrowseFiles)
                            .padding(horizontal = 12.dp)
                            .testTag("browse_storage_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = "Browse device files",
                            tint = Color(0xFFF6F7FA),
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(7.dp))
                        Text(
                            text = "Browse",
                            style = MaterialTheme.typography.titleSmall,
                            fontSize = 14.sp,
                            color = Color(0xFFF6F7FA),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Studio Tools 2x4 Deck — Featuring LUTs prominently
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Studio Tools",
                    style = MaterialTheme.typography.titleMedium,
                    color = primaryInk,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Tap to open clip",
                    style = MaterialTheme.typography.labelSmall,
                    color = secondaryInk
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CapCutQuickToolTile(
                    icon = Icons.Rounded.MovieFilter,
                    label = "LUTs",
                    badgeText = "PRO",
                    featured = true,
                    onClick = { onQuickToolPick(EditToolTab.LUT) },
                    testTag = "home_tool_lut",
                    modifier = Modifier.weight(1f)
                )
                CapCutQuickToolTile(
                    icon = Icons.Rounded.ContentCut,
                    label = "Trim",
                    onClick = { onQuickToolPick(EditToolTab.TRIM) },
                    testTag = "home_tool_trim",
                    modifier = Modifier.weight(1f)
                )
                CapCutQuickToolTile(
                    icon = Icons.Rounded.Speed,
                    label = "Speed",
                    onClick = { onQuickToolPick(EditToolTab.SPEED) },
                    testTag = "home_tool_speed",
                    modifier = Modifier.weight(1f)
                )
                CapCutQuickToolTile(
                    icon = Icons.Rounded.Tune,
                    label = "Adjust",
                    onClick = { onQuickToolPick(EditToolTab.ADJUST) },
                    testTag = "home_tool_adjust",
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CapCutQuickToolTile(
                    icon = Icons.Rounded.Crop,
                    label = "Crop",
                    onClick = { onQuickToolPick(EditToolTab.CROP) },
                    testTag = "home_tool_crop",
                    modifier = Modifier.weight(1f)
                )
                CapCutQuickToolTile(
                    icon = Icons.Rounded.AutoFixHigh,
                    label = "Deshake",
                    onClick = onQuickDeshakePick,
                    testTag = "home_tool_deshake",
                    modifier = Modifier.weight(1f)
                )
                CapCutQuickToolTile(
                    icon = Icons.Rounded.BlurOff,
                    label = "De-Blur",
                    onClick = onQuickDeblurPick,
                    testTag = "home_tool_deblur",
                    modifier = Modifier.weight(1f)
                )
                CapCutQuickToolTile(
                    icon = Icons.Rounded.SwapHoriz,
                    label = "Convert",
                    onClick = { onQuickToolPick(EditToolTab.CONVERT) },
                    testTag = "home_tool_convert",
                    modifier = Modifier.weight(1f)
                )
            }

            // Sleek compact Power Save & Thermal status row (reachable with top bar icon hidden)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.panel)
                    .border(
                        width = 1.dp,
                        color = if (powerSaveActive) colors.accentCyan.copy(alpha = 0.55f) else colors.border,
                        shape = RoundedCornerShape(14.dp)
                    )
                    .clickable(onClick = onOpenThermalSettings)
                    .padding(horizontal = 14.dp, vertical = 11.dp)
                    .testTag("home_tool_power_save"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(
                                if (powerSaveActive) colors.accentCyan.copy(alpha = 0.16f) else colors.card
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BatterySaver,
                            contentDescription = "Power save and thermal settings",
                            tint = if (powerSaveActive) colors.accentCyan else primaryInk,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "Power Save & Thermal",
                            style = MaterialTheme.typography.labelLarge,
                            color = primaryInk,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Text(
                            text = if (powerSaveActive) {
                                "Cool eco throttle active for longer 4K renders"
                            } else {
                                "Full GPU speed • Tap to manage thermal limits"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = secondaryInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (powerSaveActive) colors.accentCyan else colors.elevated
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (powerSaveActive) "ON" else "AUTO",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (powerSaveActive) CapCutDarkInk else colors.textSecondary
                    )
                }
            }
        }

        // Projects Section with Cinema-Gate Empty State
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Projects",
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 18.sp,
                    color = primaryInk,
                    fontWeight = FontWeight.Bold
                )
                IconButton(
                    onClick = onViewAllHistory,
                    modifier = Modifier.testTag("home_projects_manage_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                        contentDescription = "Manage enhanced projects",
                        tint = primaryInk,
                        modifier = Modifier.size(23.dp)
                    )
                }
            }

            MobileStorageAndDraftsCard(
                storageStats = tempStorageStats,
                onClearTempClick = onClearTempStorage,
                onRefreshClick = onRefreshTempStorage
            )

            SavedProjectDraftsSection(
                projects = savedProjects,
                maxVisible = 3,
                onResumeProject = onResumeSavedProject,
                onDeleteProject = onDeleteSavedProject
            )

            if (recentHistory.isEmpty() && savedProjects.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(colors.panel.copy(alpha = 0.7f))
                        .drawBehind {
                            drawRoundRect(
                                color = colors.border,
                                cornerRadius = CornerRadius(20.dp.toPx(), 20.dp.toPx()),
                                style = Stroke(
                                    width = 1.2.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
                                )
                            )
                        }
                        .clickable(onClick = onPickGallery)
                        .padding(vertical = 28.dp, horizontal = 20.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        EmptyProjectsCameraScissorsArt(modifier = Modifier.size(64.dp))
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "No rendered projects yet",
                                style = MaterialTheme.typography.titleSmall,
                                color = primaryInk,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Import a clip to grade with LUTs and export in 2K or 4K.",
                                style = MaterialTheme.typography.bodySmall,
                                color = secondaryInk,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else if (recentHistory.isNotEmpty()) {
                RecentHistorySection(
                    entries = recentHistory,
                    maxVisible = 3,
                    onOpenEntry = onOpenHistoryEntry,
                    onShareEntry = onShareHistoryEntry,
                    onDeleteEntry = onDeleteHistoryEntry,
                    onCopyPathMessage = onCopyPathMessage,
                    onViewAllClick = onViewAllHistory,
                    showHeader = false
                )
            }
        }
    }
}

@Composable
private fun CapCutQuickToolTile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    badgeText: String? = null,
    featured: Boolean = false
) {
    val colors = StudioTheme.colors
    val cardShape = RoundedCornerShape(16.dp)
    val tileBg = if (featured) {
        Brush.verticalGradient(
            listOf(colors.accentCyan.copy(alpha = 0.22f), colors.card)
        )
    } else {
        Brush.verticalGradient(listOf(colors.card, colors.card))
    }
    Column(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(cardShape)
            .clickable(onClick = onClick)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .clip(cardShape)
                .background(tileBg)
                .border(
                    width = if (featured) 1.2.dp else 1.dp,
                    color = if (featured) {
                        colors.accentCyan.copy(alpha = 0.65f)
                    } else {
                        colors.border.copy(alpha = if (StudioTheme.isDark) 0.7f else 0.55f)
                    },
                    shape = cardShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (featured) colors.accentCyan else colors.textPrimary,
                modifier = Modifier.size(23.dp)
            )
            if (badgeText != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .clip(RoundedCornerShape(bottomStart = 8.dp, topEnd = 12.dp))
                        .background(Brush.horizontalGradient(listOf(CapCutAqua, CapCutMint)))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badgeText,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = CapCutDarkInk
                    )
                }
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.5.sp,
            color = if (featured) colors.accentCyan else colors.textPrimary,
            fontWeight = if (featured) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun EmptyProjectsCameraScissorsArt(
    modifier: Modifier = Modifier
) {
    val colors = StudioTheme.colors
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val frameLeft = w * 0.1f
            val frameTop = h * 0.18f
            val frameW = w * 0.8f
            val frameH = h * 0.6f

            // Rounded cinema frame outline
            drawRoundRect(
                color = colors.accentCyan.copy(alpha = 0.65f),
                topLeft = Offset(frameLeft, frameTop),
                size = Size(frameW, frameH),
                cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Warm play triangle inside frame
            val triCenterX = frameLeft + frameW * 0.5f
            val triCenterY = frameTop + frameH * 0.5f
            val triSize = w * 0.12f
            val playPath = Path().apply {
                moveTo(triCenterX - triSize * 0.55f, triCenterY - triSize * 0.75f)
                lineTo(triCenterX + triSize * 0.85f, triCenterY)
                lineTo(triCenterX - triSize * 0.55f, triCenterY + triSize * 0.75f)
                close()
            }
            drawPath(path = playPath, color = colors.accentCyan.copy(alpha = 0.25f))

            // Corner punch-out behind film badge
            drawCircle(
                color = colors.panel,
                radius = w * 0.19f,
                center = Offset(w * 0.78f, h * 0.74f)
            )
        }
        Icon(
            imageVector = Icons.Rounded.MovieFilter,
            contentDescription = "No projects yet",
            tint = colors.accentCyan,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 5.dp, bottom = 5.dp)
                .size(21.dp)
        )
    }
}

@Composable
private fun ReadyStudioContent(
    state: EnhanceUiState.Ready,
    isExpandedLayout: Boolean,
    viewModel: EnhanceViewModel,
    onBrowseAnother: () -> Unit,
    onOpenEditTool: (EditToolTab) -> Unit,
    onOpenQuickPreview: (Long) -> Unit,
    onOpenExportConfig: (TargetResolution) -> Unit,
    onOpenMetadataViewer: () -> Unit
) {
    val colors = StudioTheme.colors
    val source = state.source
    var previewPlayheadMs by remember(source.uri) { mutableLongStateOf(0L) }

    val leftPane: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.inlineNotice != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.card,
                    border = BorderStroke(1.dp, colors.accentBlue.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "Notice",
                            tint = colors.accentBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = state.inlineNotice,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textPrimary
                        )
                    }
                }
            }

            SingleVideoPreviewCard(
                videoUri = source.uri,
                aspectRatio = source.aspectRatio,
                badgeLabel = source.formatLabel,
                badgeColor = colors.accentCyan,
                onPositionChanged = { previewPlayheadMs = it }
            )

            val hasTrim = state.config.trimRange.isTrimmed(source.durationMs)
            val hasSpeed = state.config.hasSpeedEdits
            CompactMetadataBar(
                source = source,
                adjustedDurationMs = if (hasTrim || hasSpeed) {
                    state.config.computeOutputDurationMs(source.durationMs)
                } else null,
                speedLabel = if (hasSpeed) {
                    com.example.model.EnhancementConfig.formatSpeedLabel(state.config.effectivePlaybackSpeed)
                } else null,
                onBrowseAnother = onBrowseAnother,
                onInspectMetadata = onOpenMetadataViewer
            )

            // Floating Cinema Edit Dock: LUT | Trim | Speed | Crop | Adjust | Audio | Tags | Convert
            QuickEditToolsBar(
                config = state.config,
                onOpenTab = onOpenEditTool
            )

            source.warningMessage?.let { warn ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.warningContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, colors.warning.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = "Large file warning",
                            tint = colors.warning,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = warn,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textPrimary
                        )
                    }
                }
            }
        }
    }

    val rightPane: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            EnhanceActionButtonsSection(
                source = source,
                config = state.config,
                onHardwareModeChange = viewModel::setHardwareMode,
                onTargetFrameRateChange = viewModel::setTargetFrameRate,
                onFrameInterpolationModeChange = viewModel::setFrameInterpolationMode,
                onEnhance2K = { onOpenExportConfig(TargetResolution.RES_2K) },
                onEnhance4K = { onOpenExportConfig(TargetResolution.RES_4K) }
            )

            QuickPreviewLaunchCard(
                config = state.config,
                onClick = { onOpenQuickPreview(previewPlayheadMs) }
            )

            EnhancementTuningPanel(
                config = state.config,
                hasAudio = source.hasAudio,
                clarityState = state.clarityState,
                onStrengthChange = viewModel::updateStrength,
                onLanczosToggle = viewModel::setLanczosEnabled,
                onStabilizationChange = viewModel::setStabilizationMode,
                onDeblurChange = viewModel::setDeblurMode,
                onAutoUnsharpToggle = viewModel::setAutoUnsharpEnabled,
                onReanalyzeClarity = viewModel::reanalyzeFrameClarity,
                onSharpenChange = viewModel::updateSharpen,
                onDenoiseChange = viewModel::updateDenoise,
                onTemporalDenoiseChange = viewModel::updateTemporalDenoise,
                onTemporalDenoisePreviewToggle = viewModel::setTemporalDenoisePreviewEnabled,
                onApplyPresetProfile = viewModel::applyEnhancementProfile,
                onApplyColorGradingPreset = viewModel::applyColorGradingPreset,
                onContrastChange = viewModel::updateContrast,
                onSaturationChange = viewModel::updateSaturation,
                onBrightnessChange = viewModel::updateBrightness,
                onQualityChange = viewModel::setExportQuality,
                onPreserveAudioToggle = viewModel::setPreserveAudio,
                onAudioDenoiseChange = viewModel::setAudioDenoiseMode,
                onAudioNormalizationChange = viewModel::setAudioNormalization,
                onApplyAudioCleanupPreset = viewModel::applyAudioCleanupPreset,
                onOpenAudioEditor = { onOpenEditTool(EditToolTab.AUDIO) },
                onReset = viewModel::resetFilters
            )
        }
    }

    if (isExpandedLayout) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(modifier = Modifier.weight(1.05f)) { leftPane() }
            Box(modifier = Modifier.weight(0.95f)) { rightPane() }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            leftPane()
            rightPane()
        }
    }
}

@Composable
private fun CompactMetadataBar(
    source: VideoMetadata,
    adjustedDurationMs: Long?,
    speedLabel: String?,
    onBrowseAnother: () -> Unit,
    onInspectMetadata: () -> Unit
) {
    val colors = StudioTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.panel)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = source.displayName,
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val durationText = when {
                adjustedDurationMs != null && speedLabel != null ->
                    "${VideoMetadataExtractor.formatDuration(adjustedDurationMs)} ($speedLabel)"
                adjustedDurationMs != null ->
                    "Trim ${VideoMetadataExtractor.formatDuration(adjustedDurationMs)}"
                else ->
                    VideoMetadataExtractor.formatDuration(source.durationMs)
            }
            Text(
                text = "${source.resolutionText}  •  ${VideoMetadataExtractor.formatFileSize(source.fileSizeBytes)}  •  $durationText",
                style = MaterialTheme.typography.bodySmall,
                color = if (adjustedDurationMs != null) colors.accentCyan else colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.elevated)
                    .clickable(onClick = onInspectMetadata)
                    .padding(horizontal = 10.dp, vertical = 7.dp)
                    .testTag("ready_open_metadata_viewer_button"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Info",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.accentCyan
                )
            }
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.elevated)
                    .clickable(onClick = onBrowseAnother)
                    .padding(horizontal = 10.dp, vertical = 7.dp)
                    .testTag("metadata_browse_files_button"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Replace",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textPrimary
                )
            }
        }
    }
}
