package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import com.example.ui.components.FeedbackBanners
import com.example.ui.components.ProjectManagerPanel
import com.example.ui.components.StudioHeader
import com.example.ui.screens.ImportScreen
import com.example.ui.screens.WorkspaceScreen
import com.example.ui.theme.AutoEditorTheme
import com.example.ui.theme.StudioBg
import com.example.ui.theme.StudioCard
import com.example.viewmodel.AppScreen
import com.example.viewmodel.EditorViewModel
import com.example.viewmodel.WorkspaceTab

class MainActivity : ComponentActivity() {

    @kotlin.OptIn(ExperimentalMaterial3Api::class)
    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AutoEditorTheme {
                val editorViewModel: EditorViewModel = viewModel()
                val uiState by editorViewModel.uiState.collectAsStateWithLifecycle()
                val exportState by editorViewModel.exportState.collectAsStateWithLifecycle()
                val savedProjects by editorViewModel.savedProjects.collectAsStateWithLifecycle()
                var showProjectsSheet by remember { mutableStateOf(false) }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(StudioBg)
                ) {
                    StudioHeader(
                        projectName = uiState.project.name,
                        isWorkspace = uiState.screen == AppScreen.WORKSPACE,
                        canUndo = uiState.canUndo,
                        canRedo = uiState.canRedo,
                        onBackToImport = { editorViewModel.navigateTo(AppScreen.IMPORT) },
                        onUndo = editorViewModel::undo,
                        onRedo = editorViewModel::redo,
                        onOpenProjects = {
                            if (uiState.screen == AppScreen.WORKSPACE) {
                                editorViewModel.selectWorkspaceTab(WorkspaceTab.PROJECTS)
                            } else {
                                showProjectsSheet = true
                            }
                        },
                        onSaveProject = editorViewModel::saveProjectNow,
                        onNewProject = editorViewModel::createNewProject
                    )

                    FeedbackBanners(
                        errorBanner = uiState.errorBannerMessage,
                        statusBanner = uiState.statusBannerMessage,
                        lowMemoryWarning = uiState.lowMemoryWarning,
                        onDismissError = editorViewModel::dismissErrorBanner,
                        onDismissStatus = editorViewModel::dismissStatusBanner,
                        onDismissMemory = editorViewModel::dismissLowMemoryWarning
                    )

                    when (uiState.screen) {
                        AppScreen.IMPORT -> {
                            ImportScreen(
                                uiState = uiState,
                                onImportVoiceover = editorViewModel::importVoiceover,
                                onRemoveVoiceover = editorViewModel::removeVoiceover,
                                onImportStoryboardFiles = editorViewModel::importStoryboardUris,
                                onImportStoryboardFolder = editorViewModel::importStoryboardFolder,
                                onReplaceStoryboardAsset = editorViewModel::replaceStoryboardAsset,
                                onRemoveStoryboardAsset = editorViewModel::removeStoryboardAsset,
                                onAssignTimestamp = editorViewModel::assignManualTimestamp,
                                onShiftDuplicate = editorViewModel::shiftDuplicateAssetByOneSecond,
                                onSetOpeningGapMode = editorViewModel::setOpeningGapMode,
                                onSetAllowExceedVoiceover = editorViewModel::setAllowExceedVoiceover,
                                onBuildTimeline = editorViewModel::buildTimeline
                            )
                        }

                        AppScreen.WORKSPACE -> {
                            WorkspaceScreen(
                                uiState = uiState,
                                exportState = exportState,
                                savedProjects = savedProjects,
                                playbackEngine = editorViewModel.playbackEngine,
                                viewModel = editorViewModel,
                                onBackToImport = { editorViewModel.navigateTo(AppScreen.IMPORT) }
                            )
                        }
                    }
                }

                if (showProjectsSheet) {
                    ModalBottomSheet(
                        onDismissRequest = { showProjectsSheet = false },
                        containerColor = StudioCard
                    ) {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            ProjectManagerPanel(
                                uiState = uiState,
                                savedProjects = savedProjects,
                                onRenameProject = editorViewModel::setProjectName,
                                onSaveProject = editorViewModel::saveProjectNow,
                                onNewProject = {
                                    editorViewModel.createNewProject()
                                    showProjectsSheet = false
                                },
                                onLoadProject = { id ->
                                    editorViewModel.loadProject(id)
                                    showProjectsSheet = false
                                },
                                onDeleteProject = editorViewModel::deleteSavedProject
                            )
                        }
                    }
                }
            }
        }
    }
}
