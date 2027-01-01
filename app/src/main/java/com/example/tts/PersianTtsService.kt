package com.example.tts

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import com.example.AvazApplication
import com.example.engine.dsp.PersianVoices
import com.example.engine.dsp.SynthesisConfig
import com.example.engine.neural.NeuralPersianTtsEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Android System TextToSpeechService backed by the bundled offline neural Persian
 * Piper VITS INT8 engine via Sherpa-ONNX. Zero internet permission required.
 */
class PersianTtsService : TextToSpeechService() {

    private val stopped = AtomicBoolean(false)
    private var localFallbackEngine: NeuralPersianTtsEngine? = null

    private fun getEngine(): NeuralPersianTtsEngine {
        val app = application as? AvazApplication
        if (app != null) return app.container.neuralEngine
        return localFallbackEngine ?: NeuralPersianTtsEngine(applicationContext).also {
            localFallbackEngine = it
        }
    }

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        val l = lang?.lowercase().orEmpty()
        if (l == "fas" || l == "fa" || l == "per") {
            val c = country?.uppercase().orEmpty()
            return if (c == "IRN" || c == "IR" || c.isEmpty()) {
                TextToSpeech.LANG_COUNTRY_AVAILABLE
            } else {
                TextToSpeech.LANG_AVAILABLE
            }
        }
        return TextToSpeech.LANG_NOT_SUPPORTED
    }

    override fun onGetLanguage(): Array<String> = arrayOf("fas", "IRN", "")

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int {
        return onIsLanguageAvailable(lang, country, variant)
    }

    override fun onStop() {
        stopped.set(true)
    }

    override fun onSynthesizeText(request: SynthesisRequest?, callback: SynthesisCallback?) {
        if (request == null || callback == null) return
        val text = request.charSequenceText?.toString().orEmpty()
        if (text.isBlank()) {
            callback.done()
            return
        }

        stopped.set(false)
        val app = application as? AvazApplication
        val savedConfig = try {
            app?.let { runBlocking { it.container.repository.config.first() } }
        } catch (_: Exception) {
            null
        }

        val customLexicon = try {
            app?.let { runBlocking { it.container.repository.getLexiconSnapshotMap() } } ?: emptyMap()
        } catch (_: Exception) {
            emptyMap()
        }

        val speechRate = (request.speechRate / 100f).coerceIn(0.6f, 1.8f)
        val config = (savedConfig ?: SynthesisConfig(voice = PersianVoices.DEFAULT)).copy(
            speed = speechRate,
            lowLatencyMode = true
        )

        var started = false
        val maxBuf = callback.maxBufferSize.coerceAtLeast(1024)

        try {
            runBlocking {
                getEngine().synthesizeStreaming(
                    text = text,
                    config = config,
                    customLexicon = customLexicon,
                    isCancelled = { stopped.get() }
                ) { pcmSamples, sampleRate, _ ->
                    if (stopped.get()) return@synthesizeStreaming
                    if (!started) {
                        callback.start(sampleRate, AudioFormat.ENCODING_PCM_16BIT, 1)
                        started = true
                    }
                    val bytes = ByteArray(pcmSamples.size * 2)
                    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(pcmSamples)
                    var offset = 0
                    while (offset < bytes.size && !stopped.get()) {
                        val len = (bytes.size - offset).coerceAtMost(maxBuf)
                        val written = callback.audioAvailable(bytes, offset, len)
                        if (written == TextToSpeech.ERROR) {
                            stopped.set(true)
                            break
                        }
                        offset += len
                    }
                }
            }
        } catch (_: Throwable) {
            if (!started) {
                callback.error()
                return
            }
        }

        if (!started) {
            callback.start(config.voice.sampleRate, AudioFormat.ENCODING_PCM_16BIT, 1)
        }
        callback.done()
    }

    override fun onDestroy() {
        localFallbackEngine?.releaseBlocking()
        localFallbackEngine = null
        super.onDestroy()
    }
}
