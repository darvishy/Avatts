package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "phrases")
data class PhraseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val text: String,
    val category: String,      // "Preset" | "History" | "Saved"
    val ipaPreview: String,
    val voiceId: String = "dara",
    val lastTtfaMs: Long = 0L,
    val playCount: Int = 0,
    val isFavorite: Boolean = false,
    val isPreset: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "custom_lexicon")
data class LexiconEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val word: String,
    val phonemes: String,
    val note: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)
