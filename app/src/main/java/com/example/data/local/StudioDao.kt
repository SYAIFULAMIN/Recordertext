package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.model.VideoPart
import kotlinx.coroutines.flow.Flow

@Dao
interface StudioDao {

    @Query("SELECT * FROM recordings ORDER BY createdAt DESC")
    fun observeAllRecordings(): Flow<List<RecordingEntity>>

    @Query("SELECT * FROM recordings WHERE id = :id")
    fun observeRecordingById(id: Long): Flow<RecordingEntity?>

    @Query("SELECT * FROM recordings WHERE id = :id")
    suspend fun getRecording(id: Long): RecordingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecording(recording: RecordingEntity): Long

    @Query("UPDATE recordings SET title = :title WHERE id = :id")
    suspend fun renameRecording(id: Long, title: String)

    @Query("DELETE FROM recordings WHERE id = :id")
    suspend fun deleteRecordingById(id: Long)

    @Query("SELECT * FROM scripts ORDER BY updatedAt DESC")
    fun observeAllScripts(): Flow<List<ScriptEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScript(script: ScriptEntity): Long

    @Update
    suspend fun updateScript(script: ScriptEntity)

    @Query("DELETE FROM scripts WHERE id = :id")
    suspend fun deleteScriptById(id: Long)

    @Query("SELECT * FROM video_projects ORDER BY createdAt DESC")
    fun observeVideoProjects(): Flow<List<VideoProjectEntity>>

    @Query("SELECT * FROM video_projects WHERE id = :id")
    fun observeVideoProject(id: Long): Flow<VideoProjectEntity?>

    @Insert
    suspend fun insertVideoProject(project: VideoProjectEntity): Long

    @Query("DELETE FROM video_projects WHERE id = :id")
    suspend fun deleteVideoProject(id: Long)

    @Query("UPDATE video_projects SET sourceVolume = :volume WHERE id = :id")
    suspend fun setSourceVolume(id: Long, volume: Float)

    @Query("SELECT partsJson FROM video_projects WHERE id = :id")
    suspend fun getVideoParts(id: Long): String?

    @Query("UPDATE video_projects SET partsJson = :partsJson WHERE id = :id")
    suspend fun setVideoParts(id: Long, partsJson: String)

    /** Mengembalikan bagian sebelum dan sesudah perubahan. */
    @Transaction
    suspend fun updateVideoParts(id: Long, change: (List<VideoPart>) -> List<VideoPart>): Pair<List<VideoPart>, List<VideoPart>> {
        val before = VideoPart.decode(getVideoParts(id) ?: "[]")
        val after = change(before)
        setVideoParts(id, VideoPart.encode(after))
        return before to after
    }
}
