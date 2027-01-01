package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.engine.dsp.PersianVoices
import com.example.engine.dsp.SynthesisConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.avazDataStore: DataStore<Preferences> by preferencesDataStore(name = "avaz_prefs")

class EnginePreferences(private val context: Context) {

    private object Keys {
        val VOICE_ID = stringPreferencesKey("voice_id")
        val SPEED = floatPreferencesKey("speed")
        val PITCH = floatPreferencesKey("pitch")
        val INTONATION = floatPreferencesKey("intonation")
        val PAUSE_SCALE = floatPreferencesKey("pause_scale")
        val SAMPLE_RATE = intPreferencesKey("sample_rate")
        val LOW_LATENCY = booleanPreferencesKey("low_latency")
        val NATURAL_ENHANCEMENT = booleanPreferencesKey("natural_enhancement")
    }

    val configFlow: Flow<SynthesisConfig> = context.avazDataStore.data.map { prefs ->
        SynthesisConfig(
            voice = PersianVoices.byId(prefs[Keys.VOICE_ID] ?: PersianVoices.DEFAULT.id),
            speed = prefs[Keys.SPEED] ?: 1.0f,
            pitchMultiplier = prefs[Keys.PITCH] ?: 1.0f,
            intonationDepth = prefs[Keys.INTONATION] ?: 1.0f,
            pauseScale = prefs[Keys.PAUSE_SCALE] ?: 1.0f,
            sampleRate = prefs[Keys.SAMPLE_RATE] ?: 22050,
            lowLatencyMode = prefs[Keys.LOW_LATENCY] ?: true,
            naturalEnhancement = prefs[Keys.NATURAL_ENHANCEMENT] ?: true
        )
    }

    suspend fun updateConfig(config: SynthesisConfig) {
        context.avazDataStore.edit { prefs ->
            prefs[Keys.VOICE_ID] = config.voice.id
            prefs[Keys.SPEED] = config.speed
            prefs[Keys.PITCH] = config.pitchMultiplier
            prefs[Keys.INTONATION] = config.intonationDepth
            prefs[Keys.PAUSE_SCALE] = config.pauseScale
            prefs[Keys.SAMPLE_RATE] = config.sampleRate
            prefs[Keys.LOW_LATENCY] = config.lowLatencyMode
            prefs[Keys.NATURAL_ENHANCEMENT] = config.naturalEnhancement
        }
    }
}
