package com.example.data

import com.example.model.AutoEditorProject
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

data class SavedProjectSummary(
    val id: String,
    val name: String,
    val durationMs: Long,
    val assetCount: Int,
    val clipCount: Int,
    val updatedAtMs: Long
)

class ProjectRepository(private val dao: ProjectDao) {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val adapter = moshi.adapter(AutoEditorProject::class.java)

    val savedProjects: Flow<List<SavedProjectSummary>> = dao.observeAllProjects()
        .map { list ->
            list.map { entity ->
                SavedProjectSummary(
                    id = entity.id,
                    name = entity.name,
                    durationMs = entity.durationMs,
                    assetCount = entity.assetCount,
                    clipCount = entity.clipCount,
                    updatedAtMs = entity.updatedAtMs
                )
            }
        }

    suspend fun saveProject(project: AutoEditorProject) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val updated = project.copy(updatedAtMs = now)
        val json = adapter.toJson(updated)
        dao.upsertProject(
            ProjectEntity(
                id = updated.id,
                name = updated.name,
                durationMs = updated.totalTimelineDurationMs,
                assetCount = updated.storyboardAssets.size,
                clipCount = updated.timelineClips.size,
                updatedAtMs = now,
                projectJson = json
            )
        )
    }

    suspend fun loadProject(id: String): AutoEditorProject? = withContext(Dispatchers.IO) {
        val entity = dao.getProjectById(id) ?: return@withContext null
        runCatching { adapter.fromJson(entity.projectJson) }.getOrNull()
    }

    suspend fun loadMostRecentProject(): AutoEditorProject? = withContext(Dispatchers.IO) {
        val entity = dao.getMostRecentProject() ?: return@withContext null
        runCatching { adapter.fromJson(entity.projectJson) }.getOrNull()
    }

    suspend fun deleteProject(id: String) = withContext(Dispatchers.IO) {
        dao.deleteProjectById(id)
    }
}
