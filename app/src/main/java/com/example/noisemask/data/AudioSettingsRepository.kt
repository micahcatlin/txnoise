package com.example.noisemask.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// Datastore delegate
val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "audio_settings")

/**
 * Handles persistent storage of user settings using Jetpack Preferences DataStore.
 * Saves and restores the play/pause state, active preset, and position of the 7 EQ faders.
 */
class AudioSettingsRepository(private val context: Context) {

    companion object {
        private val KEY_IS_PLAYING = booleanPreferencesKey("is_playing")
        private val KEY_ACTIVE_PRESET = intPreferencesKey("active_preset")
        private val KEY_FADER_0 = floatPreferencesKey("fader_0")
        private val KEY_FADER_1 = floatPreferencesKey("fader_1")
        private val KEY_FADER_2 = floatPreferencesKey("fader_2")
        private val KEY_FADER_3 = floatPreferencesKey("fader_3")
        private val KEY_FADER_4 = floatPreferencesKey("fader_4")
        private val KEY_FADER_5 = floatPreferencesKey("fader_5")
        private val KEY_FADER_6 = floatPreferencesKey("fader_6")
        /** Earlier builds stored band 7 under this misspelled key; read it as a fallback. */
        private val LEGACY_KEY_FADER_6 = floatPreferencesKey("fader_46")

    }

    data class AudioSettings(
        val isPlaying: Boolean,
        val activePreset: Int,
        val faderGains: FloatArray
    )

    /**
     * Emits the saved audio settings. Default settings: White noise (index 0), flat gains (all 0 dB), playback off.
     */
    val audioSettingsFlow: Flow<AudioSettings> = context.dataStore.data.map { preferences ->
        val isPlaying = preferences[KEY_IS_PLAYING] ?: false
        val activePreset = preferences[KEY_ACTIVE_PRESET] ?: 0
        
        val gains = floatArrayOf(
            preferences[KEY_FADER_0] ?: 0f,
            preferences[KEY_FADER_1] ?: 0f,
            preferences[KEY_FADER_2] ?: 0f,
            preferences[KEY_FADER_3] ?: 0f,
            preferences[KEY_FADER_4] ?: 0f,
            preferences[KEY_FADER_5] ?: 0f,
            preferences[KEY_FADER_6] ?: preferences[LEGACY_KEY_FADER_6] ?: 0f
            )

        AudioSettings(isPlaying, activePreset, gains)
    }

    /**
     * Saves the active fader gains.
     */
    suspend fun saveFaderGains(gains: FloatArray) {
        if (gains.size != 7) return
        context.dataStore.edit { preferences ->
            preferences[KEY_FADER_0] = gains[0]
            preferences[KEY_FADER_1] = gains[1]
            preferences[KEY_FADER_2] = gains[2]
            preferences[KEY_FADER_3] = gains[3]
            preferences[KEY_FADER_4] = gains[4]
            preferences[KEY_FADER_5] = gains[5]
            preferences[KEY_FADER_6] = gains[6]
            preferences.remove(LEGACY_KEY_FADER_6)
        }
    }

    /**
     * Saves the single active preset selection index (-1 for Custom).
     */
    suspend fun saveActivePreset(presetIndex: Int) {
        context.dataStore.edit { preferences ->
            preferences[KEY_ACTIVE_PRESET] = presetIndex
        }
    }

    /**
     * Saves the active play/pause power state.
     */
    suspend fun savePlaybackState(isPlaying: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[KEY_IS_PLAYING] = isPlaying
        }
    }
}
