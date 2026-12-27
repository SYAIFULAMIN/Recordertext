package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "recordings")
data class RecordingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val filePath: String,
    val durationMs: Long,
    val createdAt: Long = System.currentTimeMillis(),
    val scriptText: String,
    val timedSegmentsJson: String,
    val wpmUsed: Int,
    val syncMode: String,
    val wordCount: Int,
    val waveformCsv: String
)

@Entity(tableName = "scripts")
data class ScriptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val content: String,
    val wordCount: Int,
    val preferredWpm: Int,
    val updatedAt: Long = System.currentTimeMillis()
)
