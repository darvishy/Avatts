package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PhraseDao {
    @Query("SELECT * FROM phrases ORDER BY isFavorite DESC, timestampMs DESC")
    fun observeAll(): Flow<List<PhraseEntity>>

    @Query("SELECT * FROM phrases WHERE text = :text LIMIT 1")
    suspend fun findByText(text: String): PhraseEntity?

    @Query("SELECT COUNT(*) FROM phrases")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(phrase: PhraseEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(phrases: List<PhraseEntity>)

    @Query("UPDATE phrases SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("UPDATE phrases SET playCount = playCount + 1, lastTtfaMs = :ttfaMs, voiceId = :voiceId, timestampMs = :now WHERE id = :id")
    suspend fun recordPlay(id: Long, ttfaMs: Long, voiceId: String, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM phrases WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface LexiconDao {
    @Query("SELECT * FROM custom_lexicon ORDER BY timestampMs DESC")
    fun observeAll(): Flow<List<LexiconEntity>>

    @Query("SELECT * FROM custom_lexicon")
    suspend fun getAllSnapshot(): List<LexiconEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: LexiconEntity): Long

    @Query("DELETE FROM custom_lexicon WHERE id = :id")
    suspend fun deleteById(id: Long)
}
