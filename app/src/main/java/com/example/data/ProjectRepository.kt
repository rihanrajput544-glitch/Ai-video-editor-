package com.example.data

import android.content.Context
import com.example.model.AutoEditorProject
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class SavedProjectSummary(
    val id: String,
    val name: String,
    val durationMs: Long,
    val assetCount: Int,
    val clipCount: Int,
    val updatedAtMs: Long
)

class ProjectRepository(context: Context) {

    private val dbHelper = ProjectDatabaseHelper.getInstance(context)

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val adapter = moshi.adapter(AutoEditorProject::class.java)

    private val _savedProjects = MutableStateFlow<List<SavedProjectSummary>>(emptyList())
    val savedProjects: Flow<List<SavedProjectSummary>> = _savedProjects.asStateFlow()

    suspend fun refreshProjects() = withContext(Dispatchers.IO) {
        _savedProjects.value = dbHelper.getAllProjectsOrdered().map { rec ->
            SavedProjectSummary(
                id = rec.id,
                name = rec.name,
                durationMs = rec.durationMs,
                assetCount = rec.assetCount,
                clipCount = rec.clipCount,
                updatedAtMs = rec.updatedAtMs
            )
        }
    }

    suspend fun saveProject(project: AutoEditorProject) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val updated = project.copy(updatedAtMs = now)
        val json = adapter.toJson(updated)
        dbHelper.upsertProject(
            ProjectRecord(
                id = updated.id,
                name = updated.name,
                durationMs = updated.totalTimelineDurationMs,
                assetCount = updated.storyboardAssets.size,
                clipCount = updated.timelineClips.size,
                updatedAtMs = now,
                projectJson = json
            )
        )
        refreshProjects()
    }

    suspend fun loadProject(id: String): AutoEditorProject? = withContext(Dispatchers.IO) {
        val record = dbHelper.getProjectById(id) ?: return@withContext null
        runCatching { adapter.fromJson(record.projectJson) }.getOrNull()
    }

    suspend fun loadMostRecentProject(): AutoEditorProject? = withContext(Dispatchers.IO) {
        refreshProjects()
        val record = dbHelper.getMostRecentProject() ?: return@withContext null
        runCatching { adapter.fromJson(record.projectJson) }.getOrNull()
    }

    suspend fun deleteProject(id: String) = withContext(Dispatchers.IO) {
        dbHelper.deleteProjectById(id)
        refreshProjects()
    }
}
