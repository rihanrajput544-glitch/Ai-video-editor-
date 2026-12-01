package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.example.data.ProjectRepository
import com.example.data.SavedProjectSummary
import com.example.engine.ExportEngine
import com.example.engine.MediaMetadataHelper
import com.example.engine.PlaybackEngine
import com.example.engine.SrtParser
import com.example.engine.TimelineGenerator
import com.example.engine.TimestampParser
import com.example.model.AspectRatioPreset
import com.example.model.AssetParseStatus
import com.example.model.AutoEditorProject
import com.example.model.ExportConfig
import com.example.model.FitMode
import com.example.model.KenBurnsPreset
import com.example.model.MediaType
import com.example.model.MusicTrackConfig
import com.example.model.OpeningGapMode
import com.example.model.ProjectSettings
import com.example.model.SfxClip
import com.example.model.StoryboardAsset
import com.example.model.SubtitleCue
import com.example.model.SubtitleStyle
import com.example.model.TimelineClip
import com.example.model.VoiceoverTrackConfig
import com.example.utils.FileValidation
import com.example.utils.TimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class AppScreen {
    IMPORT,
    WORKSPACE
}

enum class WorkspaceTab(val label: String) {
    CLIP_EDIT("Clip"),
    AUDIO_MIXER("Mixer"),
    SUBTITLES("Captions"),
    EXPORT("Export"),
    PROJECTS("Projects")
}

