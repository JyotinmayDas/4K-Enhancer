package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.CustomLutRepository
import com.example.data.local.EnhancedHistoryEntity
import com.example.data.local.EnhancedHistoryRepository
import com.example.data.local.ProjectHistoryStore
import com.example.data.local.ProjectStatus
import com.example.data.local.SavedProjectRecord
import com.example.engine.ContainerRemuxer
import com.example.engine.ExtractedFrameInfo
import com.example.engine.FrameClarityAnalyzer
import com.example.engine.HardwareTelemetryMonitor
import com.example.engine.MobileTempStorageManager
import com.example.engine.MobileTempStorageStats
import com.example.engine.ThermalMonitor
import com.example.engine.VideoEnhancerEngine
import com.example.engine.VideoFrameExporter
import com.example.engine.VideoMetadataExtractor
import com.example.engine.VideoStorageRepository
import com.example.service.VideoExportForegroundService
import android.os.SystemClock
import com.example.model.AppThemeMode
import com.example.model.AudioDenoiseMode
import com.example.model.AudioNormalizationMode
import com.example.model.VocalClarityMode
import com.example.model.BatchItemStatus
import com.example.model.BatchQueueItem
import com.example.model.CinemaLutEngine
import com.example.model.CinemaLutParams
import com.example.model.CinemaLutPreset
import com.example.model.ClarityAnalysisState
import com.example.model.ColorGradingPreset
import com.example.model.ContainerRemuxUiState
import com.example.model.CropPreset
import com.example.model.CropRect
import com.example.model.CustomCinemaLutPreset
import com.example.model.DeblurMode
import com.example.model.EnhanceUiState
import com.example.model.EnhancedVideoResult
import com.example.model.EnhancementConfig
import com.example.model.EnhancementPresetProfile
import com.example.model.ExportAudioCodec
import com.example.model.ExportContainerFormat
import com.example.model.ExportVideoCodec
import com.example.model.ExportFrameRate
import com.example.model.FrameInterpolationMode
import com.example.model.ExportQuality
import com.example.model.HardwareTelemetryHistory
import com.example.model.HardwareTelemetryMath
import com.example.model.HardwareTelemetrySnapshot
import com.example.model.OfflineHardwareMode
import com.example.model.PerformanceMode
import com.example.model.StabilizationMode
import com.example.model.TargetResolution
import com.example.model.ThermalSnapshot
import com.example.model.TrimRange
import com.example.model.VideoContainerFormat
import com.example.model.VideoMetadata
import com.example.model.VideoMetadataEdit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

data class FrameExportUiState(
    val isSaving: Boolean = false,
    val lastSaved: ExtractedFrameInfo? = null,
    val savedCount: Int = 0
)

sealed interface UiEvent {
    data class ShowMessage(val message: String) : UiEvent
    data class LaunchLegacySavePicker(val suggestedName: String, val mimeType: String = "video/mp4") : UiEvent
    data class LaunchLegacyPngSavePicker(val suggestedName: String) : UiEvent
    data class LaunchLegacyRemuxSavePicker(val suggestedName: String, val mimeType: String) : UiEvent
}

class EnhanceViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val thermalMonitor = ThermalMonitor(application.applicationContext)
    private val telemetryMonitor = HardwareTelemetryMonitor(application.applicationContext)
    private val engine = VideoEnhancerEngine(application.applicationContext)
    private val historyRepository = EnhancedHistoryRepository(
        context = application.applicationContext,
        dao = AppDatabase.getInstance(application.applicationContext).enhancedHistoryDao()
    )
    private val customLutRepository = CustomLutRepository(application.applicationContext)
    private val projectHistoryStore = ProjectHistoryStore(application.applicationContext)

    private var currentConfig: EnhancementConfig = loadInitialConfig()
    private var currentSource: VideoMetadata? = null
    private var currentClarityState: ClarityAnalysisState = ClarityAnalysisState.Idle
    private var clarityAnalysisJob: Job? = null
    private var remuxJob: Job? = null
    private var batchJob: Job? = null
    private var telemetryPollingJob: Job? = null
    private var draftSaveJob: Job? = null
    private var lastNotificationProgressPercent: Int = -1
    private var lastNotificationUpdateMs: Long = 0L
    private var savedBatchState: EnhanceUiState.BatchQueue? = null
    private var activeBatchOpenedItemId: String? = null
    private var batchAutoSaveEnabled: Boolean = prefs.getBoolean(KEY_BATCH_AUTO_SAVE, true)

    private val _uiState = MutableStateFlow<EnhanceUiState>(EnhanceUiState.Empty())
    val uiState: StateFlow<EnhanceUiState> = _uiState.asStateFlow()

    private val _configState = MutableStateFlow(currentConfig)
    val configState: StateFlow<EnhancementConfig> = _configState.asStateFlow()

    private val _customLuts = MutableStateFlow(customLutRepository.loadAll())
    val customLuts: StateFlow<List<CustomCinemaLutPreset>> = _customLuts.asStateFlow()

    private val _savedProjects = MutableStateFlow(projectHistoryStore.loadAll())
    val savedProjects: StateFlow<List<SavedProjectRecord>> = _savedProjects.asStateFlow()

    private val _tempStorageStats = MutableStateFlow(MobileTempStorageStats())
    val tempStorageStats: StateFlow<MobileTempStorageStats> = _tempStorageStats.asStateFlow()

    private val _backgroundExportEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_BACKGROUND_EXPORT_ENABLED, true)
    )
    val backgroundExportEnabled: StateFlow<Boolean> = _backgroundExportEnabled.asStateFlow()

    private val _themeMode = MutableStateFlow(loadInitialThemeMode())
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    private val _liveThermal = MutableStateFlow(
        thermalMonitor.readSnapshot(
            mode = currentConfig.performanceMode,
            autoThermalGuard = currentConfig.autoThermalGuard,
            powerSaveMode = currentConfig.powerSaveMode
        )
    )
    val liveThermal: StateFlow<ThermalSnapshot> = _liveThermal.asStateFlow()

    private val _liveTelemetry = MutableStateFlow(HardwareTelemetrySnapshot())
    val liveTelemetry: StateFlow<HardwareTelemetrySnapshot> = _liveTelemetry.asStateFlow()

    private val _telemetryHistory = MutableStateFlow(HardwareTelemetryHistory())
    val telemetryHistory: StateFlow<HardwareTelemetryHistory> = _telemetryHistory.asStateFlow()

    private val _hudEnabled = MutableStateFlow(prefs.getBoolean(KEY_HUD_ENABLED, true))
    val hudEnabled: StateFlow<Boolean> = _hudEnabled.asStateFlow()

    private val _hudExpanded = MutableStateFlow(prefs.getBoolean(KEY_HUD_EXPANDED, true))
    val hudExpanded: StateFlow<Boolean> = _hudExpanded.asStateFlow()

    private val _frameExportState = MutableStateFlow(FrameExportUiState())
    val frameExportState: StateFlow<FrameExportUiState> = _frameExportState.asStateFlow()

    private val _remuxState = MutableStateFlow(ContainerRemuxUiState())
    val remuxState: StateFlow<ContainerRemuxUiState> = _remuxState.asStateFlow()

    private var pendingLegacyPngTimestampMs: Long = 0L

    val recentHistory: StateFlow<List<EnhancedHistoryEntity>> = historyRepository.recentHistory
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    init {
        VideoExportForegroundService.setCancelHandler {
            viewModelScope.launch(Dispatchers.Main) {
                cancelProcessing()
            }
        }
        refreshTempStorageStats()
    }

    private fun loadInitialThemeMode(): AppThemeMode {
        val savedName = prefs.getString(KEY_THEME_MODE, AppThemeMode.DAY.name)
        return AppThemeMode.entries.firstOrNull { it.name == savedName } ?: AppThemeMode.DAY
    }

    fun setThemeMode(mode: AppThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _themeMode.value = mode
    }

    fun toggleThemeMode() {
        val next = if (_themeMode.value == AppThemeMode.DAY) AppThemeMode.NIGHT else AppThemeMode.DAY
        setThemeMode(next)
    }

    private fun loadInitialConfig(): EnhancementConfig {
        val savedModeName = prefs.getString(KEY_PERFORMANCE_MODE, PerformanceMode.BALANCED.name)
        val savedMode = PerformanceMode.entries.firstOrNull { it.name == savedModeName }
            ?: PerformanceMode.BALANCED
        val savedPowerSave = prefs.getBoolean(KEY_POWER_SAVE_MODE, false)
        val savedGuard = prefs.getBoolean(KEY_AUTO_THERMAL_GUARD, true)
        val savedAutoUnsharp = prefs.getBoolean(KEY_AUTO_UNSHARP, true)
        val savedHardwareName = prefs.getString(KEY_HARDWARE_MODE, OfflineHardwareMode.GPU.name)
        val savedHardware = OfflineHardwareMode.entries.firstOrNull { it.name == savedHardwareName }
            ?: OfflineHardwareMode.GPU
        val savedFpsValue = prefs.getInt(KEY_TARGET_FPS, ExportFrameRate.FPS_30.fps)
        val savedFps = ExportFrameRate.entries.firstOrNull { it.fps == savedFpsValue }
            ?: ExportFrameRate.FPS_30
        val savedInterpName = prefs.getString(KEY_FRAME_INTERP_MODE, FrameInterpolationMode.OPTICAL_FLOW.name)
        val savedInterp = FrameInterpolationMode.entries.firstOrNull { it.name == savedInterpName }
            ?: FrameInterpolationMode.OPTICAL_FLOW
        val savedVideoCodecName = prefs.getString(KEY_VIDEO_CODEC, ExportVideoCodec.H264.name)
        val savedVideoCodec = ExportVideoCodec.entries.firstOrNull { it.name == savedVideoCodecName }
            ?: ExportVideoCodec.H264
        return EnhancementConfig(
            autoUnsharpEnabled = savedAutoUnsharp,
            performanceMode = savedMode,
            powerSaveMode = savedPowerSave,
            autoThermalGuard = savedGuard,
            hardwareMode = savedHardware,
            targetFrameRate = savedFps,
            frameInterpolationMode = savedInterp,
            exportVideoCodec = savedVideoCodec
        )
    }

    fun refreshThermalSnapshot() {
        _liveThermal.value = thermalMonitor.readSnapshot(
            mode = currentConfig.performanceMode,
            autoThermalGuard = currentConfig.autoThermalGuard,
            powerSaveMode = currentConfig.powerSaveMode
        )
    }

    fun setHudEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HUD_ENABLED, enabled).apply()
        _hudEnabled.value = enabled
    }

    fun toggleHudExpanded() {
        val next = !_hudExpanded.value
        prefs.edit().putBoolean(KEY_HUD_EXPANDED, next).apply()
        _hudExpanded.value = next
    }

    fun setBackgroundExportEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BACKGROUND_EXPORT_ENABLED, enabled).apply()
        _backgroundExportEnabled.value = enabled
        if (!enabled && _uiState.value is EnhanceUiState.Processing) {
            VideoExportForegroundService.stop(getApplication())
        }
    }

    fun refreshTempStorageStats() {
        viewModelScope.launch {
            _tempStorageStats.value = MobileTempStorageManager.inspect(getApplication())
        }
    }

    fun clearTempStorage() {
        val isRendering = _uiState.value is EnhanceUiState.Processing ||
            (_uiState.value as? EnhanceUiState.BatchQueue)?.isRunning == true
        viewModelScope.launch {
            val reclaimed = MobileTempStorageManager.clearTempData(
                context = getApplication(),
                skipActiveExportFiles = isRendering
            )
            _tempStorageStats.value = MobileTempStorageManager.inspect(getApplication())
            val label = VideoMetadataExtractor.formatFileSize(reclaimed)
            _events.tryEmit(
                UiEvent.ShowMessage(
                    if (reclaimed > 0L) "Cleared $label of temp cache data" else "Temp cache is already clean"
                )
            )
        }
    }

    fun openSavedProject(record: SavedProjectRecord) {
        engine.cancel()
        batchJob?.cancel()
        remuxJob?.cancel()
        clarityAnalysisJob?.cancel()
        viewModelScope.launch {
            val readable = withContext(Dispatchers.IO) {
                projectHistoryStore.isSourceUriReadable(record.sourceUriString)
            }
            if (!readable) {
                _events.tryEmit(
                    UiEvent.ShowMessage("Original video for \"${record.title}\" is no longer accessible on storage.")
                )
                return@launch
            }
            val uri = Uri.parse(record.sourceUriString)
            val meta = VideoMetadataExtractor.extract(getApplication(), uri)
                .getOrElse { record.toVideoMetadata() }
            currentSource = meta
            currentConfig = record.applyToConfig(currentConfig).copy(
                metadataEdit = currentConfig.metadataEdit.copy(title = record.title)
            )
            _configState.value = currentConfig
            currentClarityState = ClarityAnalysisState.Analyzing
            _uiState.value = EnhanceUiState.Ready(
                source = meta,
                config = currentConfig,
                clarityState = currentClarityState,
                inlineNotice = "Resumed project draft from mobile storage"
            )
            analyzeCurrentVideoClarity(meta)
        }
    }

    fun deleteSavedProject(record: SavedProjectRecord) {
        viewModelScope.launch {
            _savedProjects.value = projectHistoryStore.deleteAsync(record.id)
            refreshTempStorageStats()
            _events.tryEmit(UiEvent.ShowMessage("Deleted project \"${record.title}\""))
        }
    }

    private fun scheduleDraftProjectSave(
        status: ProjectStatus = ProjectStatus.DRAFT,
        target: TargetResolution = TargetResolution.RES_4K,
        outputFilePath: String? = null
    ) {
        val source = currentSource ?: return
        val configSnapshot = currentConfig
        draftSaveJob?.cancel()
        draftSaveJob = viewModelScope.launch {
            if (status == ProjectStatus.DRAFT) {
                delay(450L)
            }
            val projectId = SavedProjectRecord.stableIdForUri(source.uri.toString())
            val draftDir = withContext(Dispatchers.IO) {
                projectHistoryStore.ensureTempDirForProject(projectId)
            }
            val record = SavedProjectRecord.fromSourceAndConfig(
                source = source,
                config = configSnapshot,
                target = target,
                status = status,
                outputFilePath = outputFilePath,
                tempStoragePath = draftDir.absolutePath,
                tempBytes = draftDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            )
            _savedProjects.value = projectHistoryStore.upsertAsync(record)
            _tempStorageStats.value = MobileTempStorageManager.inspect(getApplication())
        }
    }

    private fun startTelemetryPolling(configSnapshot: EnhancementConfig) {
        telemetryPollingJob?.cancel()
        _telemetryHistory.value = HardwareTelemetryHistory()
        telemetryMonitor.resetBaselines()
        val powerProfile = configSnapshot.resolvePowerProfile()
        val initial = telemetryMonitor.sample(
            hardwareMode = configSnapshot.hardwareMode,
            performanceMode = configSnapshot.performanceMode,
            autoThermalGuard = configSnapshot.autoThermalGuard,
            powerSaveMode = configSnapshot.powerSaveMode,
            workerThreads = powerProfile.workerThreadCount,
            targetFps = configSnapshot.targetFrameRate.fps
        )
        _liveTelemetry.value = initial
        _liveThermal.value = initial.thermalSnapshot

        telemetryPollingJob = viewModelScope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(TELEMETRY_POLL_INTERVAL_MS)
                val snap = telemetryMonitor.sample(
                    hardwareMode = configSnapshot.hardwareMode,
                    performanceMode = configSnapshot.performanceMode,
                    autoThermalGuard = configSnapshot.autoThermalGuard,
                    powerSaveMode = configSnapshot.powerSaveMode,
                    workerThreads = powerProfile.workerThreadCount,
                    targetFps = configSnapshot.targetFrameRate.fps
                )
                _liveTelemetry.value = snap
                _liveThermal.value = snap.thermalSnapshot
                val prevHistory = _telemetryHistory.value
                _telemetryHistory.value = HardwareTelemetryHistory(
                    cpuSamples = snap.cpuPercent?.let {
                        HardwareTelemetryMath.appendSample(prevHistory.cpuSamples, it)
                    } ?: prevHistory.cpuSamples,
                    gpuSamples = snap.gpuPercent?.let {
                        HardwareTelemetryMath.appendSample(prevHistory.gpuSamples, it)
                    } ?: prevHistory.gpuSamples,
                    ramSamples = HardwareTelemetryMath.appendSample(
                        prevHistory.ramSamples,
                        snap.ramUtilizationPercent
                    )
                )
            }
        }
    }

    private fun stopTelemetryPolling() {
        telemetryPollingJob?.cancel()
        telemetryPollingJob = null
    }

    fun onVideosSelected(
        uris: List<Uri>,
        persistPermission: Boolean = false,
        forceQueue: Boolean = false
    ) {
        if (uris.isEmpty()) return
        val existingBatch = _uiState.value as? EnhanceUiState.BatchQueue
        val existingReady = _uiState.value as? EnhanceUiState.Ready

        // Single video picked from Empty/Ready/Completed without forceQueue -> stay in streamlined single mode
        if (uris.size == 1 && !forceQueue && existingBatch == null) {
            onVideoSelected(uris.first(), persistPermission)
            return
        }

        // Adding videos into a batch queue (either 2+ picked at once, adding to existing queue, or upgrading single Ready video into batch)
        clarityAnalysisJob?.cancel()
        if (persistPermission) {
            uris.forEach { uri ->
                runCatching {
                    getApplication<Application>().contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            }
        }

        viewModelScope.launch {
            val baseItems = mutableListOf<BatchQueueItem>()
            if (existingBatch != null) {
                baseItems.addAll(existingBatch.items)
            } else if (forceQueue && existingReady != null) {
                baseItems.add(
                    BatchQueueItem(
                        id = UUID.randomUUID().toString(),
                        source = existingReady.source
                    )
                )
            }

            val existingUris = baseItems.map { it.source.uri.toString() }.toMutableSet()
            var addedCount = 0
            var skippedCount = 0

            for (uri in uris) {
                if (existingUris.contains(uri.toString())) continue
                val extraction = VideoMetadataExtractor.extract(getApplication(), uri)
                extraction.onSuccess { meta ->
                    baseItems.add(
                        BatchQueueItem(
                            id = UUID.randomUUID().toString(),
                            source = meta
                        )
                    )
                    existingUris.add(uri.toString())
                    addedCount++
                }.onFailure {
                    skippedCount++
                }
            }

            if (baseItems.isEmpty()) {
                _uiState.value = EnhanceUiState.Empty(
                    errorMessage = "Could not load selected videos. Please choose valid MP4, MOV, or WebM files."
                )
                return@launch
            }

            // If after filtering invalid items only 1 exists and we weren't forcing queue, fall back to single mode
            if (baseItems.size == 1 && !forceQueue && existingBatch == null) {
                val onlyMeta = baseItems.first().source
                currentSource = onlyMeta
                currentClarityState = ClarityAnalysisState.Analyzing
                _uiState.value = EnhanceUiState.Ready(
                    source = onlyMeta,
                    config = currentConfig,
                    clarityState = currentClarityState,
                    inlineNotice = if (skippedCount > 0) "Skipped $skippedCount unsupported file(s)." else null
                )
                analyzeCurrentVideoClarity(onlyMeta)
                return@launch
            }

            val notice = buildString {
                if (skippedCount > 0) append("Skipped $skippedCount unsupported file(s). ")
                if (existingBatch != null && addedCount > 0) append("Added $addedCount video(s) to queue.")
            }.trim().ifBlank { null }

            val updatedBatch = if (existingBatch != null) {
                existingBatch.copy(
                    items = baseItems,
                    isFinished = false,
                    noticeMessage = notice
                )
            } else {
                EnhanceUiState.BatchQueue(
                    items = baseItems,
                    config = currentConfig,
                    autoSaveToGallery = batchAutoSaveEnabled,
                    thermalSnapshot = thermalMonitor.readSnapshot(
                        currentConfig.performanceMode,
                        currentConfig.autoThermalGuard,
                        currentConfig.powerSaveMode
                    ),
                    noticeMessage = notice
                )
            }
            savedBatchState = updatedBatch
            _uiState.value = updatedBatch
        }
    }

    fun onVideoSelected(uri: Uri, persistPermission: Boolean = false) {
        engine.cancel()
        batchJob?.cancel()
        remuxJob?.cancel()
        savedBatchState = null
        activeBatchOpenedItemId = null
        clarityAnalysisJob?.cancel()
        _remuxState.value = ContainerRemuxUiState()
        if (persistPermission) {
            runCatching {
                getApplication<Application>().contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        viewModelScope.launch {
            val extraction = VideoMetadataExtractor.extract(getApplication(), uri)
            extraction.onSuccess { metadata ->
                currentSource = metadata
                // Reset clip-specific trim/speed/crop/rotation/title while keeping user's preferred filters & thermal settings
                currentConfig = currentConfig.copy(
                    trimRange = TrimRange(),
                    playbackSpeed = 1.0f,
                    preserveAudioPitch = true,
                    cropPreset = CropPreset.ORIGINAL,
                    cropRect = CropRect(),
                    rotationDegrees = 0,
                    flipHorizontal = false,
                    flipVertical = false,
                    metadataEdit = VideoMetadataEdit(
                        title = metadata.displayName.substringBeforeLast('.')
                    )
                )
                _configState.value = currentConfig
                currentClarityState = ClarityAnalysisState.Analyzing
                _uiState.value = EnhanceUiState.Ready(
                    source = metadata,
                    config = currentConfig,
                    clarityState = currentClarityState
                )
                scheduleDraftProjectSave(status = ProjectStatus.DRAFT)
                analyzeCurrentVideoClarity(metadata)
            }.onFailure { error ->
                val message = error.localizedMessage
                    ?: "Could not open this video. Please choose a valid MP4, MOV, or WebM file."
                val existingSource = currentSource
                if (existingSource != null) {
                    _uiState.value = EnhanceUiState.Ready(
                        source = existingSource,
                        config = currentConfig,
                        clarityState = currentClarityState,
                        inlineNotice = message
                    )
                } else {
                    _uiState.value = EnhanceUiState.Empty(errorMessage = message)
                }
            }
        }
    }

    private fun analyzeCurrentVideoClarity(source: VideoMetadata) {
        clarityAnalysisJob?.cancel()
        currentClarityState = ClarityAnalysisState.Analyzing
        syncReadyClarityState()

        clarityAnalysisJob = viewModelScope.launch {
            val analysisResult = FrameClarityAnalyzer.analyze(
                context = getApplication(),
                uri = source.uri,
                durationMs = source.durationMs,
                powerProfile = currentConfig.resolvePowerProfile()
            )
            // Ignore result if user switched to a different video while analyzing
            if (currentSource?.uri != source.uri) return@launch

            analysisResult.onSuccess { analysis ->
                currentClarityState = ClarityAnalysisState.Completed(analysis)
                if (currentConfig.autoUnsharpEnabled) {
                    currentConfig = currentConfig.copy(sharpenAmount = analysis.recommendedUnsharp)
                    _configState.value = currentConfig
                }
                syncReadyClarityState()
            }.onFailure { err ->
                currentClarityState = ClarityAnalysisState.Failed(
                    err.localizedMessage ?: "Frame clarity sampling could not complete for this clip."
                )
                syncReadyClarityState()
            }
        }
    }

    private fun syncReadyClarityState() {
        val state = _uiState.value
        if (state is EnhanceUiState.Ready) {
            _uiState.value = state.copy(
                config = currentConfig,
                clarityState = currentClarityState
            )
        }
    }

    fun reanalyzeFrameClarity() {
        val source = currentSource ?: return
        analyzeCurrentVideoClarity(source)
    }

    fun setAutoUnsharpEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_UNSHARP, enabled).apply()
        val completed = currentClarityState as? ClarityAnalysisState.Completed
        updateConfig { cfg ->
            if (enabled && completed != null) {
                cfg.copy(
                    autoUnsharpEnabled = true,
                    sharpenAmount = completed.analysis.recommendedUnsharp
                )
            } else {
                cfg.copy(autoUnsharpEnabled = enabled)
            }
        }
        if (enabled && completed == null) {
            currentSource?.let { analyzeCurrentVideoClarity(it) }
        }
    }

    fun updateStrength(value: Float) {
        updateConfig { it.copy(strength = value.coerceIn(0f, 1f)) }
    }

    fun setLanczosEnabled(enabled: Boolean) {
        updateConfig { it.copy(lanczosEnabled = enabled) }
    }

    fun setStabilizationMode(mode: StabilizationMode) {
        updateConfig { it.copy(stabilizationMode = mode) }
    }

    fun setDeblurMode(mode: DeblurMode) {
        updateConfig { it.copy(deblurMode = mode) }
    }

    fun updateSharpen(value: Float) {
        if (currentConfig.autoUnsharpEnabled) {
            prefs.edit().putBoolean(KEY_AUTO_UNSHARP, false).apply()
        }
        updateConfig {
            it.copy(
                autoUnsharpEnabled = false,
                sharpenAmount = value.coerceIn(0f, 1f)
            )
        }
    }

    fun updateDenoise(value: Float) {
        updateConfig { it.copy(denoiseAmount = value.coerceIn(0f, 1f)) }
    }

    fun updateTemporalDenoise(value: Float) {
        updateConfig { it.copy(temporalDenoiseAmount = value.coerceIn(0f, 1f)) }
    }

    fun setTemporalDenoisePreviewEnabled(enabled: Boolean) {
        updateConfig { it.copy(temporalDenoisePreviewEnabled = enabled) }
    }

    fun updateContrast(delta: Float) {
        updateConfig { it.copy(contrastDelta = delta.coerceIn(-0.35f, 0.45f)) }
    }

    fun updateSaturation(delta: Float) {
        updateConfig { it.copy(saturationDelta = delta.coerceIn(-0.50f, 0.50f)) }
    }

    fun updateBrightness(delta: Float) {
        updateConfig { it.copy(brightnessDelta = delta.coerceIn(-0.30f, 0.30f)) }
    }

    fun updateWarmth(delta: Float) {
        updateConfig { it.copy(warmthDelta = delta.coerceIn(-0.30f, 0.30f)) }
    }

    fun applyColorGradingPreset(preset: ColorGradingPreset) {
        updateConfig { preset.applyTo(it) }
    }

    fun selectCinemaLut(preset: CinemaLutPreset) {
        updateConfig { it.copy(cinemaLut = preset, activeCustomLut = null) }
    }

    fun selectCustomCinemaLut(preset: CustomCinemaLutPreset) {
        updateConfig {
            it.copy(
                cinemaLut = CinemaLutPreset.NONE,
                activeCustomLut = preset,
                cinemaLutIntensity = if (it.cinemaLutIntensity <= 0.05f) 0.85f else it.cinemaLutIntensity
            )
        }
    }

    fun saveCustomLutPreset(
        name: String,
        params: CinemaLutParams,
        editingId: String? = null
    ): CustomCinemaLutPreset {
        val cleanName = name.trim()
            .ifBlank { "Custom Look ${_customLuts.value.size + 1}" }
            .take(28)
        val hasMatrix = (0..2).any { i ->
            kotlin.math.abs(params.row0[i] - if (i == 0) 1f else 0f) > 0.01f ||
                kotlin.math.abs(params.row1[i] - if (i == 1) 1f else 0f) > 0.01f ||
                kotlin.math.abs(params.row2[i] - if (i == 2) 1f else 0f) > 0.01f
        }
        val tagline = buildString {
            if (params.hasCustomToneCurve() || params.sCurveStrength > 0.02f) append("Tone ")
            if (params.hasCustomSaturationCurve() || kotlin.math.abs(params.lutSaturation - 1f) > 0.02f) append("Sat ")
            if (hasMatrix) append("Matrix")
        }.trim().ifBlank { "Custom 3D LUT" }.replace(" ", " • ")

        val swatches = CinemaLutEngine.computeSwatchColors(params)
        val finalizedParams = params.copyWith(swatchColors = swatches)
        val existing = if (editingId != null) _customLuts.value.firstOrNull { it.id == editingId } else null
        val saved = CustomCinemaLutPreset(
            id = existing?.id ?: "lut_${UUID.randomUUID()}",
            name = cleanName,
            tagline = tagline,
            params = finalizedParams,
            createdAtMs = existing?.createdAtMs ?: System.currentTimeMillis()
        )
        val updatedList = listOf(saved) + _customLuts.value.filterNot { it.id == saved.id }
        customLutRepository.saveAll(updatedList)
        _customLuts.value = updatedList
        selectCustomCinemaLut(saved)
        _events.tryEmit(UiEvent.ShowMessage("Saved 3D LUT preset \"${saved.name}\""))
        return saved
    }

    fun importCustomCubeLut(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = getApplication<Application>().contentResolver
                    val displayName = resolveDocumentDisplayName(resolver, uri)
                        ?.substringBeforeLast('.')
                        ?.trim()
                        ?.ifBlank { "Imported LUT" }
                        ?: "Imported LUT"

                    val rawText = resolver.openInputStream(uri)?.use { input ->
                        val maxBytes = com.example.model.CubeLut3D.MAX_CUBE_FILE_BYTES
                        val buffer = ByteArray(8192)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > maxBytes) {
                                throw IllegalArgumentException("LUT file exceeds the 12 MB limit.")
                            }
                            out.write(buffer, 0, read)
                        }
                        out.toString(Charsets.UTF_8.name())
                    } ?: throw IllegalArgumentException("Could not read the selected .cube file.")

                    val parsed = com.example.model.CubeLutParser.parseCube(rawText, displayName)
                    val id = "cube_${UUID.randomUUID()}"
                    val savedPath = customLutRepository.saveCubeFile(id, parsed)
                    val swatches = parsed.extractSwatchColors()
                    val cleanTitle = parsed.title.trim().ifBlank { displayName }.take(40)
                    val preset = CustomCinemaLutPreset(
                        id = id,
                        name = cleanTitle,
                        tagline = "${parsed.size}³ .cube",
                        params = com.example.model.CinemaLutParams.identity().copyWith(swatchColors = swatches),
                        createdAtMs = System.currentTimeMillis(),
                        cubeFilePath = savedPath,
                        cubeSize = parsed.size
                    )
                    val updatedList = listOf(preset) + _customLuts.value.filterNot { it.id == preset.id }
                    customLutRepository.saveAll(updatedList)
                    preset to updatedList
                }
            }
            result
                .onSuccess { (preset, updatedList) ->
                    _customLuts.value = updatedList
                    selectCustomCinemaLut(preset)
                    _events.tryEmit(
                        UiEvent.ShowMessage("Imported ${preset.cubeSize}³ LUT \"${preset.name}\"")
                    )
                }
                .onFailure { err ->
                    _events.tryEmit(
                        UiEvent.ShowMessage(err.message ?: "Failed to import .cube LUT file.")
                    )
                }
        }
    }

    private fun resolveDocumentDisplayName(resolver: android.content.ContentResolver, uri: Uri): String? {
        return runCatching {
            resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull() ?: uri.lastPathSegment
    }

    fun deleteCustomLutPreset(presetId: String) {
        val target = _customLuts.value.firstOrNull { it.id == presetId }
        val updatedList = _customLuts.value.filterNot { it.id == presetId }
        customLutRepository.saveAll(updatedList)
        customLutRepository.deleteCubeFile(target?.cubeFilePath)
        _customLuts.value = updatedList
        if (currentConfig.activeCustomLut?.id == presetId) {
            updateConfig { it.copy(activeCustomLut = null) }
        }
        if (target != null) {
            _events.tryEmit(UiEvent.ShowMessage("Deleted preset \"${target.name}\""))
        }
    }

    fun updateCinemaLutIntensity(intensity: Float) {
        updateConfig { it.copy(cinemaLutIntensity = intensity.coerceIn(0f, 1f)) }
    }

    fun selectCropPreset(preset: CropPreset) {
        val src = currentSource
        val rect = if (src != null) {
            preset.computeCenteredRect(src.displayWidth, src.displayHeight)
        } else {
            preset.computeCenteredRect(16, 9)
        }
        updateConfig {
            it.copy(
                cropPreset = preset,
                cropRect = rect
            )
        }
    }

    fun updateCropRect(rect: CropRect) {
        updateConfig {
            it.copy(
                cropPreset = CropPreset.ORIGINAL,
                cropRect = rect
            )
        }
    }

    fun rotate90Degrees() {
        updateConfig { it.copy(rotationDegrees = (it.rotationDegrees + 90) % 360) }
    }

    fun toggleFlipHorizontal() {
        updateConfig { it.copy(flipHorizontal = !it.flipHorizontal) }
    }

    fun toggleFlipVertical() {
        updateConfig { it.copy(flipVertical = !it.flipVertical) }
    }

    fun resetGeometryEdits() {
        updateConfig {
            it.copy(
                cropPreset = CropPreset.ORIGINAL,
                cropRect = CropRect(),
                rotationDegrees = 0,
                flipHorizontal = false,
                flipVertical = false
            )
        }
    }

    fun resetColorEdits() {
        updateConfig {
            it.copy(
                brightnessDelta = 0.02f,
                contrastDelta = 0.08f,
                saturationDelta = 0.10f,
                warmthDelta = 0f,
                cinemaLut = CinemaLutPreset.NONE,
                activeCustomLut = null,
                cinemaLutIntensity = 0.85f
            )
        }
    }

    fun updateMetadataEdit(metadataEdit: VideoMetadataEdit) {
        updateConfig { it.copy(metadataEdit = metadataEdit) }
    }

    fun updateAudioGainDb(gainDb: Float) {
        updateConfig { it.copy(audioGainDb = gainDb.coerceIn(-18f, 18f)) }
    }

    fun setAudioNormalization(mode: AudioNormalizationMode) {
        updateConfig { it.copy(audioNormalization = mode) }
    }

    fun setAudioDenoiseMode(mode: AudioDenoiseMode) {
        updateConfig { it.copy(audioDenoise = mode) }
    }

    fun setVocalClarityMode(mode: VocalClarityMode) {
        updateConfig { it.copy(vocalClarity = mode) }
    }

    fun applyAudioCleanupPreset(preset: com.example.model.AudioCleanupPreset) {
        updateConfig { preset.applyTo(it) }
    }

    fun updateTrimRange(startMs: Long, endMs: Long) {
        val totalDuration = currentSource?.durationMs ?: 0L
        if (totalDuration <= 0L) return
        val minDur = minOf(TrimRange.MIN_TRIM_DURATION_MS, totalDuration)
        val clampedStart = startMs.coerceIn(0L, (totalDuration - minDur).coerceAtLeast(0L))
        val clampedEnd = endMs.coerceIn((clampedStart + minDur).coerceAtMost(totalDuration), totalDuration)
        val isFullSpan = clampedStart < TrimRange.TRIM_EPSILON_MS &&
            (totalDuration - clampedEnd) < TrimRange.TRIM_EPSILON_MS
        updateConfig {
            it.copy(
                trimRange = if (isFullSpan) TrimRange() else TrimRange(startMs = clampedStart, endMs = clampedEnd)
            )
        }
    }

    fun resetTrimRange() {
        updateConfig { it.copy(trimRange = TrimRange()) }
    }

    fun updatePlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(
            EnhancementConfig.MIN_PLAYBACK_SPEED,
            EnhancementConfig.MAX_PLAYBACK_SPEED
        )
        val snapped = if (kotlin.math.abs(clamped - 1.0f) < EnhancementConfig.SPEED_EPSILON) {
            1.0f
        } else {
            (clamped * 20f).roundToInt() / 20f
        }
        updateConfig { it.copy(playbackSpeed = snapped) }
    }

    fun setPreserveAudioPitch(preserve: Boolean) {
        updateConfig { it.copy(preserveAudioPitch = preserve) }
    }

    fun resetSpeedEdits() {
        updateConfig {
            it.copy(
                playbackSpeed = 1.0f,
                preserveAudioPitch = true
            )
        }
    }

    fun resetAudioEdits() {
        updateConfig {
            it.copy(
                preserveAudio = true,
                audioGainDb = 0f,
                audioNormalization = AudioNormalizationMode.OFF,
                audioDenoise = AudioDenoiseMode.OFF,
                vocalClarity = VocalClarityMode.OFF
            )
        }
    }

    fun setHardwareMode(mode: OfflineHardwareMode) {
        prefs.edit().putString(KEY_HARDWARE_MODE, mode.name).apply()
        updateConfig { it.copy(hardwareMode = mode) }
    }

    fun setTargetFrameRate(frameRate: ExportFrameRate) {
        prefs.edit().putInt(KEY_TARGET_FPS, frameRate.fps).apply()
        updateConfig { it.copy(targetFrameRate = frameRate) }
    }

    fun setFrameInterpolationMode(mode: FrameInterpolationMode) {
        prefs.edit().putString(KEY_FRAME_INTERP_MODE, mode.name).apply()
        updateConfig { it.copy(frameInterpolationMode = mode) }
    }

    fun setExportQuality(quality: ExportQuality) {
        updateConfig { it.copy(exportQuality = quality, customBitrateMbps = null) }
    }

    fun setCustomExportSettings(
        target: TargetResolution,
        customBitrateMbps: Float?,
        audioCodec: ExportAudioCodec,
        containerFormat: ExportContainerFormat,
        hardwareMode: OfflineHardwareMode = currentConfig.hardwareMode,
        targetFrameRate: ExportFrameRate = currentConfig.targetFrameRate,
        frameInterpolationMode: FrameInterpolationMode = currentConfig.frameInterpolationMode,
        videoCodec: ExportVideoCodec = currentConfig.exportVideoCodec
    ) {
        val normalizedAudio = if (containerFormat == ExportContainerFormat.MP4 && audioCodec == ExportAudioCodec.PCM) {
            ExportAudioCodec.AAC
        } else {
            audioCodec
        }
        val normalizedContainer = if (normalizedAudio == ExportAudioCodec.PCM) {
            ExportContainerFormat.MKV
        } else {
            containerFormat
        }
        val normalizedVideoCodec = if (normalizedContainer == ExportContainerFormat.MKV) {
            ExportVideoCodec.H264
        } else {
            videoCodec
        }
        val clampedBitrate = customBitrateMbps?.coerceIn(
            EnhancementConfig.minBitrateMbpsFor(target),
            EnhancementConfig.maxBitrateMbpsFor(target)
        )
        val matchedQuality = if (clampedBitrate != null) {
            ExportQuality.entries.firstOrNull {
                kotlin.math.abs(it.mbpsFor(target) - clampedBitrate) < 0.25f
            } ?: currentConfig.exportQuality
        } else {
            currentConfig.exportQuality
        }

        prefs.edit()
            .putString(KEY_HARDWARE_MODE, hardwareMode.name)
            .putInt(KEY_TARGET_FPS, targetFrameRate.fps)
            .putString(KEY_FRAME_INTERP_MODE, frameInterpolationMode.name)
            .putString(KEY_VIDEO_CODEC, normalizedVideoCodec.name)
            .apply()

        updateConfig {
            it.copy(
                exportQuality = matchedQuality,
                customBitrateMbps = clampedBitrate,
                exportAudioCodec = normalizedAudio,
                exportContainerFormat = normalizedContainer,
                exportVideoCodec = normalizedVideoCodec,
                hardwareMode = hardwareMode,
                targetFrameRate = targetFrameRate,
                frameInterpolationMode = frameInterpolationMode
            )
        }
    }

    fun applyExportConfigAndStart(
        target: TargetResolution,
        customBitrateMbps: Float?,
        audioCodec: ExportAudioCodec,
        containerFormat: ExportContainerFormat,
        hardwareMode: OfflineHardwareMode = currentConfig.hardwareMode,
        targetFrameRate: ExportFrameRate = currentConfig.targetFrameRate,
        frameInterpolationMode: FrameInterpolationMode = currentConfig.frameInterpolationMode,
        videoCodec: ExportVideoCodec = currentConfig.exportVideoCodec
    ) {
        setCustomExportSettings(
            target = target,
            customBitrateMbps = customBitrateMbps,
            audioCodec = audioCodec,
            containerFormat = containerFormat,
            hardwareMode = hardwareMode,
            targetFrameRate = targetFrameRate,
            frameInterpolationMode = frameInterpolationMode,
            videoCodec = videoCodec
        )
        if (currentSource != null) {
            startEnhancement(target)
        } else {
            _events.tryEmit(UiEvent.ShowMessage("Original source clip is unavailable to re-encode."))
        }
    }

    fun setPreserveAudio(preserve: Boolean) {
        updateConfig { it.copy(preserveAudio = preserve) }
    }

    fun setPerformanceMode(mode: PerformanceMode) {
        prefs.edit()
            .putString(KEY_PERFORMANCE_MODE, mode.name)
            .putBoolean(KEY_POWER_SAVE_MODE, false)
            .apply()
        updateConfig {
            it.copy(
                performanceMode = mode,
                powerSaveMode = false
            )
        }
        refreshThermalSnapshot()
    }

    fun setPowerSaveMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_POWER_SAVE_MODE, enabled).apply()
        updateConfig { it.copy(powerSaveMode = enabled) }
        refreshThermalSnapshot()
    }

    fun setAutoThermalGuard(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_THERMAL_GUARD, enabled).apply()
        updateConfig { it.copy(autoThermalGuard = enabled) }
        refreshThermalSnapshot()
    }

    fun applyEnhancementProfile(profile: EnhancementPresetProfile) {
        prefs.edit().putBoolean(KEY_AUTO_UNSHARP, false).apply()
        if (profile.targetFrameRate != null) {
            prefs.edit().putInt(KEY_TARGET_FPS, profile.targetFrameRate.fps).apply()
        }
        updateConfig { profile.applyTo(it) }
        _events.tryEmit(UiEvent.ShowMessage("Applied ${profile.title} preset"))
    }

    fun resetFilters() {
        val analyzedUnsharp = (currentClarityState as? ClarityAnalysisState.Completed)
            ?.analysis
            ?.recommendedUnsharp
        currentConfig = EnhancementConfig(
            autoUnsharpEnabled = true,
            sharpenAmount = analyzedUnsharp ?: 0.55f,
            performanceMode = currentConfig.performanceMode,
            powerSaveMode = currentConfig.powerSaveMode,
            autoThermalGuard = currentConfig.autoThermalGuard,
            hardwareMode = currentConfig.hardwareMode,
            targetFrameRate = currentConfig.targetFrameRate
        )
        prefs.edit().putBoolean(KEY_AUTO_UNSHARP, true).apply()
        _configState.value = currentConfig
        when (val state = _uiState.value) {
            is EnhanceUiState.Ready -> {
                _uiState.value = state.copy(
                    config = currentConfig,
                    clarityState = currentClarityState,
                    inlineNotice = null
                )
            }
            is EnhanceUiState.BatchQueue -> {
                val updated = state.copy(config = currentConfig, noticeMessage = null)
                savedBatchState = updated
                _uiState.value = updated
            }
            else -> Unit
        }
    }

    private fun updateConfig(transform: (EnhancementConfig) -> EnhancementConfig) {
        currentConfig = transform(currentConfig)
        _configState.value = currentConfig
        when (val state = _uiState.value) {
            is EnhanceUiState.Ready -> {
                _uiState.value = state.copy(config = currentConfig, inlineNotice = null)
                scheduleDraftProjectSave(status = ProjectStatus.DRAFT)
            }
            is EnhanceUiState.BatchQueue -> {
                val updated = state.copy(config = currentConfig, noticeMessage = null)
                savedBatchState = updated
                _uiState.value = updated
            }
            else -> Unit
        }
    }

    fun setBatchAutoSave(enabled: Boolean) {
        batchAutoSaveEnabled = enabled
        prefs.edit().putBoolean(KEY_BATCH_AUTO_SAVE, enabled).apply()
        val state = _uiState.value as? EnhanceUiState.BatchQueue ?: return
        val updated = state.copy(autoSaveToGallery = enabled)
        savedBatchState = updated
        _uiState.value = updated
    }

    fun removeBatchItem(itemId: String) {
        val state = _uiState.value as? EnhanceUiState.BatchQueue ?: return
        if (state.isRunning) return
        val remaining = state.items.filterNot { it.id == itemId }
        if (remaining.isEmpty()) {
            clearBatchQueue()
            return
        }
        val updated = state.copy(items = remaining, noticeMessage = null)
        savedBatchState = updated
        _uiState.value = updated
    }

    fun moveBatchItemUp(itemId: String) {
        val state = _uiState.value as? EnhanceUiState.BatchQueue ?: return
        if (state.isRunning) return
        val idx = state.items.indexOfFirst { it.id == itemId }
        if (idx <= 0) return
        val mutable = state.items.toMutableList()
        val item = mutable.removeAt(idx)
        mutable.add(idx - 1, item)
        val updated = state.copy(items = mutable)
        savedBatchState = updated
        _uiState.value = updated
    }

    fun moveBatchItemDown(itemId: String) {
        val state = _uiState.value as? EnhanceUiState.BatchQueue ?: return
        if (state.isRunning) return
        val idx = state.items.indexOfFirst { it.id == itemId }
        if (idx < 0 || idx >= state.items.lastIndex) return
        val mutable = state.items.toMutableList()
        val item = mutable.removeAt(idx)
        mutable.add(idx + 1, item)
        val updated = state.copy(items = mutable)
        savedBatchState = updated
        _uiState.value = updated
    }

    fun startBatchEnhancement(target: TargetResolution) {
        val initial = _uiState.value as? EnhanceUiState.BatchQueue ?: return
        if (initial.isRunning || initial.items.isEmpty()) return

        val normalizedItems = initial.items.map { item ->
            if (item.status == BatchItemStatus.COMPLETED) item
            else item.copy(
                status = BatchItemStatus.PENDING,
                progressPercent = 0,
                stageLabel = "",
                errorMessage = null
            )
        }
        if (normalizedItems.none { it.status == BatchItemStatus.PENDING }) {
            _events.tryEmit(UiEvent.ShowMessage("All videos in the queue are already enhanced."))
            return
        }

        val configSnapshot = currentConfig.copy(trimRange = TrimRange())
        val initialThermal = thermalMonitor.readSnapshot(
            configSnapshot.performanceMode,
            configSnapshot.autoThermalGuard,
            configSnapshot.powerSaveMode
        )
        _liveThermal.value = initialThermal

        val runningState = initial.copy(
            items = normalizedItems,
            config = configSnapshot,
            targetResolution = target,
            isRunning = true,
            isFinished = false,
            activeIndex = -1,
            elapsedMs = 0L,
            thermalSnapshot = initialThermal,
            noticeMessage = null
        )
        savedBatchState = runningState
        _uiState.value = runningState
        startTelemetryPolling(configSnapshot)

        batchJob?.cancel()
        batchJob = viewModelScope.launch {
            val batchStartMs = SystemClock.elapsedRealtime()
            try {
                for (index in normalizedItems.indices) {
                    val latestBatch = (_uiState.value as? EnhanceUiState.BatchQueue) ?: savedBatchState ?: break
                    val currentItem = latestBatch.items.getOrNull(index) ?: continue
                    if (currentItem.status == BatchItemStatus.COMPLETED) continue

                    // 1. Check free storage before processing this video
                    val storageErr = VideoMetadataExtractor.checkAvailableStorage(
                        context = getApplication(),
                        durationMs = configSnapshot.computeOutputDurationMs(currentItem.source.durationMs),
                        target = target,
                        quality = configSnapshot.exportQuality,
                        config = configSnapshot,
                        hasAudio = currentItem.source.hasAudio
                    )
                    if (storageErr != null) {
                        updateBatchItem(index) {
                            it.copy(
                                status = BatchItemStatus.FAILED,
                                progressPercent = 0,
                                stageLabel = "",
                                errorMessage = "Insufficient storage space."
                            )
                        }
                        continue
                    }

                    // 2. Per-video Auto-Unsharp frame clarity tuning (if enabled)
                    var itemConfig = configSnapshot
                    var analyzedScore: Int? = currentItem.clarityScore
                    var appliedUnsharpPct: Int? = currentItem.appliedUnsharpPercent

                    if (configSnapshot.autoUnsharpEnabled) {
                        updateBatchState { st ->
                            st.copy(
                                activeIndex = index,
                                elapsedMs = SystemClock.elapsedRealtime() - batchStartMs
                            )
                        }
                        updateBatchItem(index) {
                            it.copy(
                                status = BatchItemStatus.ANALYZING,
                                progressPercent = 2,
                                stageLabel = "Analyzing frame clarity..."
                            )
                        }
                        val clarityRes = FrameClarityAnalyzer.analyze(
                            context = getApplication(),
                            uri = currentItem.source.uri,
                            durationMs = currentItem.source.durationMs,
                            powerProfile = configSnapshot.resolvePowerProfile()
                        )
                        clarityRes.onSuccess { analysis ->
                            itemConfig = configSnapshot.copy(sharpenAmount = analysis.recommendedUnsharp)
                            analyzedScore = analysis.clarityScore
                            appliedUnsharpPct = (analysis.recommendedUnsharp * 100f).roundToInt()
                        }
                    }

                    // 3. Start real Media3 GPU enhancement sequentially
                    updateBatchState { st ->
                        st.copy(
                            activeIndex = index,
                            elapsedMs = SystemClock.elapsedRealtime() - batchStartMs
                        )
                    }
                    updateBatchItem(index) {
                        it.copy(
                            status = BatchItemStatus.PROCESSING,
                            progressPercent = 0,
                            stageLabel = "Upscaling to ${target.badge}...",
                            clarityScore = analyzedScore,
                            appliedUnsharpPercent = appliedUnsharpPct
                        )
                    }

                    val enhanceResult = engine.enhanceVideoSuspend(
                        source = currentItem.source,
                        target = target,
                        config = itemConfig,
                        onProgress = { progress ->
                            _liveThermal.value = progress.thermalSnapshot
                            updateBatchState { st ->
                                st.copy(
                                    activeIndex = index,
                                    elapsedMs = SystemClock.elapsedRealtime() - batchStartMs,
                                    thermalSnapshot = progress.thermalSnapshot
                                )
                            }
                            updateBatchItem(index) {
                                it.copy(
                                    status = BatchItemStatus.PROCESSING,
                                    progressPercent = progress.progressPercent,
                                    stageLabel = progress.stageLabel
                                )
                            }
                        }
                    )

                    enhanceResult.onSuccess { rawResult ->
                        var finalResult = rawResult
                        // 4. Record in local Room history
                        val savedHistoryId = runCatching {
                            historyRepository.recordEnhancement(currentItem.source, rawResult)
                        }.getOrNull()
                        if (savedHistoryId != null) {
                            finalResult = finalResult.copy(historyId = savedHistoryId)
                        }

                        // 5. Auto-save to Android Gallery hands-free if enabled (API 29+)
                        val shouldAutoSave = ((_uiState.value as? EnhanceUiState.BatchQueue)
                            ?: savedBatchState)?.autoSaveToGallery == true
                        if (shouldAutoSave && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val suggestedName = buildSuggestedFileName(
                                originalName = currentItem.source.displayName,
                                target = target,
                                container = finalResult.appliedConfig.effectiveExportContainer()
                            )
                            val galleryRes = VideoStorageRepository.saveToGallery(
                                context = getApplication(),
                                sourceFile = finalResult.outputFile,
                                suggestedFileName = suggestedName,
                                metadataEdit = finalResult.appliedConfig.metadataEdit,
                                mimeType = finalResult.appliedConfig.effectiveExportContainer().mimeType
                            )
                            galleryRes.onSuccess { (_, savedPath) ->
                                finalResult.historyId?.let { id ->
                                    historyRepository.markSavedToGallery(id, savedPath)
                                }
                                finalResult = finalResult.copy(
                                    savedToGallery = true,
                                    savedLocationLabel = savedPath
                                )
                            }
                        }

                        updateBatchItem(index) {
                            it.copy(
                                status = BatchItemStatus.COMPLETED,
                                progressPercent = 100,
                                stageLabel = "Done",
                                result = finalResult,
                                errorMessage = null
                            )
                        }
                    }.onFailure { err ->
                        updateBatchItem(index) {
                            it.copy(
                                status = BatchItemStatus.FAILED,
                                progressPercent = 0,
                                stageLabel = "",
                                errorMessage = err.localizedMessage ?: "Enhancement failed for this clip."
                            )
                        }
                    }
                }

                // Batch finished naturally
                stopTelemetryPolling()
                val totalElapsed = (SystemClock.elapsedRealtime() - batchStartMs).coerceAtLeast(1L)
                updateBatchState { st ->
                    st.copy(
                        isRunning = false,
                        isFinished = true,
                        activeIndex = -1,
                        elapsedMs = totalElapsed
                    )
                }
                val finalBatch = savedBatchState
                if (finalBatch != null) {
                    _events.tryEmit(
                        UiEvent.ShowMessage(
                            "Batch finished: ${finalBatch.completedCount}/${finalBatch.totalCount} videos enhanced."
                        )
                    )
                }
            } catch (_: CancellationException) {
                stopTelemetryPolling()
                engine.cancel()
                val totalElapsed = (SystemClock.elapsedRealtime() - batchStartMs).coerceAtLeast(1L)
                updateBatchState { st ->
                    val updatedItems = st.items.map { item ->
                        if (item.status == BatchItemStatus.PROCESSING || item.status == BatchItemStatus.ANALYZING) {
                            item.copy(status = BatchItemStatus.CANCELLED, stageLabel = "Stopped")
                        } else {
                            item
                        }
                    }
                    st.copy(
                        items = updatedItems,
                        isRunning = false,
                        isFinished = true,
                        activeIndex = -1,
                        elapsedMs = totalElapsed,
                        noticeMessage = "Batch processing stopped. Completed videos were kept."
                    )
                }
            }
        }
    }

    fun cancelBatchProcessing() {
        stopTelemetryPolling()
        engine.cancel()
        batchJob?.cancel()
        batchJob = null
    }

    fun retryFailedBatchItems() {
        val state = _uiState.value as? EnhanceUiState.BatchQueue ?: return
        if (state.isRunning) return
        startBatchEnhancement(state.targetResolution)
    }

    fun saveAllCompletedBatchToGallery() {
        val state = _uiState.value as? EnhanceUiState.BatchQueue ?: return
        if (state.isSavingAll || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return

        updateBatchState { it.copy(isSavingAll = true) }
        viewModelScope.launch {
            var savedNow = 0
            val currentItems = ((_uiState.value as? EnhanceUiState.BatchQueue) ?: savedBatchState)?.items.orEmpty()
            for (index in currentItems.indices) {
                val item = currentItems[index]
                val res = item.result
                if (item.status == BatchItemStatus.COMPLETED && res != null && !res.savedToGallery) {
                    val container = res.appliedConfig.effectiveExportContainer()
                    val suggestedName = buildSuggestedFileName(item.source.displayName, res.targetResolution, container)
                    val saveOutcome = VideoStorageRepository.saveToGallery(
                        context = getApplication(),
                        sourceFile = res.outputFile,
                        suggestedFileName = suggestedName,
                        metadataEdit = res.appliedConfig.metadataEdit,
                        mimeType = container.mimeType
                    )
                    saveOutcome.onSuccess { (_, savedPath) ->
                        res.historyId?.let { id -> historyRepository.markSavedToGallery(id, savedPath) }
                        savedNow++
                        updateBatchItem(index) {
                            it.copy(
                                result = res.copy(
                                    savedToGallery = true,
                                    savedLocationLabel = savedPath
                                )
                            )
                        }
                    }
                }
            }
            updateBatchState { it.copy(isSavingAll = false) }
            if (savedNow > 0) {
                _events.tryEmit(UiEvent.ShowMessage("Saved $savedNow enhanced video(s) to Gallery"))
            }
        }
    }

    fun openBatchResult(itemId: String) {
        val batch = (_uiState.value as? EnhanceUiState.BatchQueue) ?: savedBatchState ?: return
        val item = batch.items.firstOrNull { it.id == itemId } ?: return
        val res = item.result ?: return
        savedBatchState = batch
        activeBatchOpenedItemId = itemId
        currentSource = item.source
        _uiState.value = EnhanceUiState.Completed(
            source = item.source,
            result = res,
            config = res.appliedConfig,
            fromBatchQueue = true
        )
    }

    fun returnToBatchQueue() {
        val batch = savedBatchState
        activeBatchOpenedItemId = null
        if (batch != null) {
            _uiState.value = batch
        } else {
            _uiState.value = EnhanceUiState.Empty()
        }
    }

    fun clearBatchQueue() {
        engine.cancel()
        batchJob?.cancel()
        batchJob = null
        savedBatchState = null
        activeBatchOpenedItemId = null
        _uiState.value = EnhanceUiState.Empty()
    }

    private fun updateBatchState(transform: (EnhanceUiState.BatchQueue) -> EnhanceUiState.BatchQueue) {
        val current = (_uiState.value as? EnhanceUiState.BatchQueue) ?: savedBatchState ?: return
        val updated = transform(current)
        savedBatchState = updated
        if (_uiState.value is EnhanceUiState.BatchQueue) {
            _uiState.value = updated
        }
    }

    private fun updateBatchItem(index: Int, transform: (BatchQueueItem) -> BatchQueueItem) {
        updateBatchState { st ->
            if (index !in st.items.indices) return@updateBatchState st
            val mutable = st.items.toMutableList()
            mutable[index] = transform(mutable[index])
            st.copy(items = mutable)
        }
    }

    fun startEnhancement(target: TargetResolution) {
        val source = currentSource ?: return
        val configSnapshot = currentConfig

        val effectiveDurationMs = configSnapshot.computeOutputDurationMs(source.durationMs)

        val storageError = VideoMetadataExtractor.checkAvailableStorage(
            context = getApplication(),
            durationMs = effectiveDurationMs,
            target = target,
            quality = configSnapshot.exportQuality,
            config = configSnapshot,
            hasAudio = source.hasAudio
        )
        if (storageError != null) {
            _uiState.value = EnhanceUiState.Error(
                source = source,
                config = configSnapshot,
                failedTarget = target,
                title = "Insufficient Storage Space",
                details = storageError
            )
            return
        }

        val (editedW, editedH) = configSnapshot.computeEditedSourceDimensions(source.displayWidth, source.displayHeight)
        val (targetW, targetH) = target.computeOutputDimensions(editedW, editedH)
        val initialThermal = thermalMonitor.readSnapshot(
            configSnapshot.performanceMode,
            configSnapshot.autoThermalGuard,
            configSnapshot.powerSaveMode
        )
        _liveThermal.value = initialThermal
        _uiState.value = EnhanceUiState.Processing(
            source = source,
            target = target,
            config = configSnapshot,
            targetWidth = targetW,
            targetHeight = targetH,
            progressPercent = 0,
            stageLabel = "Initializing ${configSnapshot.hardwareMode.label} @ ${configSnapshot.targetFrameRate.fps} FPS...",
            elapsedMs = 0L,
            estimatedRemainingMs = null,
            thermalSnapshot = initialThermal
        )
        startTelemetryPolling(configSnapshot)
        scheduleDraftProjectSave(status = ProjectStatus.EXPORTING, target = target)
        val exportTitle = "Rendering ${target.badge} • ${source.displayName}"
        lastNotificationProgressPercent = -1
        lastNotificationUpdateMs = 0L
        if (_backgroundExportEnabled.value) {
            VideoExportForegroundService.start(
                context = getApplication(),
                title = exportTitle,
                stage = "Preparing ${configSnapshot.hardwareMode.shortLabel} @ ${configSnapshot.targetFrameRate.fps} FPS..."
            )
        }

        engine.startEnhancement(
            source = source,
            target = target,
            config = configSnapshot,
            onProgress = { progress ->
                _liveThermal.value = progress.thermalSnapshot
                val current = _uiState.value
                if (current is EnhanceUiState.Processing) {
                    _uiState.value = current.copy(
                        progressPercent = progress.progressPercent,
                        stageLabel = progress.stageLabel,
                        elapsedMs = progress.elapsedMs,
                        estimatedRemainingMs = progress.estimatedRemainingMs,
                        thermalSnapshot = progress.thermalSnapshot
                    )
                }
                if (_backgroundExportEnabled.value) {
                    val nowMs = SystemClock.elapsedRealtime()
                    val pctDelta = kotlin.math.abs(progress.progressPercent - lastNotificationProgressPercent)
                    if (pctDelta >= 2 || nowMs - lastNotificationUpdateMs >= 850L || progress.progressPercent >= 100) {
                        lastNotificationProgressPercent = progress.progressPercent
                        lastNotificationUpdateMs = nowMs
                        val etaText = progress.estimatedRemainingMs?.let {
                            " • ~${VideoMetadataExtractor.formatDuration(it)} left"
                        } ?: ""
                        VideoExportForegroundService.updateProgress(
                            context = getApplication(),
                            title = exportTitle,
                            stage = "${progress.stageLabel}$etaText",
                            progress = progress.progressPercent
                        )
                    }
                }
            },
            onCompleted = { result ->
                stopTelemetryPolling()
                if (_backgroundExportEnabled.value) {
                    VideoExportForegroundService.complete(
                        context = getApplication(),
                        title = "${target.badge} Export Complete",
                        message = "${source.displayName} finished (${VideoMetadataExtractor.formatFileSize(result.outputSizeBytes)})"
                    )
                } else {
                    VideoExportForegroundService.stop(getApplication())
                }
                scheduleDraftProjectSave(
                    status = ProjectStatus.COMPLETED,
                    target = target,
                    outputFilePath = result.outputFile.absolutePath
                )
                _uiState.value = EnhanceUiState.Completed(
                    source = source,
                    result = result,
                    config = configSnapshot
                )
                viewModelScope.launch {
                    val effectiveTitle = configSnapshot.metadataEdit.title.trim()
                        .ifBlank { source.displayName }
                    val sourceForHistory = source.copy(displayName = effectiveTitle)
                    val savedId = runCatching {
                        historyRepository.recordEnhancement(sourceForHistory, result)
                    }.getOrNull()
                    val latest = _uiState.value as? EnhanceUiState.Completed
                    if (savedId != null && latest != null && latest.result.outputFile == result.outputFile) {
                        _uiState.value = latest.copy(
                            result = latest.result.copy(historyId = savedId)
                        )
                    }
                    refreshTempStorageStats()
                }
            },
            onError = { title, details ->
                stopTelemetryPolling()
                if (_backgroundExportEnabled.value) {
                    VideoExportForegroundService.error(
                        context = getApplication(),
                        title = "Export Failed: $title",
                        message = details
                    )
                } else {
                    VideoExportForegroundService.stop(getApplication())
                }
                scheduleDraftProjectSave(status = ProjectStatus.DRAFT, target = target)
                _uiState.value = EnhanceUiState.Error(
                    source = source,
                    config = configSnapshot,
                    failedTarget = target,
                    title = title,
                    details = details
                )
            }
        )
    }

    fun openHistoryEntry(entry: EnhancedHistoryEntity) {
        engine.cancel()
        viewModelScope.launch {
            val (processedExists, originalReadable) = withContext(Dispatchers.IO) {
                historyRepository.isProcessedFileAvailable(entry) to
                    historyRepository.isOriginalUriReadable(entry)
            }

            if (!processedExists) {
                _events.tryEmit(
                    UiEvent.ShowMessage("Processed MP4 file was removed from device storage.")
                )
                return@launch
            }

            val processedFile = File(entry.processedFilePath)
            val originalUri = Uri.parse(entry.originalUriString)
            val reconstructedSource = VideoMetadata(
                uri = originalUri,
                displayName = entry.title,
                formatLabel = entry.originalFormat,
                mimeType = "video/mp4",
                rawWidth = entry.originalWidth,
                rawHeight = entry.originalHeight,
                rotationDegrees = 0,
                durationMs = entry.durationMs,
                fileSizeBytes = entry.originalFileSizeBytes,
                bitrateBps = 0L,
                hasAudio = true
            )
            currentSource = if (originalReadable) reconstructedSource else null

            val reconstructedQuality = ExportQuality.entries.firstOrNull {
                it.label.equals(entry.exportQualityName, ignoreCase = true)
            } ?: ExportQuality.HIGH
            val reconstructedContainer = ExportContainerFormat.fromFilePath(processedFile.absolutePath)

            val result = EnhancedVideoResult(
                outputFile = processedFile,
                outputUri = Uri.fromFile(processedFile),
                targetResolution = entry.targetResolution,
                outputWidth = entry.outputWidth,
                outputHeight = entry.outputHeight,
                outputSizeBytes = processedFile.length(),
                durationMs = entry.durationMs,
                processingTimeMs = entry.processingTimeMs,
                appliedConfig = currentConfig.copy(
                    exportQuality = reconstructedQuality,
                    exportContainerFormat = reconstructedContainer
                ),
                savedToGallery = !entry.gallerySavedPath.isNullOrBlank(),
                savedLocationLabel = entry.gallerySavedPath,
                historyId = entry.id,
                originalAvailable = originalReadable
            )

            _uiState.value = EnhanceUiState.Completed(
                source = reconstructedSource,
                result = result,
                config = currentConfig
            )
        }
    }

    fun deleteHistoryEntry(entry: EnhancedHistoryEntity) {
        viewModelScope.launch {
            historyRepository.deleteEntry(entry)
            val current = _uiState.value
            if (current is EnhanceUiState.Completed && current.result.historyId == entry.id) {
                _uiState.value = EnhanceUiState.Empty()
            }
            _events.tryEmit(UiEvent.ShowMessage("Removed \"${entry.title}\" from history"))
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            historyRepository.clearAllHistory()
            if (_uiState.value is EnhanceUiState.Completed) {
                _uiState.value = EnhanceUiState.Empty()
            }
            _events.tryEmit(UiEvent.ShowMessage("Cleared all enhanced video history"))
        }
    }

    fun cancelProcessing() {
        stopTelemetryPolling()
        VideoExportForegroundService.stop(getApplication())
        engine.cancel()
        scheduleDraftProjectSave(status = ProjectStatus.DRAFT)
        val source = currentSource
        if (source != null) {
            _uiState.value = EnhanceUiState.Ready(
                source = source,
                config = currentConfig,
                clarityState = currentClarityState,
                inlineNotice = "Enhancement cancelled. No partial file was kept."
            )
        } else {
            _uiState.value = EnhanceUiState.Empty()
        }
    }

    fun saveToGallery() {
        val state = _uiState.value as? EnhanceUiState.Completed ?: return
        if (state.isSaving) return

        val titleBase = state.result.appliedConfig.metadataEdit.title.trim()
            .ifBlank { state.source.displayName }
        val outputContainer = ExportContainerFormat.fromFilePath(state.result.outputFile.absolutePath)
        val suggestedName = buildSuggestedFileName(titleBase, state.result.targetResolution, outputContainer)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            _events.tryEmit(UiEvent.LaunchLegacySavePicker(suggestedName, outputContainer.mimeType))
            return
        }

        _uiState.value = state.copy(isSaving = true)
        viewModelScope.launch {
            val saveResult = VideoStorageRepository.saveToGallery(
                context = getApplication(),
                sourceFile = state.result.outputFile,
                suggestedFileName = suggestedName,
                metadataEdit = state.result.appliedConfig.metadataEdit,
                mimeType = outputContainer.mimeType
            )
            val latest = _uiState.value as? EnhanceUiState.Completed ?: return@launch
            saveResult.onSuccess { (_, savedPath) ->
                latest.result.historyId?.let { id ->
                    historyRepository.markSavedToGallery(id, savedPath)
                }
                val updatedResult = latest.result.copy(
                    savedToGallery = true,
                    savedLocationLabel = savedPath
                )
                _uiState.value = latest.copy(
                    isSaving = false,
                    result = updatedResult
                )
                syncOpenedBatchItemSaved(updatedResult)
                _events.tryEmit(UiEvent.ShowMessage("Saved to Gallery ($savedPath)"))
            }.onFailure { err ->
                _uiState.value = latest.copy(isSaving = false)
                _events.tryEmit(
                    UiEvent.ShowMessage(
                        err.localizedMessage ?: "Failed to save video to Gallery."
                    )
                )
            }
        }
    }

    fun saveToDocumentUri(destinationUri: Uri) {
        val state = _uiState.value as? EnhanceUiState.Completed ?: return
        if (state.isSaving) return

        _uiState.value = state.copy(isSaving = true)
        viewModelScope.launch {
            val copyResult = VideoStorageRepository.copyToUri(
                context = getApplication(),
                sourceFile = state.result.outputFile,
                destinationUri = destinationUri
            )
            val latest = _uiState.value as? EnhanceUiState.Completed ?: return@launch
            copyResult.onSuccess {
                val locationLabel = "Saved to chosen device folder"
                latest.result.historyId?.let { id ->
                    historyRepository.markSavedToGallery(id, locationLabel)
                }
                _uiState.value = latest.copy(
                    isSaving = false,
                    result = latest.result.copy(
                        savedToGallery = true,
                        savedLocationLabel = locationLabel
                    )
                )
                _events.tryEmit(UiEvent.ShowMessage("Enhanced video saved to device storage"))
            }.onFailure { err ->
                _uiState.value = latest.copy(isSaving = false)
                _events.tryEmit(
                    UiEvent.ShowMessage(
                        err.localizedMessage ?: "Failed to write file to selected folder."
                    )
                )
            }
        }
    }

    fun resetFrameExportSession() {
        _frameExportState.value = FrameExportUiState()
    }

    fun extractFramePngToGallery(timestampMs: Long) {
        val state = _uiState.value as? EnhanceUiState.Completed ?: return
        if (_frameExportState.value.isSaving) return

        val suggestedName = buildSuggestedPngName(
            originalName = state.source.displayName,
            target = state.result.targetResolution,
            timestampMs = timestampMs
        )
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            pendingLegacyPngTimestampMs = timestampMs
            _events.tryEmit(UiEvent.LaunchLegacyPngSavePicker(suggestedName))
            return
        }

        _frameExportState.value = _frameExportState.value.copy(isSaving = true)
        viewModelScope.launch {
            val exportResult = VideoFrameExporter.saveFullResPngToGallery(
                context = getApplication(),
                videoFile = state.result.outputFile,
                timestampMs = timestampMs,
                suggestedFileName = suggestedName
            )
            exportResult.onSuccess { info ->
                val prev = _frameExportState.value
                _frameExportState.value = FrameExportUiState(
                    isSaving = false,
                    lastSaved = info,
                    savedCount = prev.savedCount + 1
                )
                _events.tryEmit(
                    UiEvent.ShowMessage("Saved ${info.width}×${info.height} PNG frame to Photo Gallery")
                )
            }.onFailure { err ->
                _frameExportState.value = _frameExportState.value.copy(isSaving = false)
                _events.tryEmit(
                    UiEvent.ShowMessage(
                        err.localizedMessage ?: "Failed to extract PNG frame from enhanced video."
                    )
                )
            }
        }
    }

    fun extractFramePngToUri(destinationUri: Uri) {
        val state = _uiState.value as? EnhanceUiState.Completed ?: return
        if (_frameExportState.value.isSaving) return

        val timestampMs = pendingLegacyPngTimestampMs
        _frameExportState.value = _frameExportState.value.copy(isSaving = true)
        viewModelScope.launch {
            val exportResult = VideoFrameExporter.saveFullResPngToUri(
                context = getApplication(),
                videoFile = state.result.outputFile,
                timestampMs = timestampMs,
                destinationUri = destinationUri
            )
            exportResult.onSuccess { info ->
                val prev = _frameExportState.value
                _frameExportState.value = FrameExportUiState(
                    isSaving = false,
                    lastSaved = info,
                    savedCount = prev.savedCount + 1
                )
                _events.tryEmit(
                    UiEvent.ShowMessage("Saved ${info.width}×${info.height} PNG frame to storage")
                )
            }.onFailure { err ->
                _frameExportState.value = _frameExportState.value.copy(isSaving = false)
                _events.tryEmit(
                    UiEvent.ShowMessage(
                        err.localizedMessage ?: "Failed to write PNG frame to chosen location."
                    )
                )
            }
        }
    }

    private fun buildSuggestedPngName(
        originalName: String,
        target: TargetResolution,
        timestampMs: Long
    ): String {
        val base = originalName.substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9_-]"), "_")
            .take(30)
            .ifBlank { "frame" }
        val resTag = if (target == TargetResolution.RES_4K) "4K" else "2K"
        val secStr = String.format(Locale.US, "%05dms", timestampMs.coerceAtLeast(0L))
        return "${base}_${resTag}_frame_${secStr}.png"
    }

    fun getShareUri(): Uri? {
        val state = _uiState.value as? EnhanceUiState.Completed ?: return null
        return runCatching {
            VideoStorageRepository.getShareUri(getApplication(), state.result.outputFile)
        }.getOrNull()
    }

    fun getShareUriForFile(filePath: String): Uri? {
        val file = File(filePath)
        if (!file.exists()) return null
        return runCatching {
            VideoStorageRepository.getShareUri(getApplication(), file)
        }.getOrNull()
    }

    fun getSuggestedExportFileNameAndMime(): Pair<String, String> {
        val state = _uiState.value as? EnhanceUiState.Completed
        return if (state != null) {
            val container = ExportContainerFormat.fromFilePath(state.result.outputFile.absolutePath)
            val titleBase = state.result.appliedConfig.metadataEdit.title.trim()
                .ifBlank { state.source.displayName }
            buildSuggestedFileName(titleBase, state.result.targetResolution, container) to container.mimeType
        } else {
            val container = currentConfig.effectiveExportContainer()
            "4KUltraEnhance_video.${container.extension}" to container.mimeType
        }
    }

    fun getSuggestedExportFileName(): String = getSuggestedExportFileNameAndMime().first

    fun returnToReady() {
        val source = currentSource
        if (source != null) {
            _uiState.value = EnhanceUiState.Ready(
                source = source,
                config = currentConfig,
                clarityState = currentClarityState
            )
            if (currentClarityState is ClarityAnalysisState.Idle) {
                analyzeCurrentVideoClarity(source)
            }
        } else {
            _uiState.value = EnhanceUiState.Empty()
        }
    }

    fun inspectSourceForRemux() {
        val source = currentSource ?: return
        val existing = _remuxState.value
        if (existing.isInspecting || existing.trackCodecs != null) return

        val sourceContainer = VideoContainerFormat.fromFormatLabel(source.formatLabel)
        val defaultTarget = when (sourceContainer) {
            VideoContainerFormat.MP4 -> VideoContainerFormat.MOV
            VideoContainerFormat.MOV -> VideoContainerFormat.MP4
            VideoContainerFormat.WEBM -> VideoContainerFormat.MP4
            null -> VideoContainerFormat.MP4
        }

        _remuxState.value = existing.copy(
            isInspecting = true,
            selectedTarget = defaultTarget,
            includeAudio = source.hasAudio && currentConfig.preserveAudio,
            applyTrim = currentConfig.trimRange.isTrimmed(source.durationMs),
            errorMessage = null
        )

        viewModelScope.launch {
            val inspected = ContainerRemuxer.inspectTrackCodecs(getApplication(), source.uri)
            if (currentSource?.uri != source.uri) return@launch
            inspected.onSuccess { codecs ->
                val bestTarget = listOf(
                    defaultTarget,
                    VideoContainerFormat.MP4,
                    VideoContainerFormat.MOV,
                    VideoContainerFormat.WEBM
                ).firstOrNull { candidate ->
                    ContainerRemuxer.evaluateCompatibility(
                        target = candidate,
                        videoMime = codecs.videoMime,
                        audioMime = codecs.audioMime,
                        includeAudio = source.hasAudio && currentConfig.preserveAudio
                    ).isCompatible
                } ?: defaultTarget

                _remuxState.value = _remuxState.value.copy(
                    isInspecting = false,
                    trackCodecs = codecs,
                    selectedTarget = bestTarget,
                    includeAudio = codecs.audioMime != null && currentConfig.preserveAudio,
                    errorMessage = null
                )
            }.onFailure { err ->
                _remuxState.value = _remuxState.value.copy(
                    isInspecting = false,
                    errorMessage = err.localizedMessage ?: "Could not inspect video codecs for lossless conversion."
                )
            }
        }
    }

    fun selectRemuxTarget(format: VideoContainerFormat) {
        val cur = _remuxState.value
        if (cur.isRemuxing) return
        _remuxState.value = cur.copy(
            selectedTarget = format,
            result = if (cur.result?.targetFormat == format) cur.result else null,
            errorMessage = null
        )
    }

    fun setRemuxIncludeAudio(include: Boolean) {
        val cur = _remuxState.value
        if (cur.isRemuxing) return
        _remuxState.value = cur.copy(
            includeAudio = include,
            result = null,
            errorMessage = null
        )
    }

    fun setRemuxApplyTrim(apply: Boolean) {
        val cur = _remuxState.value
        if (cur.isRemuxing) return
        _remuxState.value = cur.copy(
            applyTrim = apply,
            result = null,
            errorMessage = null
        )
    }

    fun startContainerRemux() {
        val source = currentSource ?: return
        val state = _remuxState.value
        if (state.isRemuxing) return

        val targetFormat = state.selectedTarget
        val includeAudio = state.includeAudio && source.hasAudio
        val trimToApply = if (state.applyTrim && currentConfig.trimRange.isTrimmed(source.durationMs)) {
            currentConfig.trimRange
        } else {
            null
        }

        _remuxState.value = state.copy(
            isRemuxing = true,
            progressPercent = 2,
            stageLabel = "Preparing lossless ${targetFormat.label} remux...",
            result = null,
            errorMessage = null
        )

        remuxJob?.cancel()
        remuxJob = viewModelScope.launch {
            val outcome = ContainerRemuxer.remux(
                context = getApplication(),
                sourceUri = source.uri,
                targetFormat = targetFormat,
                includeAudio = includeAudio,
                trimRange = trimToApply,
                totalDurationMs = source.durationMs,
                metadataEdit = currentConfig.metadataEdit,
                powerProfile = currentConfig.resolvePowerProfile(),
                onProgress = { pct, stage ->
                    _remuxState.value = _remuxState.value.copy(
                        progressPercent = pct,
                        stageLabel = stage
                    )
                }
            )
            outcome.onSuccess { res ->
                _remuxState.value = _remuxState.value.copy(
                    isRemuxing = false,
                    progressPercent = 100,
                    stageLabel = "Converted to ${res.targetFormat.label}",
                    result = res,
                    errorMessage = null
                )
                val secStr = String.format(Locale.US, "%.2fs", res.processingTimeMs / 1000.0)
                _events.tryEmit(
                    UiEvent.ShowMessage("Converted to .${res.targetFormat.extension} in $secStr (lossless)")
                )
            }.onFailure { err ->
                if (err is CancellationException) {
                    _remuxState.value = _remuxState.value.copy(
                        isRemuxing = false,
                        progressPercent = 0,
                        stageLabel = "",
                        errorMessage = null
                    )
                } else {
                    _remuxState.value = _remuxState.value.copy(
                        isRemuxing = false,
                        progressPercent = 0,
                        stageLabel = "",
                        errorMessage = err.localizedMessage
                            ?: "Lossless conversion to ${targetFormat.label} failed for this file."
                    )
                }
            }
        }
    }

    fun cancelContainerRemux() {
        remuxJob?.cancel()
        remuxJob = null
        _remuxState.value = _remuxState.value.copy(
            isRemuxing = false,
            progressPercent = 0,
            stageLabel = ""
        )
    }

    fun saveRemuxToGallery() {
        val source = currentSource ?: return
        val res = _remuxState.value.result ?: return
        if (_remuxState.value.isSaving) return

        val suggestedName = buildSuggestedRemuxFileName(source.displayName, res.targetFormat)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            _events.tryEmit(UiEvent.LaunchLegacyRemuxSavePicker(suggestedName, res.targetFormat.mimeType))
            return
        }

        _remuxState.value = _remuxState.value.copy(isSaving = true)
        viewModelScope.launch {
            val saveRes = VideoStorageRepository.saveToGallery(
                context = getApplication(),
                sourceFile = res.outputFile,
                suggestedFileName = suggestedName,
                metadataEdit = currentConfig.metadataEdit,
                mimeType = res.targetFormat.mimeType
            )
            saveRes.onSuccess { (_, savedPath) ->
                _remuxState.value = _remuxState.value.copy(
                    isSaving = false,
                    result = res.copy(
                        savedToGallery = true,
                        savedLocationLabel = savedPath
                    )
                )
                _events.tryEmit(UiEvent.ShowMessage("Saved .${res.targetFormat.extension} to Gallery ($savedPath)"))
            }.onFailure { err ->
                _remuxState.value = _remuxState.value.copy(isSaving = false)
                _events.tryEmit(
                    UiEvent.ShowMessage(
                        err.localizedMessage ?: "Failed to save converted file to Gallery."
                    )
                )
            }
        }
    }

    fun saveRemuxToUri(destinationUri: Uri) {
        val res = _remuxState.value.result ?: return
        if (_remuxState.value.isSaving) return

        _remuxState.value = _remuxState.value.copy(isSaving = true)
        viewModelScope.launch {
            val copyRes = VideoStorageRepository.copyToUri(
                context = getApplication(),
                sourceFile = res.outputFile,
                destinationUri = destinationUri
            )
            copyRes.onSuccess {
                _remuxState.value = _remuxState.value.copy(
                    isSaving = false,
                    result = res.copy(
                        savedToGallery = true,
                        savedLocationLabel = "Saved to chosen device folder"
                    )
                )
                _events.tryEmit(
                    UiEvent.ShowMessage("Saved .${res.targetFormat.extension} to device storage")
                )
            }.onFailure { err ->
                _remuxState.value = _remuxState.value.copy(isSaving = false)
                _events.tryEmit(
                    UiEvent.ShowMessage(
                        err.localizedMessage ?: "Failed to write converted file."
                    )
                )
            }
        }
    }

    fun getSuggestedRemuxFileNameAndMime(): Pair<String, String>? {
        val source = currentSource ?: return null
        val res = _remuxState.value.result ?: return null
        return buildSuggestedRemuxFileName(source.displayName, res.targetFormat) to res.targetFormat.mimeType
    }

    fun getRemuxShareUriAndMime(): Pair<Uri, String>? {
        val res = _remuxState.value.result ?: return null
        val uri = runCatching {
            VideoStorageRepository.getShareUri(getApplication(), res.outputFile)
        }.getOrNull() ?: return null
        return uri to res.targetFormat.mimeType
    }

    private fun buildSuggestedRemuxFileName(
        originalName: String,
        format: VideoContainerFormat
    ): String {
        val base = currentConfig.metadataEdit.title.trim()
            .ifBlank { originalName.substringBeforeLast('.') }
            .replace(Regex("[^A-Za-z0-9_-]"), "_")
            .take(36)
            .ifBlank { "video" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        return "${base}_remux_${stamp}.${format.extension}"
    }

    fun clearVideo() {
        engine.cancel()
        clarityAnalysisJob?.cancel()
        remuxJob?.cancel()
        currentSource = null
        currentClarityState = ClarityAnalysisState.Idle
        _remuxState.value = ContainerRemuxUiState()
        _uiState.value = EnhanceUiState.Empty()
    }

    private fun buildSuggestedFileName(
        originalName: String,
        target: TargetResolution,
        container: ExportContainerFormat = ExportContainerFormat.MP4
    ): String {
        val base = originalName.substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9_-]"), "_")
            .take(36)
            .ifBlank { "video" }
        val resTag = if (target == TargetResolution.RES_4K) "4K" else "2K"
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        return "${base}_${resTag}_UltraEnhance_${stamp}.${container.extension}"
    }

    private fun syncOpenedBatchItemSaved(updatedResult: EnhancedVideoResult) {
        val openedId = activeBatchOpenedItemId ?: return
        val batch = savedBatchState ?: return
        val idx = batch.items.indexOfFirst { it.id == openedId }
        if (idx >= 0) {
            val mutable = batch.items.toMutableList()
            mutable[idx] = mutable[idx].copy(result = updatedResult)
            savedBatchState = batch.copy(items = mutable)
        }
    }

    override fun onCleared() {
        stopTelemetryPolling()
        draftSaveJob?.cancel()
        clarityAnalysisJob?.cancel()
        remuxJob?.cancel()
        batchJob?.cancel()
        VideoExportForegroundService.setCancelHandler(null)
        engine.release()
        super.onCleared()
    }

    companion object {
        private const val PREFS_NAME = "ultra_enhance_prefs"
        private const val KEY_THEME_MODE = "app_theme_mode"
        private const val KEY_PERFORMANCE_MODE = "performance_mode"
        private const val KEY_POWER_SAVE_MODE = "power_save_mode"
        private const val KEY_AUTO_THERMAL_GUARD = "auto_thermal_guard"
        private const val KEY_AUTO_UNSHARP = "auto_unsharp_enabled"
        private const val KEY_BATCH_AUTO_SAVE = "batch_auto_save_enabled"
        private const val KEY_HARDWARE_MODE = "offline_hardware_mode"
        private const val KEY_TARGET_FPS = "export_target_fps"
        private const val KEY_FRAME_INTERP_MODE = "frame_interpolation_mode"
        private const val KEY_VIDEO_CODEC = "export_video_codec"
        private const val KEY_HUD_ENABLED = "telemetry_hud_enabled"
        private const val KEY_HUD_EXPANDED = "telemetry_hud_expanded"
        private const val KEY_BACKGROUND_EXPORT_ENABLED = "background_export_enabled"
        private const val TELEMETRY_POLL_INTERVAL_MS = 650L
    }
}
