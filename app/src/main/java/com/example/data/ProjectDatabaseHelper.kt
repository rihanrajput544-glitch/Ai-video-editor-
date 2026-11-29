package com.example.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class ProjectRecord(
    val id: String,
    val name: String,
    val durationMs: Long,
    val assetCount: Int,
    val clipCount: Int,
    val updatedAtMs: Long,
    val projectJson: String
)

class ProjectDatabaseHelper(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_PROJECTS (
                $COL_ID TEXT PRIMARY KEY NOT NULL,
                $COL_NAME TEXT NOT NULL,
                $COL_DURATION_MS INTEGER NOT NULL,
                $COL_ASSET_COUNT INTEGER NOT NULL,
                $COL_CLIP_COUNT INTEGER NOT NULL,
                $COL_UPDATED_AT_MS INTEGER NOT NULL,
                $COL_PROJECT_JSON TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
    }

    fun getAllProjectsOrdered(): List<ProjectRecord> {
        val list = mutableListOf<ProjectRecord>()
        readableDatabase.query(
            TABLE_PROJECTS,
            null,
            null,
            null,
            null,
            null,
            "$COL_UPDATED_AT_MS DESC"
        ).use { cursor ->
            val idxId = cursor.getColumnIndexOrThrow(COL_ID)
            val idxName = cursor.getColumnIndexOrThrow(COL_NAME)
            val idxDur = cursor.getColumnIndexOrThrow(COL_DURATION_MS)
            val idxAsset = cursor.getColumnIndexOrThrow(COL_ASSET_COUNT)
            val idxClip = cursor.getColumnIndexOrThrow(COL_CLIP_COUNT)
            val idxUpdated = cursor.getColumnIndexOrThrow(COL_UPDATED_AT_MS)
            val idxJson = cursor.getColumnIndexOrThrow(COL_PROJECT_JSON)

            while (cursor.moveToNext()) {
                list += ProjectRecord(
                    id = cursor.getString(idxId),
                    name = cursor.getString(idxName),
                    durationMs = cursor.getLong(idxDur),
                    assetCount = cursor.getInt(idxAsset),
                    clipCount = cursor.getInt(idxClip),
                    updatedAtMs = cursor.getLong(idxUpdated),
                    projectJson = cursor.getString(idxJson)
                )
            }
        }
        return list
    }

    fun getProjectById(id: String): ProjectRecord? {
        readableDatabase.query(
            TABLE_PROJECTS,
            null,
            "$COL_ID = ?",
            arrayOf(id),
            null,
            null,
            null,
            "1"
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return ProjectRecord(
                id = cursor.getString(cursor.getColumnIndexOrThrow(COL_ID)),
                name = cursor.getString(cursor.getColumnIndexOrThrow(COL_NAME)),
                durationMs = cursor.getLong(cursor.getColumnIndexOrThrow(COL_DURATION_MS)),
                assetCount = cursor.getInt(cursor.getColumnIndexOrThrow(COL_ASSET_COUNT)),
                clipCount = cursor.getInt(cursor.getColumnIndexOrThrow(COL_CLIP_COUNT)),
                updatedAtMs = cursor.getLong(cursor.getColumnIndexOrThrow(COL_UPDATED_AT_MS)),
                projectJson = cursor.getString(cursor.getColumnIndexOrThrow(COL_PROJECT_JSON))
            )
        }
    }

    fun getMostRecentProject(): ProjectRecord? {
        readableDatabase.query(
            TABLE_PROJECTS,
            null,
            null,
            null,
            null,
            null,
            "$COL_UPDATED_AT_MS DESC",
            "1"
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return ProjectRecord(
                id = cursor.getString(cursor.getColumnIndexOrThrow(COL_ID)),
                name = cursor.getString(cursor.getColumnIndexOrThrow(COL_NAME)),
                durationMs = cursor.getLong(cursor.getColumnIndexOrThrow(COL_DURATION_MS)),
                assetCount = cursor.getInt(cursor.getColumnIndexOrThrow(COL_ASSET_COUNT)),
                clipCount = cursor.getInt(cursor.getColumnIndexOrThrow(COL_CLIP_COUNT)),
                updatedAtMs = cursor.getLong(cursor.getColumnIndexOrThrow(COL_UPDATED_AT_MS)),
                projectJson = cursor.getString(cursor.getColumnIndexOrThrow(COL_PROJECT_JSON))
            )
        }
    }

    fun upsertProject(record: ProjectRecord) {
        val values = ContentValues().apply {
            put(COL_ID, record.id)
            put(COL_NAME, record.name)
            put(COL_DURATION_MS, record.durationMs)
            put(COL_ASSET_COUNT, record.assetCount)
            put(COL_CLIP_COUNT, record.clipCount)
            put(COL_UPDATED_AT_MS, record.updatedAtMs)
            put(COL_PROJECT_JSON, record.projectJson)
        }
        writableDatabase.insertWithOnConflict(
            TABLE_PROJECTS,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun deleteProjectById(id: String) {
        writableDatabase.delete(TABLE_PROJECTS, "$COL_ID = ?", arrayOf(id))
    }

    companion object {
        private const val DB_NAME = "autoeditor_v2_local.db"
        private const val DB_VERSION = 1
        private const val TABLE_PROJECTS = "projects"
        private const val COL_ID = "id"
        private const val COL_NAME = "name"
        private const val COL_DURATION_MS = "duration_ms"
        private const val COL_ASSET_COUNT = "asset_count"
        private const val COL_CLIP_COUNT = "clip_count"
        private const val COL_UPDATED_AT_MS = "updated_at_ms"
        private const val COL_PROJECT_JSON = "project_json"

        @Volatile
        private var INSTANCE: ProjectDatabaseHelper? = null

        fun getInstance(context: Context): ProjectDatabaseHelper {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ProjectDatabaseHelper(context).also { INSTANCE = it }
            }
        }
    }
}
