package com.example.engine.dsp

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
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

enum class PlaybackState {
    IDLE,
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
 * Low-latency streaming AudioTrack player wrapped around [PersianFormantSynthesizer].
 * Supports instant stop/barge-in, live waveform amplitude envelopes, and real latency telemetry.
 */
class LowLatencyAudioPlayer {

    private val synthesizer = PersianFormantSynthesizer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var playbackJob: Job? = null
    private val cancelFlag = AtomicBoolean(false)
    @Volatile
    private var activeTrack: AudioTrack? = null

    private val _state = MutableStateFlow(AudioEngineState())
    val state: StateFlow<AudioEngineState> = _state.asStateFlow()

    fun speak(
        text: String,
        config: SynthesisConfig,
        customLexicon: Map<String, String> = emptyMap(),
        onComplete: ((G2PResult, SynthesisMetrics) -> Unit)? = null
    ) {
        stop()
        if (text.isBlank()) return

        cancelFlag.set(false)
        _state.value = AudioEngineState(
            playbackState = PlaybackState.SYNTHESIZING,
            metrics = SynthesisMetrics(sampleRate = config.sampleRate)
        )

        playbackJob = scope.launch {
            try {
                val g2pStartNs = System.nanoTime()
                val g2p = PersianG2P.convert(text, customLexicon)
                val g2pMs = ((System.nanoTime() - g2pStartNs) / 1_000_000L).coerceAtLeast(0L)

                if (g2p.tokens.isEmpty()) {
                    _state.value = AudioEngineState(playbackState = PlaybackState.IDLE)
                    return@launch
                }

                val track = buildLowLatencyTrack(config.sampleRate, config.lowLatencyMode)
                activeTrack = track
                track.play()

                val rollingBars = FloatArray(AudioEngineState.WAVEFORM_BAR_COUNT)
                var barCursor = 0
                var firstAudioReported = false

                val metrics = synthesizer.synthesizeStreaming(
                    tokens = g2p.tokens,
                    config = config,
                    isCancelled = { cancelFlag.get() }
                ) { chunk ->
                    if (cancelFlag.get()) return@synthesizeStreaming

                    // Shift rolling RMS waveform envelope for smooth live visualizer
                    rollingBars[barCursor % rollingBars.size] = chunk.rmsEnergy
                    barCursor++
                    val ordered = FloatArray(rollingBars.size)
                    for (i in ordered.indices) {
                        ordered[i] = rollingBars[(barCursor + i) % rollingBars.size]
                    }

                    if (!firstAudioReported) {
                        firstAudioReported = true
                        val endToEndTtfa = ((System.nanoTime() - g2pStartNs) / 1_000_000L).coerceAtLeast(1L)
                        _state.value = _state.value.copy(
                            playbackState = PlaybackState.SPEAKING,
                            metrics = _state.value.metrics.copy(
                                ttfaMs = endToEndTtfa,
                                sampleRate = config.sampleRate,
                                phonemeCount = g2p.tokens.size
                            ),
                            waveformBars = ordered,
                            activeWordIndex = chunk.wordIndex,
                            activePhonemeIndex = chunk.phonemeIndex
                        )
                    } else {
                        _state.value = _state.value.copy(
                            waveformBars = ordered,
                            activeWordIndex = chunk.wordIndex,
                            activePhonemeIndex = chunk.phonemeIndex
                        )
                    }

                    try {
                        track.write(chunk.samples, 0, chunk.samples.size)
                    } catch (_: IllegalStateException) {
                        cancelFlag.set(true)
                    }
                }

                val combinedMetrics = metrics.copy(
                    ttfaMs = if (_state.value.metrics.ttfaMs > 0L) _state.value.metrics.ttfaMs else metrics.ttfaMs + g2pMs,
                    totalSynthMs = metrics.totalSynthMs + g2pMs
                )

                releaseTrack(track)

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
            } catch (e: Exception) {
                releaseActiveTrack()
                _state.value = AudioEngineState(
                    playbackState = PlaybackState.ERROR,
                    errorMessage = e.message ?: "Local audio synthesis failed"
                )
            }
        }
    }

    fun synthesizeForExport(
        text: String,
        config: SynthesisConfig,
        customLexicon: Map<String, String> = emptyMap()
    ): Pair<ShortArray, SynthesisMetrics> {
        val g2p = PersianG2P.convert(text, customLexicon)
        return synthesizer.synthesizeFull(g2p.tokens, config)
    }

    fun stop() {
        cancelFlag.set(true)
        playbackJob?.cancel()
        playbackJob = null
        releaseActiveTrack()
        if (_state.value.playbackState == PlaybackState.SPEAKING ||
            _state.value.playbackState == PlaybackState.SYNTHESIZING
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
    }

    private fun buildLowLatencyTrack(sampleRate: Int, lowLatency: Boolean): AudioTrack {
        val minBufBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(1024)

        val bufferSize = if (lowLatency) minBufBytes else minBufBytes * 2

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

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && lowLatency) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }
        return builder.build()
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
