package com.example.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.AvazRepository
import com.example.data.LexiconEntity
import com.example.data.PhraseEntity
import com.example.engine.dsp.AudioEngineState
import com.example.engine.dsp.LowLatencyAudioPlayer
import com.example.engine.dsp.PlaybackState
import com.example.engine.dsp.SynthesisConfig
import com.example.engine.dsp.VoiceProfile
import com.example.engine.dsp.WavExporter
import com.example.engine.persian.G2PResult
import com.example.engine.persian.PersianG2P
import com.example.engine.persian.PersianLexicon
import com.example.engine.persian.PersianNeuralPreprocessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AvazTab {
    STUDIO, LIBRARY, ENGINE
}

enum class LibraryFilter {
    ALL, FAVORITES, PRESETS, HISTORY
}

data class BenchmarkResult(
    val avgTtfaMs: Long,
    val avgRtf: Float,
    val totalPhonemes: Int,
    val totalAudioMs: Long,
    val sampleRate: Int
)

sealed interface UiEvent {
    data class ShowMessage(val message: String) : UiEvent
    data class ShareWav(val uri: Uri, val fileName: String) : UiEvent
}

data class QuickSample(
    val label: String,
    val text: String
)

val PERSIAN_QUICK_SAMPLES = listOf(
    QuickSample("سلام", "سلام! به آواز خوش آمدید. صدای فارسی آفلاین آماده است."),
    QuickSample("شماره", "ساعت ۱۴:۳۵ است و دما ۲۴ درجه است."),
    QuickSample("پرسشی", "حالتون چطوره؟ امروز چه کاری می‌خواهید انجام دهید؟"),
    QuickSample("شعر", "بنی آدم اعضای یکدیگرند، که در آفرینش ز یک گوهرند.")
)

