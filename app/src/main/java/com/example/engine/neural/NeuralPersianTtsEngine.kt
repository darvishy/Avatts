package com.example.engine.neural

import android.content.Context
import android.util.Log
import com.example.engine.dsp.PersianVoices
import com.example.engine.dsp.SynthesisConfig
import com.example.engine.dsp.SynthesisMetrics
import com.example.engine.dsp.VoiceProfile
import com.example.engine.persian.PersianNeuralPreprocessor
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Offline neural Persian (fa-IR) TTS engine powered by Sherpa-ONNX + INT8 Piper VITS models.
 *
 * All model weights and espeak-ng-data live inside app assets and are extracted lazily once
 * to app-private filesDir so native C++ I/O runs cleanly with zero INTERNET permission.
 * A single active [OfflineTts] instance is cached in memory and switched on demand.
 */
class NeuralPersianTtsEngine(private val context: Context) {

    companion object {
        private const val ASSETS_TTS_ROOT = "tts"
        private const val ASSETS_ESPEAK_DIR = "$ASSETS_TTS_ROOT/espeak-ng-data"
        private const val ASSETS_MODELS_DIR = "$ASSETS_TTS_ROOT/models"
        private const val SHARED_TOKENS_ASSET = "$ASSETS_MODELS_DIR/amir/tokens.txt"
        private const val CACHE_VERSION_DIR = "tts_v2"
        private const val ESPEAK_READY_MARKER = ".espeak_ready_v2"
        private const val DEFAULT_NOISE_SCALE = 0.667f
        private const val STREAM_SUBCHUNK_SAMPLES = 2048 // ~93 ms @ 22.05 kHz
        private const val TAG = "AvazNeuralTTS"
    }

    private val mutex = Mutex()

    @Volatile
    private var activeTts: OfflineTts? = null

    @Volatile
    private var activeVoiceId: String? = null

    @Volatile
    private var activeNoiseScale: Float = DEFAULT_NOISE_SCALE

    @Volatile
    var loadedSampleRate: Int = 22050
        private set

    private val rootDir: File by lazy { File(context.filesDir, CACHE_VERSION_DIR) }
    private val espeakDir: File by lazy { File(rootDir, "espeak-ng-data") }
    private val tokensFile: File by lazy { File(rootDir, "tokens.txt") }

    /**
     * Pre-extracts shared espeak-ng-data, tokens.txt, and the given voice ONNX file in the
     * background so the first Speak tap responds immediately.
     */
    suspend fun prewarm(voice: VoiceProfile = PersianVoices.DEFAULT) {
        mutex.withLock {
            ensureModelLoadedLocked(voice, voice.noiseScale)
        }
    }

