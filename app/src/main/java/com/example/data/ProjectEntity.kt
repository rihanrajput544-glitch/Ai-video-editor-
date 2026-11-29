package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val durationMs: Long,
    val assetCount: Int,
    val clipCount: Int,
    val updatedAtMs: Long,
    val projectJson: String
)
