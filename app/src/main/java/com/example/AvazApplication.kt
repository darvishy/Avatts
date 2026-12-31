package com.example

import android.app.Application
import com.example.data.AppDatabase
import com.example.data.AvazRepository
import com.example.data.EnginePreferences
import com.example.engine.dsp.LowLatencyAudioPlayer

class AppContainer(application: Application) {
    private val database: AppDatabase = AppDatabase.getInstance(application)
    private val preferences: EnginePreferences = EnginePreferences(application)
    val repository: AvazRepository = AvazRepository(
        phraseDao = database.phraseDao(),
        lexiconDao = database.lexiconDao(),
        preferences = preferences
    )
    val audioPlayer: LowLatencyAudioPlayer = LowLatencyAudioPlayer()
}

class AvazApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
