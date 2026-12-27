package com.example.data.repository

import com.example.data.local.RecordingEntity
import com.example.data.local.ScriptEntity
import com.example.data.local.StudioDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class StudioRepository(private val dao: StudioDao) {

    val recordings: Flow<List<RecordingEntity>> = dao.observeAllRecordings()
    val scripts: Flow<List<ScriptEntity>> = dao.observeAllScripts()

    fun observeRecording(id: Long): Flow<RecordingEntity?> = dao.observeRecordingById(id)

    suspend fun getRecording(id: Long): RecordingEntity? = dao.getRecording(id)

    suspend fun saveRecording(recording: RecordingEntity): Long = dao.insertRecording(recording)

    suspend fun renameRecording(id: Long, newTitle: String) = dao.renameRecording(id, newTitle)

    suspend fun deleteRecording(recording: RecordingEntity) {
        dao.deleteRecordingById(recording.id)
        withContext(Dispatchers.IO) {
            setOf(recording.filePath, recording.rawPath).forEach { File(it).delete() }
        }
    }

    suspend fun saveScript(script: ScriptEntity): Long {
        return if (script.id == 0L) {
            dao.insertScript(script)
        } else {
            dao.updateScript(script)
            script.id
        }
    }

    suspend fun deleteScript(id: Long) = dao.deleteScriptById(id)
}
