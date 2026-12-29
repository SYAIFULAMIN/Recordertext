package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.audio.NoiseReductionLevel
import com.example.audio.EqPreset
import com.example.audio.EqSettings
import com.example.data.model.ScriptTimingEngine
import com.example.data.model.SyncMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.studioDataStore: DataStore<Preferences> by preferencesDataStore(name = "nara_studio_prefs")

data class TeleprompterSettings(
    val wpm: Int = ScriptTimingEngine.DEFAULT_WPM,
    val fontSizeSp: Int = 24,
    val countdownEnabled: Boolean = true,
    val syncMode: SyncMode = SyncMode.AUTO,
    val focusDimmingEnabled: Boolean = true,
    val eyeFocusEnabled: Boolean = true,
    val isBackCamera: Boolean = false,
    val toneMarksEnabled: Boolean = true,
    val isLightTheme: Boolean = false,
    /** Redam noise saat video digabung. Null berarti mati. */
    val videoNoise: NoiseReductionLevel? = null,
    val activeScriptTitle: String = "",
    val activeScriptText: String = ""
)

class StudioPreferencesRepository(private val context: Context) {

    private object Keys {
        val WPM = intPreferencesKey("wpm")
        val FONT_SIZE_SP = intPreferencesKey("font_size_sp")
        val COUNTDOWN_ENABLED = booleanPreferencesKey("countdown_enabled")
        val EYE_FOCUS = booleanPreferencesKey("eye_focus")
        val BACK_CAMERA = booleanPreferencesKey("back_camera")
        val TONE_MARKS = booleanPreferencesKey("tone_marks")
        val LIGHT_THEME = booleanPreferencesKey("light_theme")
        val VIDEO_NOISE = stringPreferencesKey("video_noise")
        val SYNC_MODE = stringPreferencesKey("sync_mode")
        val FOCUS_DIMMING = booleanPreferencesKey("focus_dimming")
        val ACTIVE_SCRIPT_TITLE = stringPreferencesKey("active_script_title")
        val ACTIVE_SCRIPT_TEXT = stringPreferencesKey("active_script_text")
        val EQ_PRESETS = stringPreferencesKey("eq_presets")
        val EQ_DEFAULT = stringPreferencesKey("eq_default")
    }

    val settings: Flow<TeleprompterSettings> = context.studioDataStore.data.map { prefs ->
        TeleprompterSettings(
            wpm = prefs[Keys.WPM] ?: ScriptTimingEngine.DEFAULT_WPM,
            fontSizeSp = prefs[Keys.FONT_SIZE_SP] ?: 24,
            countdownEnabled = prefs[Keys.COUNTDOWN_ENABLED] ?: true,
            syncMode = SyncMode.fromKey(prefs[Keys.SYNC_MODE]),
            focusDimmingEnabled = prefs[Keys.FOCUS_DIMMING] ?: true,
            eyeFocusEnabled = prefs[Keys.EYE_FOCUS] ?: true,
            isBackCamera = prefs[Keys.BACK_CAMERA] ?: false,
            toneMarksEnabled = prefs[Keys.TONE_MARKS] ?: true,
            isLightTheme = prefs[Keys.LIGHT_THEME] ?: false,
            videoNoise = NoiseReductionLevel.entries.find { it.name == prefs[Keys.VIDEO_NOISE] },
            activeScriptTitle = prefs[Keys.ACTIVE_SCRIPT_TITLE] ?: "",
            activeScriptText = prefs[Keys.ACTIVE_SCRIPT_TEXT] ?: ""
        )
    }

    /** Preset equalizer buatan pengguna. */
    val eqPresets: Flow<List<EqPreset>> = context.studioDataStore.data.map { decodePresets(it[Keys.EQ_PRESETS]) }

    /** Setelan yang dipasang otomatis ke setiap rekaman baru, atau null bila tidak ada. */
    val defaultEq: Flow<EqSettings?> = context.studioDataStore.data.map { EqSettings.decode(it[Keys.EQ_DEFAULT]) }

    suspend fun updateDefaultEq(settings: EqSettings?) {
        context.studioDataStore.edit {
            if (settings == null) it.remove(Keys.EQ_DEFAULT) else it[Keys.EQ_DEFAULT] = settings.encode()
        }
    }

    /** Preset dengan nama yang sama ditimpa. */
    suspend fun saveEqPreset(name: String, settings: EqSettings) {
        editPresets { list -> list.filterNot { it.name.equals(name, ignoreCase = true) } + EqPreset(name, settings) }
    }

    suspend fun deleteEqPreset(name: String) {
        editPresets { list -> list.filterNot { it.name == name } }
    }

    private suspend fun editPresets(change: (List<EqPreset>) -> List<EqPreset>) {
        context.studioDataStore.edit { prefs ->
            val array = JSONArray()
            change(decodePresets(prefs[Keys.EQ_PRESETS])).forEach {
                array.put(JSONObject().put("n", it.name).put("g", it.settings.encode()))
            }
            prefs[Keys.EQ_PRESETS] = array.toString()
        }
    }

    private fun decodePresets(json: String?): List<EqPreset> = runCatching {
        val array = JSONArray(json ?: "[]")
        (0 until array.length()).mapNotNull { i ->
            val item = array.getJSONObject(i)
            EqSettings.decode(item.getString("g"))?.let { EqPreset(item.getString("n"), it) }
        }
    }.getOrDefault(emptyList())

    suspend fun updateWpm(wpm: Int) {
        context.studioDataStore.edit { it[Keys.WPM] = wpm.coerceIn(ScriptTimingEngine.MIN_WPM, ScriptTimingEngine.MAX_WPM) }
    }

    suspend fun updateFontSize(sizeSp: Int) {
        context.studioDataStore.edit { it[Keys.FONT_SIZE_SP] = sizeSp.coerceIn(18, 36) }
    }

    suspend fun updateVideoNoise(level: NoiseReductionLevel?) {
        context.studioDataStore.edit { it[Keys.VIDEO_NOISE] = level?.name.orEmpty() }
    }

    suspend fun updateToneMarks(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.TONE_MARKS] = enabled }
    }

    suspend fun updateLightTheme(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.LIGHT_THEME] = enabled }
    }

    suspend fun updateBackCamera(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.BACK_CAMERA] = enabled }
    }

    suspend fun updateEyeFocus(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.EYE_FOCUS] = enabled }
    }

    suspend fun updateCountdownEnabled(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.COUNTDOWN_ENABLED] = enabled }
    }

    suspend fun updateSyncMode(mode: SyncMode) {
        context.studioDataStore.edit { it[Keys.SYNC_MODE] = mode.storageKey }
    }

    suspend fun updateFocusDimming(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.FOCUS_DIMMING] = enabled }
    }

    suspend fun updateActiveScript(title: String, text: String) {
        context.studioDataStore.edit {
            it[Keys.ACTIVE_SCRIPT_TITLE] = title
            it[Keys.ACTIVE_SCRIPT_TEXT] = text
        }
    }
}