data class EditorUiState(
    val screen: AppScreen = AppScreen.IMPORT,
    val activeTab: WorkspaceTab = WorkspaceTab.CLIP_EDIT,
    val project: AutoEditorProject = AutoEditorProject(),
    val parseAnalysis: TimestampParser.AnalysisResult = TimestampParser.analyzeAssets(emptyList()),
    val selectedClipId: String? = null,
    val playheadMs: Long = 0L,
    val isPlaying: Boolean = false,
    val isFullscreenPreview: Boolean = false,
    val timelineZoomPxPerSec: Float = 56f,
    val isImportingMedia: Boolean = false,
    val statusBannerMessage: String? = null,
    val errorBannerMessage: String? = null,
    val lowMemoryWarning: String? = null,
    val timelineWarnings: List<String> = emptyList(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val lastSavedAtMs: Long? = null,
    val codecReport: ExportEngine.CodecSupportReport = ExportEngine.probeCodecSupport()
) {
    val selectedClip: TimelineClip?
        get() = project.timelineClips.firstOrNull { it.id == selectedClipId }

    val canBuildTimeline: Boolean
        get() = project.voiceover != null &&
            parseAnalysis.validAssets.isNotEmpty() &&
            parseAnalysis.duplicateGroups.isEmpty()
}

@UnstableApi
class EditorViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = ProjectRepository(appContext)

    val playbackEngine = PlaybackEngine(appContext)
    val exportState: StateFlow<ExportEngine.ExportProgressState> = ExportEngine.state
    val savedProjects: StateFlow<List<SavedProjectSummary>> = repository.savedProjects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private val undoStack = ArrayDeque<AutoEditorProject>()
    private val redoStack = ArrayDeque<AutoEditorProject>()
    private var autosaveJob: Job? = null
    private var playbackJob: Job? = null

    init {
        checkMemory()
        viewModelScope.launch {
            val recent = repository.loadMostRecentProject()
            if (recent != null && (recent.voiceover != null || recent.storyboardAssets.isNotEmpty())) {
                val analysis = TimestampParser.analyzeAssets(recent.storyboardAssets)
                _uiState.update {
                    it.copy(
                        project = recent,
                        parseAnalysis = analysis,
                        selectedClipId = recent.timelineClips.firstOrNull()?.id,
                        lastSavedAtMs = recent.updatedAtMs
                    )
                }
                playbackEngine.syncProjectMedia(recent)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        playbackJob?.cancel()
        playbackEngine.release()
    }

    private fun checkMemory() {
        val mem = FileValidation.checkMemoryStatus(appContext)
        if (mem.isLowMemory) {
            _uiState.update {
                it.copy(
                    lowMemoryWarning = "Low device memory detected (${mem.availableMb} MB free). Prefer 720p export and avoid loading very large unclipped 4K videos."
                )
            }
        }
    }

    fun dismissErrorBanner() {
        _uiState.update { it.copy(errorBannerMessage = null) }
    }

    fun dismissStatusBanner() {
        _uiState.update { it.copy(statusBannerMessage = null) }
    }

    fun dismissLowMemoryWarning() {
        _uiState.update { it.copy(lowMemoryWarning = null) }
    }

    fun navigateTo(screen: AppScreen) {
        if (screen == AppScreen.IMPORT) {
            pausePlayback()
        }
        _uiState.update { it.copy(screen = screen) }
    }

    fun selectWorkspaceTab(tab: WorkspaceTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun setProjectName(name: String) {
        mutateProject(recordUndo = false) { it.copy(name = name) }
    }

    private fun takePersistablePermissionIfPossible(uri: Uri) {
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    private fun mutateProject(
        recordUndo: Boolean = true,
        transform: (AutoEditorProject) -> AutoEditorProject
    ) {
        val current = _uiState.value.project
        val next = transform(current)
        if (next == current) return

        if (recordUndo) {
            undoStack.addLast(current)
            if (undoStack.size > 40) undoStack.removeFirst()
            redoStack.clear()
        }

        val analysis = TimestampParser.analyzeAssets(next.storyboardAssets)
        val updatedProject = next.copy(storyboardAssets = analysis.sortedAssets)

        _uiState.update { state ->
            val validSelected = state.selectedClipId?.takeIf { id ->
                updatedProject.timelineClips.any { it.id == id }
            } ?: updatedProject.timelineClips.firstOrNull()?.id
            state.copy(
                project = updatedProject,
                parseAnalysis = analysis,
                selectedClipId = validSelected,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
        playbackEngine.syncProjectMedia(updatedProject)
        scheduleAutosave()
    }

    fun undo() {
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(_uiState.value.project)
        val analysis = TimestampParser.analyzeAssets(previous.storyboardAssets)
        _uiState.update {
            it.copy(
                project = previous,
                parseAnalysis = analysis,
                selectedClipId = previous.timelineClips.firstOrNull()?.id,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                statusBannerMessage = "Undid last edit"
            )
        }
        playbackEngine.syncProjectMedia(previous)
        scheduleAutosave()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(_uiState.value.project)
        val analysis = TimestampParser.analyzeAssets(next.storyboardAssets)
        _uiState.update {
            it.copy(
                project = next,
                parseAnalysis = analysis,
                selectedClipId = next.timelineClips.firstOrNull()?.id,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                statusBannerMessage = "Redid edit"
            )
        }
        playbackEngine.syncProjectMedia(next)
        scheduleAutosave()
    }

    private fun scheduleAutosave() {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            delay(900L)
            val proj = _uiState.value.project
            repository.saveProject(proj)
            _uiState.update { it.copy(lastSavedAtMs = System.currentTimeMillis()) }
        }
    }

    fun saveProjectNow() {
        viewModelScope.launch {
            val proj = _uiState.value.project
            repository.saveProject(proj)
            _uiState.update {
                it.copy(
                    lastSavedAtMs = System.currentTimeMillis(),
                    statusBannerMessage = "Project \"${proj.name}\" saved locally (project data only — use Export tab to download MP4)."
                )
            }
        }
    }

    fun createNewProject() {
        pausePlayback()
        undoStack.clear()
        redoStack.clear()
        ExportEngine.resetState()
        val fresh = AutoEditorProject()
        _uiState.value = EditorUiState(
            screen = AppScreen.IMPORT,
            project = fresh,
            parseAnalysis = TimestampParser.analyzeAssets(emptyList())
        )
        playbackEngine.syncProjectMedia(fresh)
    }

    fun loadProject(projectId: String) {
        viewModelScope.launch {
            pausePlayback()
            val loaded = repository.loadProject(projectId)
            if (loaded == null) {
                _uiState.update { it.copy(errorBannerMessage = "Could not load saved project.") }
                return@launch
            }
            undoStack.clear()
            redoStack.clear()
            val analysis = TimestampParser.analyzeAssets(loaded.storyboardAssets)
            val targetScreen = if (loaded.timelineClips.isNotEmpty()) AppScreen.WORKSPACE else AppScreen.IMPORT
            _uiState.update {
                it.copy(
                    screen = targetScreen,
                    project = loaded,
                    parseAnalysis = analysis,
                    selectedClipId = loaded.timelineClips.firstOrNull()?.id,
                    playheadMs = 0L,
                    canUndo = false,
                    canRedo = false,
                    lastSavedAtMs = loaded.updatedAtMs,
                    statusBannerMessage = "Loaded \"${loaded.name}\""
                )
            }
            playbackEngine.syncProjectMedia(loaded)
        }
    }

    fun deleteSavedProject(projectId: String) {
        viewModelScope.launch {
            repository.deleteProject(projectId)
            if (_uiState.value.project.id == projectId) {
                createNewProject()
            }
        }
    }

    // --- STAGE 2: MEDIA IMPORTING & VALIDATION ---

    fun importVoiceover(uri: Uri) {
        takePersistablePermissionIfPossible(uri)
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingMedia = true, errorBannerMessage = null) }
            val result = MediaMetadataHelper.inspectVoiceover(appContext, uri)
            result.onSuccess { voiceover ->
                mutateProject { it.copy(voiceover = voiceover) }
                _uiState.update {
                    it.copy(
                        isImportingMedia = false,
                        statusBannerMessage = "Voiceover loaded: ${voiceover.displayName} (${TimeFormatter.formatTimestamp(voiceover.durationMs)})"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isImportingMedia = false,
                        errorBannerMessage = err.message ?: "Failed to import voiceover audio."
                    )
                }
            }
        }
    }

    fun removeVoiceover() {
        pausePlayback()
        mutateProject { it.copy(voiceover = null) }
    }

    fun importStoryboardUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        uris.forEach { takePersistablePermissionIfPossible(it) }
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingMedia = true, errorBannerMessage = null) }
            val inspected = uris.map { uri ->
                MediaMetadataHelper.inspectStoryboardItem(appContext, uri)
            }
            appendStoryboardAssets(inspected)
        }
    }

    fun importStoryboardFolder(treeUri: Uri) {
        takePersistablePermissionIfPossible(treeUri)
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingMedia = true, errorBannerMessage = null) }
            val items = withContext(Dispatchers.IO) {
                val root = DocumentFile.fromTreeUri(appContext, treeUri)
                if (root == null || !root.exists()) return@withContext emptyList<StoryboardAsset>()
                val collected = mutableListOf<DocumentFile>()
                fun walk(dir: DocumentFile, depth: Int) {
                    if (depth > 3) return
                    dir.listFiles().forEach { child ->
                        if (child.isDirectory) {
                            walk(child, depth + 1)
                        } else if (child.isFile) {
                            collected.add(child)
                        }
                    }
                }
                walk(root, 0)
                collected.map { doc ->
                    MediaMetadataHelper.inspectStoryboardItem(
                        context = appContext,
                        uri = doc.uri,
                        explicitName = doc.name,
                        explicitSize = doc.length()
                    )
                }
            }
            if (items.isEmpty()) {
                _uiState.update {
                    it.copy(
                        isImportingMedia = false,
                        errorBannerMessage = "No readable files found in the selected folder."
                    )
                }
            } else {
                appendStoryboardAssets(items)
            }
        }
    }

    private fun appendStoryboardAssets(newAssets: List<StoryboardAsset>) {
        mutateProject { proj ->
            proj.copy(storyboardAssets = proj.storyboardAssets + newAssets)
        }
        checkMemory()
        val validCount = newAssets.count { it.parseStatus == AssetParseStatus.VALID }
        val issueCount = newAssets.size - validCount
        val msg = if (issueCount == 0) {
            "Imported $validCount storyboard asset(s)."
        } else {
            "Imported ${newAssets.size} file(s): $validCount ready, $issueCount need attention below."
        }
        _uiState.update { it.copy(isImportingMedia = false, statusBannerMessage = msg) }
    }

    fun removeStoryboardAsset(assetId: String) {
        mutateProject { proj ->
            proj.copy(storyboardAssets = proj.storyboardAssets.filterNot { it.id == assetId })
        }
    }

    fun replaceStoryboardAsset(assetId: String, newUri: Uri) {
        takePersistablePermissionIfPossible(newUri)
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingMedia = true) }
            val inspected = MediaMetadataHelper.inspectStoryboardItem(appContext, newUri)
            mutateProject { proj ->
                proj.copy(
                    storyboardAssets = proj.storyboardAssets.map { old ->
                        if (old.id == assetId) inspected.copy(id = old.id) else old
                    }
                )
            }
            _uiState.update { it.copy(isImportingMedia = false) }
        }
    }

    fun assignManualTimestamp(assetId: String, timestampMs: Long) {
        mutateProject { proj ->
            proj.copy(
                storyboardAssets = proj.storyboardAssets.map { asset ->
                    if (asset.id == assetId &&
                        asset.parseStatus != AssetParseStatus.CORRUPT_MEDIA &&
                        asset.parseStatus != AssetParseStatus.UNSUPPORTED_FORMAT
                    ) {
                        asset.copy(
                            detectedTimestampMs = timestampMs.coerceAtLeast(0L),
                            parseStatus = AssetParseStatus.VALID,
                            parseMessage = null
                        )
                    } else {
                        asset
                    }
                }
            )
        }
    }

    fun shiftDuplicateAssetByOneSecond(assetId: String) {
        val target = _uiState.value.project.storyboardAssets.firstOrNull { it.id == assetId } ?: return
        val base = target.detectedTimestampMs ?: 0L
        val existingTimestamps = _uiState.value.project.storyboardAssets
            .mapNotNull { it.detectedTimestampMs }
            .toSet()
        var candidate = base + 1000L
        while (candidate in existingTimestamps) {
            candidate += 1000L
        }
        assignManualTimestamp(assetId, candidate)
    }

    fun setOpeningGapMode(mode: OpeningGapMode) {
        mutateProject(recordUndo = false) { proj ->
            proj.copy(projectSettings = proj.projectSettings.copy(openingGapMode = mode))
        }
    }

    fun setAllowExceedVoiceover(allow: Boolean) {
        mutateProject(recordUndo = false) { proj ->
            proj.copy(projectSettings = proj.projectSettings.copy(allowExceedVoiceover = allow))
        }
    }

    // --- STAGE 3: AUTOMATIC TIMELINE GENERATION ---

    fun buildTimeline() {
        val state = _uiState.value
        val voiceover = state.project.voiceover
        if (voiceover == null) {
            _uiState.update { it.copy(errorBannerMessage = "Please import a voiceover MP3 or WAV file first.") }
            return
        }
        if (state.parseAnalysis.duplicateGroups.isNotEmpty()) {
            _uiState.update { it.copy(errorBannerMessage = "Resolve duplicate timestamp conflicts before building the timeline.") }
            return
        }
        if (state.parseAnalysis.validAssets.isEmpty()) {
            _uiState.update { it.copy(errorBannerMessage = "Import at least one valid timestamped storyboard asset.") }
            return
        }

        val generated = TimelineGenerator.generate(
            assets = state.parseAnalysis.validAssets,
            voiceoverDurationMs = voiceover.durationMs,
            settings = state.project.projectSettings
        )

        if (generated.clips.isEmpty()) {
            _uiState.update {
                it.copy(errorBannerMessage = generated.warnings.firstOrNull() ?: "Could not generate timeline clips.")
            }
            return
        }

        mutateProject { proj ->
            proj.copy(timelineClips = generated.clips)
        }
        _uiState.update {
            it.copy(
                screen = AppScreen.WORKSPACE,
                activeTab = WorkspaceTab.CLIP_EDIT,
                selectedClipId = generated.clips.firstOrNull()?.id,
                playheadMs = 0L,
                timelineWarnings = generated.warnings,
                statusBannerMessage = "Timeline built: ${generated.clips.size} clip(s) synced to ${TimeFormatter.formatTimestamp(generated.totalDurationMs)}."
            )
        }
        playbackEngine.seekAllTo(0L, _uiState.value.project)
    }

    // --- STAGE 4: PLAYBACK & WORKSPACE ---

    fun togglePlayPause() {
        if (_uiState.value.isPlaying) {
            pausePlayback()
        } else {
            startPlayback()
        }
    }

    fun startPlayback() {
        val proj = _uiState.value.project
        val totalDur = proj.totalTimelineDurationMs
        if (totalDur <= 0L) return

        var startPos = _uiState.value.playheadMs
        if (startPos >= totalDur - 50L) {
            startPos = 0L
        }

        _uiState.update { it.copy(isPlaying = true, playheadMs = startPos) }
        playbackEngine.setPlaying(true, startPos, proj)

        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            var lastTickWall = System.currentTimeMillis()
            while (isActive && _uiState.value.isPlaying) {
                delay(16L)
                val now = System.currentTimeMillis()
                val dt = (now - lastTickWall).coerceIn(0L, 100L)
                lastTickWall = now

                val curProj = _uiState.value.project
                val dur = curProj.totalTimelineDurationMs.coerceAtLeast(1L)
                val nextPos = (_uiState.value.playheadMs + dt).coerceAtMost(dur)

                if (nextPos >= dur) {
                    _uiState.update { it.copy(playheadMs = dur, isPlaying = false) }
                    playbackEngine.setPlaying(false, dur, curProj)
                    break
                } else {
                    _uiState.update { it.copy(playheadMs = nextPos) }
                    playbackEngine.tick(nextPos, isPlaying = true, project = curProj)
                }
            }
        }
    }

    fun pausePlayback() {
        playbackJob?.cancel()
        if (_uiState.value.isPlaying) {
            _uiState.update { it.copy(isPlaying = false) }
        }
        playbackEngine.setPlaying(false, _uiState.value.playheadMs, _uiState.value.project)
    }

    fun seekTo(ms: Long) {
        val proj = _uiState.value.project
        val totalDur = proj.totalTimelineDurationMs.coerceAtLeast(0L)
        val clamped = ms.coerceIn(0L, totalDur)
        _uiState.update { it.copy(playheadMs = clamped) }
        playbackEngine.seekAllTo(clamped, proj)
        if (_uiState.value.isPlaying) {
            playbackEngine.setPlaying(true, clamped, proj)
        }
    }

    fun seekBy(deltaMs: Long) {
        seekTo(_uiState.value.playheadMs + deltaMs)
    }

    fun setAspectRatio(preset: AspectRatioPreset) {
        mutateProject { proj ->
            val updatedExport = when (preset) {
                AspectRatioPreset.RATIO_16_9 -> proj.exportConfig.copy(
                    resolutionPreset = com.example.model.ExportResolutionPreset.FHD_1080P
                )
                AspectRatioPreset.RATIO_9_16 -> proj.exportConfig.copy(
                    resolutionPreset = com.example.model.ExportResolutionPreset.VERTICAL_1080X1920
                )
                AspectRatioPreset.RATIO_1_1 -> proj.exportConfig.copy(
                    resolutionPreset = com.example.model.ExportResolutionPreset.SQUARE_1080
                )
            }
            proj.copy(aspectRatio = preset, exportConfig = updatedExport)
        }
    }

    fun setFullscreenPreview(fullscreen: Boolean) {
        _uiState.update { it.copy(isFullscreenPreview = fullscreen) }
    }

    fun zoomTimelineIn() {
        _uiState.update {
            it.copy(timelineZoomPxPerSec = (it.timelineZoomPxPerSec * 1.25f).coerceIn(20f, 240f))
        }
    }

    fun zoomTimelineOut() {
        _uiState.update {
            it.copy(timelineZoomPxPerSec = (it.timelineZoomPxPerSec / 1.25f).coerceIn(20f, 240f))
        }
    }

    // --- STAGE 5: TIMELINE, IMAGE & VIDEO CLIP EDITING ---

    fun selectClip(clipId: String) {
        _uiState.update { it.copy(selectedClipId = clipId, activeTab = WorkspaceTab.CLIP_EDIT) }
    }

    fun updateClip(clipId: String, updater: (TimelineClip) -> TimelineClip) {
        mutateProject { proj ->
            val updatedClips = proj.timelineClips.map { clip ->
                if (clip.id == clipId) updater(clip) else clip
            }
            proj.copy(timelineClips = updatedClips)
        }
    }

    fun resetClipTransforms(clipId: String) {
        updateClip(clipId) { clip ->
            clip.copy(
                scale = 1.0f,
                zoom = 1.0f,
                positionX = 0f,
                positionY = 0f,
                rotationDegrees = 0f,
                fitMode = FitMode.FILL,
                kenBurnsPreset = KenBurnsPreset.NONE
            )
        }
    }

    fun updateClipTiming(clipId: String, newStartMs: Long, newEndMs: Long) {
        val minDuration = 200L
        val safeStart = newStartMs.coerceAtLeast(0L)
        val safeEnd = newEndMs.coerceAtLeast(safeStart + minDuration)
        mutateProject { proj ->
            val maxAllowed = if (proj.projectSettings.allowExceedVoiceover) {
                Long.MAX_VALUE
            } else {
                proj.voiceover?.durationMs ?: Long.MAX_VALUE
            }
            val clampedEnd = safeEnd.coerceAtMost(maxAllowed).coerceAtLeast(safeStart + minDuration)
            val updated = proj.timelineClips.map { clip ->
                if (clip.id == clipId) {
                    val slot = clampedEnd - safeStart
                    val adjustedTrimEnd = if (clip.mediaType == MediaType.VIDEO && clip.sourceDurationMs > 0L) {
                        val neededSrc = (slot * clip.speed).toLong()
                        (clip.trimStartMs + neededSrc).coerceIn(clip.trimStartMs + 100L, clip.sourceDurationMs)
                    } else clip.trimEndMs
                    clip.copy(startMs = safeStart, endMs = clampedEnd, trimEndMs = adjustedTrimEnd)
                } else {
                    clip
                }
            }.sortedBy { it.startMs }
            proj.copy(timelineClips = updated)
        }
    }

    fun updateVideoTrimAndSpeed(
        clipId: String,
        trimStartMs: Long,
        trimEndMs: Long,
        speed: Float
    ) {
        updateClip(clipId) { clip ->
            val srcDur = clip.sourceDurationMs.coerceAtLeast(500L)
            val safeSpeed = speed.coerceIn(0.25f, 4.0f)
            val safeTrimStart = trimStartMs.coerceIn(0L, (srcDur - 200L).coerceAtLeast(0L))
            val safeTrimEnd = trimEndMs.coerceIn(safeTrimStart + 200L, srcDur)
            val newPlayDuration = ((safeTrimEnd - safeTrimStart) / safeSpeed).toLong().coerceAtLeast(200L)
            clip.copy(
                trimStartMs = safeTrimStart,
                trimEndMs = safeTrimEnd,
                speed = safeSpeed,
                endMs = clip.startMs + newPlayDuration
            )
        }
    }

    fun splitClipAtPlayhead() {
        val state = _uiState.value
        val pos = state.playheadMs
        val target = state.project.timelineClips.firstOrNull { clip ->
            (clip.id == state.selectedClipId || state.selectedClipId == null) &&
                pos > clip.startMs + 200L && pos < clip.endMs - 200L
        } ?: state.project.timelineClips.firstOrNull { clip ->
            pos > clip.startMs + 200L && pos < clip.endMs - 200L
        }

        if (target == null) {
            _uiState.update {
                it.copy(errorBannerMessage = "Move the playhead inside a clip (at least 0.2s from edges) to split.")
            }
            return
        }

        val leftDuration = pos - target.startMs
        val leftTrimEnd = if (target.mediaType == MediaType.VIDEO) {
            (target.trimStartMs + (leftDuration * target.speed).toLong())
                .coerceAtMost(target.trimEndMs.coerceAtLeast(target.trimStartMs + 100L))
        } else target.trimEndMs

        val leftClip = target.copy(
            endMs = pos,
            trimEndMs = leftTrimEnd
        )
        val rightClip = target.copy(
            id = UUID.randomUUID().toString(),
            startMs = pos,
            trimStartMs = if (target.mediaType == MediaType.VIDEO) leftTrimEnd else target.trimStartMs
        )

        mutateProject { proj ->
            val nextClips = proj.timelineClips.flatMap { c ->
                if (c.id == target.id) listOf(leftClip, rightClip) else listOf(c)
            }
            proj.copy(timelineClips = nextClips)
        }
        _uiState.update {
            it.copy(
                selectedClipId = rightClip.id,
                statusBannerMessage = "Split \"${target.displayName}\" at ${TimeFormatter.formatTimestamp(pos, true)}"
            )
        }
    }

    fun deleteClip(clipId: String, ripple: Boolean = true) {
        mutateProject { proj ->
            val target = proj.timelineClips.firstOrNull { it.id == clipId } ?: return@mutateProject proj
            val deletedDur = target.durationMs
            val remaining = proj.timelineClips.filterNot { it.id == clipId }
            val adjusted = if (ripple) {
                remaining.map { c ->
                    if (c.startMs >= target.endMs) {
                        c.copy(
                            startMs = (c.startMs - deletedDur).coerceAtLeast(0L),
                            endMs = (c.endMs - deletedDur).coerceAtLeast(200L)
                        )
                    } else c
                }
            } else remaining
            proj.copy(timelineClips = adjusted)
        }
    }

    fun moveClipInOrder(clipId: String, direction: Int) {
        mutateProject { proj ->
            val list = proj.timelineClips.toMutableList()
            val idx = list.indexOfFirst { it.id == clipId }
            val swapIdx = idx + direction
            if (idx < 0 || swapIdx !in list.indices) return@mutateProject proj

            val a = list[idx]
            val b = list[swapIdx]
            // Swap order sequentially while keeping total slot boundaries aligned
            val first = minOf(idx, swapIdx)
            val second = maxOf(idx, swapIdx)
            val c1 = list[first]
            val c2 = list[second]
            val start = c1.startMs
            val dur2 = c2.durationMs
            val dur1 = c1.durationMs

            list[first] = c2.copy(startMs = start, endMs = start + dur2)
            list[second] = c1.copy(startMs = start + dur2, endMs = start + dur2 + dur1)
            proj.copy(timelineClips = list)
        }
    }

    // --- STAGE 6: AUDIO MIXER ---

    fun updateVoiceoverConfig(updater: (VoiceoverTrackConfig) -> VoiceoverTrackConfig) {
        mutateProject { proj ->
            proj.copy(voiceoverConfig = updater(proj.voiceoverConfig))
        }
        playbackEngine.updateVolumes(_uiState.value.playheadMs, _uiState.value.project)
    }

    fun importBackgroundMusic(uri: Uri) {
        takePersistablePermissionIfPossible(uri)
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingMedia = true) }
            val result = MediaMetadataHelper.inspectAudioClipDurationAndPeaks(appContext, uri, buckets = 80)
            result.onSuccess { (info, dur, peaks) ->
                mutateProject { proj ->
                    proj.copy(
                        musicConfig = MusicTrackConfig(
                            uriString = uri.toString(),
                            displayName = info.displayName,
                            durationMs = dur,
                            waveformPeaks = peaks
                        )
                    )
                }
                _uiState.update {
                    it.copy(
                        isImportingMedia = false,
                        statusBannerMessage = "Music added: ${info.displayName}"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isImportingMedia = false,
                        errorBannerMessage = err.message ?: "Could not import background music."
                    )
                }
            }
        }
    }

    fun updateMusicConfig(updater: (MusicTrackConfig) -> MusicTrackConfig) {
        mutateProject { proj ->
            val current = proj.musicConfig ?: return@mutateProject proj
            proj.copy(musicConfig = updater(current))
        }
        playbackEngine.updateVolumes(_uiState.value.playheadMs, _uiState.value.project)
    }

    fun removeBackgroundMusic() {
        mutateProject { it.copy(musicConfig = null) }
    }

    fun importSfxClip(uri: Uri) {
        takePersistablePermissionIfPossible(uri)
        val atMs = _uiState.value.playheadMs
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingMedia = true) }
            val result = MediaMetadataHelper.inspectAudioClipDurationAndPeaks(appContext, uri, buckets = 24)
            result.onSuccess { (info, dur, _) ->
                val sfx = SfxClip(
                    uriString = uri.toString(),
                    displayName = info.displayName,
                    sourceDurationMs = dur,
                    timelineStartMs = atMs,
                    trimStartMs = 0L,
                    trimEndMs = dur
                )
                mutateProject { proj ->
                    proj.copy(sfxClips = (proj.sfxClips + sfx).sortedBy { it.timelineStartMs })
                }
                _uiState.update {
                    it.copy(
                        isImportingMedia = false,
                        statusBannerMessage = "SFX \"${info.displayName}\" placed at ${TimeFormatter.formatTimestamp(atMs, true)}"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isImportingMedia = false,
                        errorBannerMessage = err.message ?: "Could not import sound effect."
                    )
                }
            }
        }
    }

    fun updateSfxClip(id: String, updater: (SfxClip) -> SfxClip) {
        mutateProject { proj ->
            proj.copy(
                sfxClips = proj.sfxClips.map { if (it.id == id) updater(it) else it }
                    .sortedBy { it.timelineStartMs }
            )
        }
    }

    fun removeSfxClip(id: String) {
        mutateProject { proj ->
            proj.copy(sfxClips = proj.sfxClips.filterNot { it.id == id })
        }
    }

    // --- CAPTIONS & SUBTITLES ---

    fun importSrtFile(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: throw IllegalStateException("Could not open SRT file.")
                }
            }.onSuccess { text ->
                val parsed = SrtParser.parse(text)
                if (parsed.isEmpty()) {
                    _uiState.update {
                        it.copy(errorBannerMessage = "No valid SRT subtitle cues found in selected file.")
                    }
                } else {
                    mutateProject { proj ->
                        proj.copy(subtitleCues = parsed)
                    }
                    _uiState.update {
                        it.copy(statusBannerMessage = "Imported ${parsed.size} subtitle cue(s) from SRT.")
                    }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(errorBannerMessage = err.message ?: "Failed to read SRT file.")
                }
            }
        }
    }

    fun addSubtitleCue(startMs: Long = _uiState.value.playheadMs, text: String = "New caption") {
        val total = _uiState.value.project.totalTimelineDurationMs.coerceAtLeast(3000L)
        val safeStart = startMs.coerceIn(0L, (total - 500L).coerceAtLeast(0L))
        val safeEnd = (safeStart + 2500L).coerceAtMost(total)
        val cue = SubtitleCue(startMs = safeStart, endMs = safeEnd, text = text)
        mutateProject { proj ->
            proj.copy(subtitleCues = (proj.subtitleCues + cue).sortedBy { it.startMs })
        }
    }

    fun updateSubtitleCue(cue: SubtitleCue) {
        mutateProject { proj ->
            proj.copy(
                subtitleCues = proj.subtitleCues.map { if (it.id == cue.id) cue else it }
                    .sortedBy { it.startMs }
            )
        }
    }

    fun deleteSubtitleCue(id: String) {
        mutateProject { proj ->
            proj.copy(subtitleCues = proj.subtitleCues.filterNot { it.id == id })
        }
    }

    fun updateSubtitleStyle(updater: (SubtitleStyle) -> SubtitleStyle) {
        mutateProject { proj ->
            proj.copy(subtitleStyle = updater(proj.subtitleStyle))
        }
    }

    // --- STAGE 7: LOCAL VIDEO EXPORT ---

    fun updateExportConfig(updater: (ExportConfig) -> ExportConfig) {
        mutateProject(recordUndo = false) { proj ->
            proj.copy(exportConfig = updater(proj.exportConfig))
        }
    }

    fun startExport() {
        pausePlayback()
        val proj = _uiState.value.project
        viewModelScope.launch {
            ExportEngine.startExport(appContext, proj)
        }
    }

    fun cancelExport() {
        ExportEngine.cancelExport()
    }

    fun clearExportResult() {
        ExportEngine.resetState()
    }

    fun downloadRenderedVideo(onNeedsPicker: (suggestedName: String, mimeType: String) -> Unit) {
        viewModelScope.launch {
            when (val outcome = ExportEngine.downloadToDeviceDownloads(appContext)) {
                is ExportEngine.SaveActionOutcome.Saved -> {
                    _uiState.update {
                        it.copy(
                            statusBannerMessage = "Download started. Saved MP4 to ${outcome.locationLabel} (${TimeFormatter.formatFileSize(outcome.bytesWritten)}).",
                            errorBannerMessage = null
                        )
                    }
                }
                is ExportEngine.SaveActionOutcome.NeedsDocumentPicker -> {
                    onNeedsPicker(outcome.suggestedFileName, outcome.mimeType)
                }
                is ExportEngine.SaveActionOutcome.Failed -> {
                    _uiState.update { it.copy(errorBannerMessage = outcome.message) }
                }
            }
        }
    }

    fun saveRenderedVideoToGallery(onNeedsPicker: (suggestedName: String, mimeType: String) -> Unit) {
        viewModelScope.launch {
            when (val outcome = ExportEngine.saveToDeviceGallery(appContext)) {
                is ExportEngine.SaveActionOutcome.Saved -> {
                    _uiState.update {
                        it.copy(
                            statusBannerMessage = "Saved video to ${outcome.locationLabel} (${TimeFormatter.formatFileSize(outcome.bytesWritten)}).",
                            errorBannerMessage = null
                        )
                    }
                }
                is ExportEngine.SaveActionOutcome.NeedsDocumentPicker -> {
                    onNeedsPicker(outcome.suggestedFileName, outcome.mimeType)
                }
                is ExportEngine.SaveActionOutcome.Failed -> {
                    _uiState.update { it.copy(errorBannerMessage = outcome.message) }
                }
            }
        }
    }

    fun saveRenderedVideoToUri(destinationUri: Uri) {
        viewModelScope.launch {
            when (val outcome = ExportEngine.saveToCustomUri(appContext, destinationUri)) {
                is ExportEngine.SaveActionOutcome.Saved -> {
                    _uiState.update {
                        it.copy(
                            statusBannerMessage = "Download started. Saved video as ${outcome.locationLabel} (${TimeFormatter.formatFileSize(outcome.bytesWritten)}).",
                            errorBannerMessage = null
                        )
                    }
                }
                is ExportEngine.SaveActionOutcome.NeedsDocumentPicker -> Unit
                is ExportEngine.SaveActionOutcome.Failed -> {
                    _uiState.update { it.copy(errorBannerMessage = outcome.message) }
                }
            }
        }
    }

    fun reportExportError(message: String) {
        _uiState.update { it.copy(errorBannerMessage = message) }
    }
}