    /**
     * Streams neural speech sentence-by-sentence via Sherpa-ONNX callback, slicing each sentence
     * into small PCM16 chunks for responsive barge-in stop and smooth waveform visualization.
     */
    suspend fun synthesizeStreaming(
        text: String,
        config: SynthesisConfig,
        customLexicon: Map<String, String> = emptyMap(),
        isCancelled: () -> Boolean,
        onPreparingModel: ((Boolean) -> Unit)? = null,
        onChunk: (samples: ShortArray, sampleRate: Int, rmsEnergy: Float) -> Unit
    ): SynthesisMetrics = mutex.withLock {
        val preparedText = PersianNeuralPreprocessor.prepare(
            rawText = text,
            customLexicon = customLexicon,
            enableProsodyEnhancement = config.naturalEnhancement
        )
        if (preparedText.isBlank()) {
            return@withLock SynthesisMetrics(sampleRate = config.voice.sampleRate)
        }

        val startNs = System.nanoTime()
        val effectiveNoiseScale = computeNoiseScale(config)

        val needLoad = activeTts == null ||
            activeVoiceId != config.voice.id ||
            abs(activeNoiseScale - effectiveNoiseScale) > 0.04f

        if (needLoad) onPreparingModel?.invoke(true)
        val tts = try {
            ensureModelLoadedLocked(config.voice, effectiveNoiseScale)
        } finally {
            if (needLoad) onPreparingModel?.invoke(false)
        }

        if (isCancelled()) {
            return@withLock SynthesisMetrics(sampleRate = loadedSampleRate)
        }

        val sampleRate = tts.sampleRate().takeIf { it > 0 } ?: 22050
        loadedSampleRate = sampleRate

        val rateBias = if (config.naturalEnhancement) config.voice.speakingRateBias else 1.0f
        val speed = (config.speed * rateBias).coerceIn(0.55f, 1.85f)
        val silenceScale = (0.20f * config.pauseScale).coerceIn(0.05f, 0.90f)
        val genConfig = GenerationConfig(
            silenceScale = silenceScale,
            speed = speed,
            sid = 0
        )

        var firstAudioMs = 0L
        var totalSamples = 0L
        val synthStartNs = System.nanoTime()

        fun emitFloatSamples(floatSamples: FloatArray) {
            if (floatSamples.isEmpty() || isCancelled()) return
            if (firstAudioMs == 0L) {
                firstAudioMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            }
            var offset = 0
            while (offset < floatSamples.size && !isCancelled()) {
                val len = (floatSamples.size - offset).coerceAtMost(STREAM_SUBCHUNK_SAMPLES)
                val pcm = ShortArray(len)
                var sumSq = 0.0
                for (i in 0 until len) {
                    val f = floatSamples[offset + i].coerceIn(-1f, 1f)
                    pcm[i] = (f * 32767f).toInt().toShort()
                    sumSq += (f * f).toDouble()
                }
                val rms = (sqrt(sumSq / len) * 2.4).toFloat().coerceIn(0.04f, 1.0f)
                onChunk(pcm, sampleRate, rms)
                offset += len
                totalSamples += len
            }
        }

        // Stream segment-by-segment in Kotlin using generateWithConfig() (no JNI callback).
        // Kotlin 2.x invokedynamic lambdas only expose invoke(Object):Object, which causes
        // sherpa-onnx's C++ CallCallback GetMethodID("([F)Ljava/lang/Integer;") to throw a
        // pending NoSuchMethodError and abort ART CheckJNI on the next JNI call.
        val segments = PersianNeuralPreprocessor.splitIntoSegments(preparedText)
        for (segment in segments) {
            if (isCancelled()) break
            val spoken = segment.text.replace(Regex("""[.,،؛;…:]+"""), " ").trim()
            if (spoken.isNotEmpty()) {
                val generated = tts.generateWithConfig(spoken, genConfig)
                val rawSamples = generated.samples
                if (rawSamples.isNotEmpty()) {
                    val processed = if (config.naturalEnhancement) {
                        VoiceMasteringProcessor.master(rawSamples, sampleRate)
                    } else {
                        rawSamples
                    }
                    emitFloatSamples(processed)
                }
            }
            if (!isCancelled() && segment.pauseAfterMs > 0) {
                val pauseMs = (segment.pauseAfterMs * config.pauseScale.coerceIn(0.4f, 1.8f)).toInt()
                val silenceLen = (sampleRate * pauseMs) / 1000
                if (silenceLen > 0) {
                    val silence = ShortArray(silenceLen)
                    onChunk(silence, sampleRate, 0.04f)
                    totalSamples += silenceLen
                }
            }
        }

        if (!isCancelled() && totalSamples == 0L && segments.isNotEmpty()) {
            throw IllegalStateException("Neural model produced no audio samples for voice '${config.voice.id}'.")
        }

        val totalSynthMs = ((System.nanoTime() - synthStartNs) / 1_000_000L).coerceAtLeast(1L)
        val audioDurationMs = if (totalSamples > 0L) ((totalSamples * 1000L) / sampleRate).coerceAtLeast(1L) else 0L
        val rtf = if (audioDurationMs > 0L) totalSynthMs.toFloat() / audioDurationMs.toFloat() else 0f
        Log.i(TAG, "Synthesized voice=${config.voice.id} enhanced=${config.naturalEnhancement} samples=$totalSamples sr=$sampleRate ttfa=${firstAudioMs}ms rtf=$rtf segments=${segments.size}")

        SynthesisMetrics(
            ttfaMs = if (firstAudioMs > 0L) firstAudioMs else totalSynthMs,
            totalSynthMs = totalSynthMs,
            audioDurationMs = audioDurationMs,
            realTimeFactor = rtf,
            sampleRate = sampleRate,
            phonemeCount = 0
        )
    }

