package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.model.VideoPart

@Entity(tableName = "recordings")
data class RecordingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    /** File yang diputar dan dibagikan. */
    val filePath: String,
    val durationMs: Long,
    val createdAt: Long = System.currentTimeMillis(),
    val scriptText: String,
    val timedSegmentsJson: String,
    val wpmUsed: Int,
    val syncMode: String,
    val wordCount: Int,
    val waveformCsv: String,
    /** File sebelum equalizer. Null berarti [filePath] belum memakai equalizer. */
    val sourcePath: String? = null,
    /** Setelan equalizer yang terpasang, format EqSettings.encode(). */
    val eqGains: String? = null,
    /** Nama NoiseReductionLevel bila rekaman ini hasil "Hilangkan noise". */
    val noiseLevel: String? = null
) {
    val rawPath: String get() = sourcePath ?: filePath
}

@Entity(tableName = "scripts")
data class ScriptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val content: String,
    val wordCount: Int,
    val preferredWpm: Int,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "video_projects")
data class VideoProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val isLandscape: Boolean,
    val partsJson: String,
    val createdAt: Long = System.currentTimeMillis(),
    /** Video impor yang diisi suara. Null berarti video direkam dengan kamera. */
    val sourcePath: String? = null,
    /** Keras suara asli video impor, 0 sampai 1. */
    val sourceVolume: Float = 0f
) {
    val parts: List<VideoPart> get() = VideoPart.decode(partsJson)
}
