package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.engine.persian.PersianG2P

@Database(
    entities = [PhraseEntity::class, LexiconEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun phraseDao(): PhraseDao
    abstract fun lexiconDao(): LexiconDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "avaz_offline.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }

        fun defaultPresets(): List<PhraseEntity> {
            val now = System.currentTimeMillis()
            val seeds = listOf(
                Triple("سلام! به آواز خوش آمدید. این موتور تبدیل متن به گفتار فارسی کاملاً آفلاین و سریع است.", "Greeting", true),
                Triple("امروز چهارشنبه، سال ۱۴۰۵ است و دما ۲۴ درجه است.", "Numbers", false),
                Triple("حالتون چطوره؟ صدای فارسی من واضح و روشن هست؟", "Question", true),
                Triple("بنی آدم اعضای یکدیگرند، که در آفرینش ز یک گوهرند.", "Poetry", true),
                Triple("ساعت ۱۰:۳۰ ق.ظ جلسه داریم. لطفاً آماده باشید!", "Everyday", false),
                Triple("پردازش محلی زبان فارسی با سرعت بالا و بدون نیاز به اینترنت انجام می‌شود.", "Tech", false)
            )
            return seeds.mapIndexed { idx, (text, cat, fav) ->
                PhraseEntity(
                    text = text,
                    category = cat,
                    ipaPreview = PersianG2P.convert(text).ipaString,
                    voiceId = "dara",
                    isFavorite = fav,
                    isPreset = true,
                    timestampMs = now - (idx * 60_000L)
                )
            }
        }

        fun defaultLexiconSeeds(): List<LexiconEntity> = listOf(
            LexiconEntity(word = "آواز", phonemes = "a: v a: z", note = "App name pronunciation"),
            LexiconEntity(word = "آفلاین", phonemes = "a: f l a: y n", note = "Natural loanword stress")
        )
    }
}