    /**
     * Generates the full PCM16 buffer for WAV export or latency benchmarking.
     */
    suspend fun synthesizeFull(
        text: String,
        config: SynthesisConfig,
        customLexicon: Map<String, String> = emptyMap()
    ): Pair<ShortArray, SynthesisMetrics> = mutex.withLock {
        val preparedText = PersianNeuralPreprocessor.prepare(
            rawText = text,
            customLexicon = customLexicon,
            enableProsodyEnhancement = config.naturalEnhancement
        )
        if (preparedText.isBlank()) {
            return@withLock ShortArray(0) to SynthesisMetrics(sampleRate = loadedSampleRate)
        }

        val startNs = System.nanoTime()
        val effectiveNoiseScale = computeNoiseScale(config)
        val tts = ensureModelLoadedLocked(config.voice, effectiveNoiseScale)
        val sampleRate = tts.sampleRate().takeIf { it > 0 } ?: 22050
        loadedSampleRate = sampleRate

        val rateBias = if (config.naturalEnhancement) config.voice.speakingRateBias else 1.0f
        val speed = (config.speed * rateBias).coerceIn(0.55f, 1.85f)
        val silenceScale = (0.20f * config.pauseScale).coerceIn(0.05f, 0.90f)
        val genConfig = GenerationConfig(
            silenceScale = silenceScale,
            speed = speed,
            sid = 0
        )

        val segments = PersianNeuralPreprocessor.splitIntoSegments(preparedText)
        val buffers = ArrayList<ShortArray>(segments.size * 2)
        var totalLen = 0
        for (segment in segments) {
            val spoken = segment.text.replace(Regex("""[.,،؛;…:]+"""), " ").trim()
            if (spoken.isNotEmpty()) {
                val generated = tts.generateWithConfig(spoken, genConfig)
                val rawSamples = generated.samples
                if (rawSamples.isNotEmpty()) {
                    val processed = if (config.naturalEnhancement) {
                        VoiceMasteringProcessor.master(rawSamples, sampleRate)
                    } else {
                        rawSamples
                    }
                    val chunk = ShortArray(processed.size) { i ->
                        (processed[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                    }
                    buffers.add(chunk)
                    totalLen += chunk.size
                }
            }
            if (segment.pauseAfterMs > 0) {
                val pauseMs = (segment.pauseAfterMs * config.pauseScale.coerceIn(0.4f, 1.8f)).toInt()
                val silenceLen = (sampleRate * pauseMs) / 1000
                if (silenceLen > 0) {
                    buffers.add(ShortArray(silenceLen))
                    totalLen += silenceLen
                }
            }
        }

        val pcm = ShortArray(totalLen)
        var offset = 0
        for (buf in buffers) {
            System.arraycopy(buf, 0, pcm, offset, buf.size)
            offset += buf.size
        }

        val totalSynthMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        val audioDurationMs = if (pcm.isNotEmpty()) ((pcm.size.toLong() * 1000L) / sampleRate).coerceAtLeast(1L) else 0L
        val rtf = if (audioDurationMs > 0L) totalSynthMs.toFloat() / audioDurationMs.toFloat() else 0f

        pcm to SynthesisMetrics(
            ttfaMs = totalSynthMs,
            totalSynthMs = totalSynthMs,
            audioDurationMs = audioDurationMs,
            realTimeFactor = rtf,
            sampleRate = sampleRate,
            phonemeCount = 0
        )
    }

    suspend fun release() = mutex.withLock {
        releaseLocked()
    }

    fun releaseBlocking() {
        try {
            activeTts?.release()
        } catch (_: Exception) {
        } finally {
            activeTts = null
            activeVoiceId = null
        }
    }

    private fun releaseLocked() {
        releaseBlocking()
    }

    private fun ensureModelLoadedLocked(voice: VoiceProfile, noiseScale: Float): OfflineTts {
        val current = activeTts
        if (current != null &&
            activeVoiceId == voice.id &&
            abs(activeNoiseScale - noiseScale) <= 0.04f
        ) {
            return current
        }

        releaseLocked()
        ensureSharedAssetsExtracted()
        val modelFile = ensureVoiceModelExtracted(voice)

        val numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val vitsConfig = OfflineTtsVitsModelConfig(
            model = modelFile.absolutePath,
            lexicon = "",
            tokens = tokensFile.absolutePath,
            dataDir = espeakDir.absolutePath,
            dictDir = "",
            noiseScale = noiseScale,
            noiseScaleW = voice.noiseScaleW,
            lengthScale = 1.0f
        )
        val modelConfig = OfflineTtsModelConfig(
            vits = vitsConfig,
            numThreads = numThreads,
            debug = false,
            provider = "cpu"
        )
        val ttsConfig = OfflineTtsConfig(
            model = modelConfig,
            ruleFsts = "",
            ruleFars = "",
            maxNumSentences = 1,
            silenceScale = 0.20f
        )

        preloadX86OnnxRuntimeIfNeeded()
        Log.i(TAG, "Loading OfflineTts voice=${voice.id} model=${modelFile.absolutePath} espeak=${espeakDir.absolutePath}")
        val created = OfflineTts(assetManager = null, config = ttsConfig)
        activeTts = created
        activeVoiceId = voice.id
        activeNoiseScale = noiseScale
        loadedSampleRate = created.sampleRate().takeIf { it > 0 } ?: 22050
        Log.i(TAG, "Loaded OfflineTts voice=${voice.id} sampleRate=$loadedSampleRate speakers=${created.numSpeakers()}")
        return created
    }

    @Volatile
    private var onnxRuntimePreloaded = false

    private fun preloadX86OnnxRuntimeIfNeeded() {
        if (onnxRuntimePreloaded) return
        val arch = System.getProperty("os.arch")?.lowercase().orEmpty()
        if (arch == "i686" || arch == "x86" || arch == "i386") {
            try {
                // On 32-bit x86, libsherpa-onnx-jni.so dynamically depends on libonnxruntime.so.
                System.loadLibrary("onnxruntime")
            } catch (e: UnsatisfiedLinkError) {
                Log.w(TAG, "Optional x86 onnxruntime preload skipped: ${e.message}")
            }
        }
        onnxRuntimePreloaded = true
    }

    private fun ensureSharedAssetsExtracted() {
        if (!rootDir.exists()) rootDir.mkdirs()

        val marker = File(espeakDir, ESPEAK_READY_MARKER)
        if (!marker.exists()) {
            copyAssetTree(ASSETS_ESPEAK_DIR, espeakDir)
            marker.writeText("ok")
        }

        if (!tokensFile.exists() || tokensFile.length() == 0L) {
            copyAssetFileAtomic(SHARED_TOKENS_ASSET, tokensFile)
        }
    }

    private fun ensureVoiceModelExtracted(voice: VoiceProfile): File {
        val targetDir = File(rootDir, "models/${voice.modelDir}")
        if (!targetDir.exists()) targetDir.mkdirs()
        val targetFile = File(targetDir, voice.onnxFileName)
        val assetPath = "$ASSETS_MODELS_DIR/${voice.modelDir}/${voice.onnxFileName}"

        val assetSize = try {
            context.assets.openFd(assetPath).use { it.length }
        } catch (_: Exception) {
            -1L
        }

        val needsCopy = !targetFile.exists() ||
            targetFile.length() < 1_000_000L ||
            (assetSize > 0L && targetFile.length() != assetSize)

        if (needsCopy) {
            copyAssetFileAtomic(assetPath, targetFile)
        }
        return targetFile
    }

    private fun copyAssetTree(assetPath: String, targetDir: File) {
        val children = context.assets.list(assetPath) ?: return
        if (children.isEmpty()) {
            copyAssetFileAtomic(assetPath, targetDir)
            return
        }
        if (!targetDir.exists()) targetDir.mkdirs()
        for (child in children) {
            copyAssetTree("$assetPath/$child", File(targetDir, child))
        }
    }

    private fun copyAssetFileAtomic(assetPath: String, destFile: File) {
        destFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val tmpFile = File(destFile.parentFile, "${destFile.name}.tmp")
        if (tmpFile.exists()) tmpFile.delete()
        context.assets.open(assetPath).use { input ->
            FileOutputStream(tmpFile).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        if (destFile.exists()) destFile.delete()
        if (!tmpFile.renameTo(destFile)) {
            tmpFile.copyTo(destFile, overwrite = true)
            tmpFile.delete()
        }
    }

    private fun computeNoiseScale(config: SynthesisConfig): Float {
        val baseNoise = if (config.naturalEnhancement) config.voice.noiseScale else DEFAULT_NOISE_SCALE
        val scaled = baseNoise * (0.55f + 0.45f * config.intonationDepth)
        return scaled.coerceIn(0.35f, 0.90f)
    }
}
