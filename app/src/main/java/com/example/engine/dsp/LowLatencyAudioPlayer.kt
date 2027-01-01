package com.example.engine.dsp

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import android.os.Build
import android.util.Log
import com.example.engine.neural.NeuralPersianTtsEngine
import com.example.engine.persian.G2PResult
import com.example.engine.persian.PersianG2P
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

enum class PlaybackState {
    IDLE,
    PREPARING,
    SYNTHESIZING,
    SPEAKING,
    STOPPED,
    ERROR
}

data class AudioEngineState(
    val playbackState: PlaybackState = PlaybackState.IDLE,
    val metrics: SynthesisMetrics = SynthesisMetrics(),
    val waveformBars: FloatArray = FloatArray(WAVEFORM_BAR_COUNT),
    val activeWordIndex: Int = -1,
    val activePhonemeIndex: Int = -1,
    val errorMessage: String? = null
) {
    companion object {
        const val WAVEFORM_BAR_COUNT = 32
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AudioEngineState) return false
        return playbackState == other.playbackState &&
            metrics == other.metrics &&
            waveformBars.contentEquals(other.waveformBars) &&
            activeWordIndex == other.activeWordIndex &&
            activePhonemeIndex == other.activePhonemeIndex &&
            errorMessage == other.errorMessage
    }

    override fun hashCode(): Int {
        var result = playbackState.hashCode()
        result = 31 * result + metrics.hashCode()
        result = 31 * result + waveformBars.contentHashCode()
        result = 31 * result + activeWordIndex
        result = 31 * result + activePhonemeIndex
        result = 31 * result + (errorMessage?.hashCode() ?: 0)
        return result
    }
}

/**
 * Low-latency streaming AudioTrack player wrapped around [NeuralPersianTtsEngine] (Sherpa-ONNX
 * + bundled INT8 Piper VITS Persian models). Supports sentence-level streaming, instant stop,
 * pitch adjustment via native PlaybackParams, live RMS waveform envelopes, and real telemetry.
 */
