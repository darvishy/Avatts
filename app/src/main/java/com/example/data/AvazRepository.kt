package com.example.data

import com.example.engine.dsp.SynthesisConfig
import com.example.engine.persian.PersianG2P
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class AvazRepository(
    private val phraseDao: PhraseDao,
    private val lexiconDao: LexiconDao,
    private val preferences: EnginePreferences
) {
    val phrases: Flow<List<PhraseEntity>> = phraseDao.observeAll()
    val lexiconEntries: Flow<List<LexiconEntity>> = lexiconDao.observeAll()
    val lexiconMap: Flow<Map<String, String>> = lexiconEntries.map { list ->
        list.associate { it.word.trim() to it.phonemes.trim() }
    }
    val config: Flow<SynthesisConfig> = preferences.configFlow

    suspend fun seedIfEmpty() {
        if (phraseDao.count() == 0) {
            phraseDao.insertAll(AppDatabase.defaultPresets())
        }
        if (lexiconDao.getAllSnapshot().isEmpty()) {
            AppDatabase.defaultLexiconSeeds().forEach { lexiconDao.insert(it) }
        }
    }

    suspend fun recordSpokenPhrase(text: String, voiceId: String, ttfaMs: Long, ipaPreview: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        val existing = phraseDao.findByText(cleaned)
        if (existing != null) {
            phraseDao.recordPlay(existing.id, ttfaMs, voiceId)
        } else {
            phraseDao.insert(
                PhraseEntity(
                    text = cleaned,
                    category = "History",
                    ipaPreview = ipaPreview,
                    voiceId = voiceId,
                    lastTtfaMs = ttfaMs,
                    playCount = 1,
                    isFavorite = false,
                    isPreset = false,
                    timestampMs = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun savePhrase(text: String, voiceId: String, customLexicon: Map<String, String>) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        val existing = phraseDao.findByText(cleaned)
        if (existing != null) {
            phraseDao.setFavorite(existing.id, true)
        } else {
            val g2p = PersianG2P.convert(cleaned, customLexicon)
            phraseDao.insert(
                PhraseEntity(
                    text = cleaned,
                    category = "Saved",
                    ipaPreview = g2p.ipaString,
                    voiceId = voiceId,
                    isFavorite = true,
                    isPreset = false,
                    timestampMs = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun toggleFavorite(id: Long, currentFavorite: Boolean) {
        phraseDao.setFavorite(id, !currentFavorite)
    }

    suspend fun deletePhrase(id: Long) {
        phraseDao.deleteById(id)
    }

    suspend fun addLexiconEntry(word: String, phonemes: String, note: String) {
        val cleanWord = word.trim()
        val cleanPhones = phonemes.trim()
        if (cleanWord.isEmpty() || cleanPhones.isEmpty()) return
        lexiconDao.insert(
            LexiconEntity(
                word = cleanWord,
                phonemes = cleanPhones,
                note = note.trim()
            )
        )
    }

    suspend fun deleteLexiconEntry(id: Long) {
        lexiconDao.deleteById(id)
    }

    suspend fun getLexiconSnapshotMap(): Map<String, String> =
        lexiconDao.getAllSnapshot().associate { it.word.trim() to it.phonemes.trim() }

    suspend fun saveConfig(config: SynthesisConfig) {
        preferences.updateConfig(config)
    }
}