class AvazViewModel(
    private val repository: AvazRepository,
    private val audioPlayer: LowLatencyAudioPlayer
) : ViewModel() {

    private val _selectedTab = MutableStateFlow(AvazTab.STUDIO)
    val selectedTab: StateFlow<AvazTab> = _selectedTab.asStateFlow()

    private val _inputText = MutableStateFlow(PERSIAN_QUICK_SAMPLES.first().text)
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    private val _libraryFilter = MutableStateFlow(LibraryFilter.ALL)
    val libraryFilter: StateFlow<LibraryFilter> = _libraryFilter.asStateFlow()

    private val _showPhonemeInspector = MutableStateFlow(false)
    val showPhonemeInspector: StateFlow<Boolean> = _showPhonemeInspector.asStateFlow()

    private val _showAudioControls = MutableStateFlow(false)
    val showAudioControls: StateFlow<Boolean> = _showAudioControls.asStateFlow()

    private val _isBenchmarking = MutableStateFlow(false)
    val isBenchmarking: StateFlow<Boolean> = _isBenchmarking.asStateFlow()

    private val _benchmarkResult = MutableStateFlow<BenchmarkResult?>(null)
    val benchmarkResult: StateFlow<BenchmarkResult?> = _benchmarkResult.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    val audioState: StateFlow<AudioEngineState> = audioPlayer.state

    val config: StateFlow<SynthesisConfig> = repository.config
        .stateIn(viewModelScope, SharingStarted.Eagerly, SynthesisConfig())

    val lexiconEntries: StateFlow<List<LexiconEntity>> = repository.lexiconEntries
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val lexiconMap: StateFlow<Map<String, String>> = repository.lexiconMap
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val filteredPhrases: StateFlow<List<PhraseEntity>> = combine(
        repository.phrases,
        _libraryFilter
    ) { all, filter ->
        when (filter) {
            LibraryFilter.ALL -> all
            LibraryFilter.FAVORITES -> all.filter { it.isFavorite }
            LibraryFilter.PRESETS -> all.filter { it.isPreset }
            LibraryFilter.HISTORY -> all.filter { !it.isPreset }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val liveG2P: StateFlow<G2PResult> = combine(_inputText, lexiconMap) { text, custom ->
        PersianG2P.convert(text, custom)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            PersianG2P.convert(_inputText.value)
        )

    val preparedPreview: StateFlow<String> = combine(_inputText, lexiconMap, config) { text, custom, cfg ->
        PersianNeuralPreprocessor.prepare(text, custom, cfg.naturalEnhancement)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            PersianNeuralPreprocessor.prepare(_inputText.value)
        )

    val builtInLexiconSize: Int = PersianLexicon.size

    init {
        viewModelScope.launch(Dispatchers.IO) {
            repository.seedIfEmpty()
        }
        audioPlayer.prewarm()
    }

    fun selectTab(tab: AvazTab) {
        _selectedTab.value = tab
    }

    fun updateInputText(text: String) {
        _inputText.value = text
    }

    fun clearInput() {
        _inputText.value = ""
    }

    fun togglePhonemeInspector() {
        _showPhonemeInspector.value = !_showPhonemeInspector.value
    }

    fun toggleAudioControls() {
        _showAudioControls.value = !_showAudioControls.value
    }

    fun selectLibraryFilter(filter: LibraryFilter) {
        _libraryFilter.value = filter
    }

    fun speakCurrent() {
        val text = _inputText.value.trim()
        if (text.isEmpty()) {
            _events.tryEmit(UiEvent.ShowMessage("Enter Persian text first"))
            return
        }
        speakText(text, saveToHistory = true)
    }

    fun speakText(text: String, saveToHistory: Boolean = false) {
        val cfg = config.value
        val custom = lexiconMap.value
        audioPlayer.speak(
            text = text,
            config = cfg,
            customLexicon = custom
        ) { g2p, metrics ->
            if (saveToHistory) {
                viewModelScope.launch(Dispatchers.IO) {
                    repository.recordSpokenPhrase(
                        text = text,
                        voiceId = cfg.voice.id,
                        ttfaMs = metrics.ttfaMs,
                        ipaPreview = g2p.ipaString
                    )
                }
            }
        }
    }

    fun toggleSpeakOrStop() {
        val state = audioState.value.playbackState
        if (state == PlaybackState.SPEAKING ||
            state == PlaybackState.SYNTHESIZING ||
            state == PlaybackState.PREPARING
        ) {
            audioPlayer.stop()
        } else {
            speakCurrent()
        }
    }

    fun stopSpeech() {
        audioPlayer.stop()
    }

    fun saveCurrentPhrase() {
        val text = _inputText.value.trim()
        if (text.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            repository.savePhrase(text, config.value.voice.id, lexiconMap.value)
            _events.emit(UiEvent.ShowMessage("Saved to offline library"))
        }
    }

    fun loadPhraseIntoStudio(phrase: PhraseEntity) {
        _inputText.value = phrase.text
        _selectedTab.value = AvazTab.STUDIO
    }

    fun toggleFavorite(phrase: PhraseEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.toggleFavorite(phrase.id, phrase.isFavorite)
        }
    }

    fun deletePhrase(phrase: PhraseEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deletePhrase(phrase.id)
        }
    }

    fun updateVoice(voice: VoiceProfile) {
        val updated = config.value.copy(voice = voice)
        persistConfig(updated)
    }

    fun previewVoice(voice: VoiceProfile) {
        updateVoice(voice)
        val sample = "سلام، من ${voice.nameFa} هستم."
        audioPlayer.speak(sample, config.value.copy(voice = voice), lexiconMap.value)
    }

    fun updateSpeed(speed: Float) = persistConfig(config.value.copy(speed = speed))
    fun updatePitch(pitch: Float) = persistConfig(config.value.copy(pitchMultiplier = pitch))
    fun updateIntonation(intonation: Float) = persistConfig(config.value.copy(intonationDepth = intonation))
    fun updatePauseScale(pauseScale: Float) = persistConfig(config.value.copy(pauseScale = pauseScale))
    fun updateSampleRate(sampleRate: Int) = persistConfig(config.value.copy(sampleRate = sampleRate))
    fun updateLowLatency(enabled: Boolean) = persistConfig(config.value.copy(lowLatencyMode = enabled))
    fun updateNaturalEnhancement(enabled: Boolean) = persistConfig(config.value.copy(naturalEnhancement = enabled))

    private fun persistConfig(updated: SynthesisConfig) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.saveConfig(updated)
        }
    }

    fun addLexiconEntry(word: String, phonemes: String, note: String) {
        if (word.isBlank() || phonemes.isBlank()) {
            _events.tryEmit(UiEvent.ShowMessage("Both word and phonemes are required"))
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            repository.addLexiconEntry(word, phonemes, note)
            _events.emit(UiEvent.ShowMessage("Dictionary entry saved"))
        }
    }

    fun deleteLexiconEntry(entry: LexiconEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteLexiconEntry(entry.id)
        }
    }

    fun testLexiconEntry(entry: LexiconEntity) {
        speakText(entry.word, saveToHistory = false)
    }

    fun exportWav(context: Context) {
        val text = _inputText.value.trim()
        if (text.isEmpty()) {
            _events.tryEmit(UiEvent.ShowMessage("Enter Persian text to export"))
            return
        }
        val cfg = config.value
        val custom = lexiconMap.value
        viewModelScope.launch {
            try {
                val uri = withContext(Dispatchers.Default) {
                    val (samples, metrics) = audioPlayer.synthesizeForExport(text, cfg, custom)
                    val rate = metrics.sampleRate.takeIf { it > 0 } ?: cfg.voice.sampleRate
                    WavExporter.exportToCacheUri(context, samples, rate)
                }
                _events.emit(UiEvent.ShareWav(uri, "avaz_persian.wav"))
            } catch (e: Exception) {
                _events.emit(UiEvent.ShowMessage("Export failed: ${e.message ?: "unknown"}"))
            }
        }
    }

    fun runBenchmark() {
        if (_isBenchmarking.value) return
        _isBenchmarking.value = true
        val cfg = config.value
        val custom = lexiconMap.value
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.Default) {
                    val sentences = listOf(
                        "سلام، به آواز خوش آمدید.",
                        "امروز چهارشنبه، سال ۱۴۰۵ است.",
                        "پردازش زبان فارسی با تأخیر پایین.",
                        "بنی آدم اعضای یکدیگرند که در آفرینش ز یک گوهرند.",
                        "آیا این موتور بدون اینترنت کار می‌کند؟"
                    )
                    val (metricsList, actualRate) = audioPlayer.runBenchmark(cfg, sentences, custom)
                    var sumTtfa = 0L
                    var sumRtf = 0f
                    var sumPhonemes = 0
                    var sumAudio = 0L
                    sentences.forEachIndexed { idx, s ->
                        val m = metricsList.getOrNull(idx) ?: return@forEachIndexed
                        sumTtfa += m.ttfaMs
                        sumRtf += m.realTimeFactor
                        sumPhonemes += PersianG2P.convert(s, custom).tokens.size
                        sumAudio += m.audioDurationMs
                    }
                    BenchmarkResult(
                        avgTtfaMs = (sumTtfa / sentences.size).coerceAtLeast(1L),
                        avgRtf = sumRtf / sentences.size,
                        totalPhonemes = sumPhonemes,
                        totalAudioMs = sumAudio,
                        sampleRate = actualRate
                    )
                }
                _benchmarkResult.value = result
            } catch (e: Throwable) {
                _events.emit(UiEvent.ShowMessage("Benchmark failed: ${e.message ?: "unknown"}"))
            } finally {
                _isBenchmarking.value = false
            }
        }
    }

    override fun onCleared() {
        audioPlayer.stop()
        super.onCleared()
    }

    class Factory(
        private val repository: AvazRepository,
        private val audioPlayer: LowLatencyAudioPlayer
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AvazViewModel(repository, audioPlayer) as T
        }
    }
}