class LowLatencyAudioPlayer(
    private val neuralEngine: NeuralPersianTtsEngine
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var playbackJob: Job? = null
    private val cancelFlag = AtomicBoolean(false)

    @Volatile
    private var activeTrack: AudioTrack? = null

    private val _state = MutableStateFlow(AudioEngineState())
    val state: StateFlow<AudioEngineState> = _state.asStateFlow()

    fun prewarm(voice: VoiceProfile = PersianVoices.DEFAULT) {
        scope.launch(Dispatchers.IO) {
            try {
                neuralEngine.prewarm(voice)
            } catch (_: Exception) {
                // Will retry on first Speak tap and report error if needed
            }
        }
    }

    fun speak(
        text: String,
        config: SynthesisConfig,
        customLexicon: Map<String, String> = emptyMap(),
        onComplete: ((G2PResult, SynthesisMetrics) -> Unit)? = null
    ) {
        stop()
        if (text.isBlank()) return

        cancelFlag.set(false)
        val nativeRate = config.voice.sampleRate
        _state.value = AudioEngineState(
            playbackState = PlaybackState.SYNTHESIZING,
            metrics = SynthesisMetrics(sampleRate = nativeRate)
        )

        playbackJob = scope.launch {
            try {
                val startNs = System.nanoTime()
                val g2p = PersianG2P.convert(text, customLexicon)

                val rollingBars = FloatArray(AudioEngineState.WAVEFORM_BAR_COUNT)
                var barCursor = 0
                var firstAudioReported = false
                var track: AudioTrack? = null
                var trackSampleRate = 0

                val metrics = neuralEngine.synthesizeStreaming(
                    text = text,
                    config = config,
                    customLexicon = customLexicon,
                    isCancelled = { cancelFlag.get() },
                    onPreparingModel = { preparing ->
                        if (preparing && !cancelFlag.get()) {
                            _state.value = _state.value.copy(playbackState = PlaybackState.PREPARING)
                        } else if (!cancelFlag.get() && !firstAudioReported) {
                            _state.value = _state.value.copy(playbackState = PlaybackState.SYNTHESIZING)
                        }
                    }
                ) { pcmSamples, sampleRate, rms ->
                    if (cancelFlag.get()) return@synthesizeStreaming

                    if (track == null || trackSampleRate != sampleRate) {
                        track?.let { releaseTrack(it) }
                        track = buildLowLatencyTrack(
                            sampleRate = sampleRate,
                            lowLatency = config.lowLatencyMode,
                            pitchMultiplier = config.pitchMultiplier
                        )
                        trackSampleRate = sampleRate
                        activeTrack = track
                        track?.play()
                    }

                    // Update rolling RMS waveform bars for smooth live visualizer
                    rollingBars[barCursor % rollingBars.size] = rms
                    barCursor++
                    val ordered = FloatArray(rollingBars.size)
                    for (i in ordered.indices) {
                        ordered[i] = rollingBars[(barCursor + i) % rollingBars.size]
                    }

                    if (!firstAudioReported) {
                        firstAudioReported = true
                        val endToEndTtfa = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                        _state.value = _state.value.copy(
                            playbackState = PlaybackState.SPEAKING,
                            metrics = _state.value.metrics.copy(
                                ttfaMs = endToEndTtfa,
                                sampleRate = sampleRate,
                                phonemeCount = g2p.tokens.size
                            ),
                            waveformBars = ordered
                        )
                    } else {
                        _state.value = _state.value.copy(waveformBars = ordered)
                    }

                    val written = try {
                        track?.write(pcmSamples, 0, pcmSamples.size) ?: 0
                    } catch (e: IllegalStateException) {
                        Log.e("AvazAudioPlayer", "AudioTrack write failed", e)
                        cancelFlag.set(true)
                        -1
                    }
                    if (written < 0) {
                        Log.e("AvazAudioPlayer", "AudioTrack write returned error code $written")
                        cancelFlag.set(true)
                    }
                }

                val combinedMetrics = metrics.copy(
                    ttfaMs = if (_state.value.metrics.ttfaMs > 0L) _state.value.metrics.ttfaMs else metrics.ttfaMs,
                    phonemeCount = g2p.tokens.size
                )

                track?.let { releaseTrack(it) }

                if (cancelFlag.get()) {
                    _state.value = AudioEngineState(
                        playbackState = PlaybackState.STOPPED,
                        metrics = combinedMetrics
                    )
                } else {
                    _state.value = AudioEngineState(
                        playbackState = PlaybackState.IDLE,
                        metrics = combinedMetrics
                    )
                    onComplete?.invoke(g2p, combinedMetrics)
                }
            } catch (_: CancellationException) {
                releaseActiveTrack()
                _state.value = _state.value.copy(
                    playbackState = PlaybackState.STOPPED,
                    waveformBars = FloatArray(AudioEngineState.WAVEFORM_BAR_COUNT),
                    activeWordIndex = -1,
                    activePhonemeIndex = -1
                )
            } catch (e: Throwable) {
                Log.e("AvazAudioPlayer", "Neural synthesis playback failed", e)
                releaseActiveTrack()
                _state.value = AudioEngineState(
                    playbackState = PlaybackState.ERROR,
                    errorMessage = e.message ?: "Local neural synthesis failed"
                )
            }
        }
    }

    suspend fun synthesizeForExport(
        text: String,
        config: SynthesisConfig,
        customLexicon: Map<String, String> = emptyMap()
    ): Pair<ShortArray, SynthesisMetrics> {
        return neuralEngine.synthesizeFull(text, config, customLexicon)
    }

    suspend fun runBenchmark(
        config: SynthesisConfig,
        sentences: List<String>,
        customLexicon: Map<String, String> = emptyMap()
    ): Pair<List<SynthesisMetrics>, Int> {
        val list = mutableListOf<SynthesisMetrics>()
        var lastRate = config.voice.sampleRate
        for (s in sentences) {
            val (_, metrics) = neuralEngine.synthesizeFull(s, config, customLexicon)
            list.add(metrics)
            lastRate = metrics.sampleRate
        }
        return list to lastRate
    }

    fun stop() {
        cancelFlag.set(true)
        playbackJob?.cancel()
        playbackJob = null
        releaseActiveTrack()
        val current = _state.value.playbackState
        if (current == PlaybackState.SPEAKING ||
            current == PlaybackState.SYNTHESIZING ||
            current == PlaybackState.PREPARING
        ) {
            _state.value = _state.value.copy(
                playbackState = PlaybackState.STOPPED,
                waveformBars = FloatArray(AudioEngineState.WAVEFORM_BAR_COUNT),
                activeWordIndex = -1,
                activePhonemeIndex = -1
            )
        }
    }

    fun release() {
        stop()
        scope.launch {
            neuralEngine.release()
        }
    }

    private fun buildLowLatencyTrack(
        sampleRate: Int,
        lowLatency: Boolean,
        pitchMultiplier: Float
    ): AudioTrack {
        val minBufBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(1024)

        val bufferSize = if (lowLatency) {
            (minBufBytes * 2).coerceAtLeast(4096)
        } else {
            (minBufBytes * 3).coerceAtLeast(8192)
        }

        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val builder = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && lowLatency && abs(pitchMultiplier - 1.0f) <= 0.03f) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }
        var track = builder.build()
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            Log.w("AvazAudioPlayer", "Low-latency AudioTrack failed to initialize; retrying standard mode")
            try { track.release() } catch (_: Exception) {}
            track = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes((minBufBytes * 4).coerceAtLeast(8192))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            throw IllegalStateException("AudioTrack failed to initialize for ${sampleRate}Hz playback")
        }
        if (abs(pitchMultiplier - 1.0f) > 0.03f) {
            try {
                track.playbackParams = PlaybackParams()
                    .setSpeed(1.0f)
                    .setPitch(pitchMultiplier.coerceIn(0.75f, 1.35f))
            } catch (_: Exception) {
                // Keep natural model pitch if device AudioTrack rejects PlaybackParams
            }
        }
        return track
    }

    private fun releaseActiveTrack() {
        val t = activeTrack
        activeTrack = null
        if (t != null) releaseTrack(t)
    }

    private fun releaseTrack(track: AudioTrack) {
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                track.pause()
                track.flush()
            }
            track.stop()
        } catch (_: Exception) {
        } finally {
            try {
                track.release()
            } catch (_: Exception) {
            }
            if (activeTrack === track) activeTrack = null
        }
    }
}
