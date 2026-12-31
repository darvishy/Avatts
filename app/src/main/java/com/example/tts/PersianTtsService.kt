package com.example.tts

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import com.example.AvazApplication
import com.example.engine.dsp.PersianFormantSynthesizer
import com.example.engine.dsp.PersianVoices
import com.example.engine.dsp.SynthesisConfig
import com.example.engine.persian.PersianG2P
import kotlinx.coroutines.runBlocking
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Real Android System TextToSpeechService backed by the built-in offline Persian
 * formant synthesizer. Allows other apps & TalkBack to speak Persian with zero internet.
 */
class PersianTtsService : TextToSpeechService() {

    private val synthesizer = PersianFormantSynthesizer()
    private val stopped = AtomicBoolean(false)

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
        val sampleRate = 22050
        callback.start(sampleRate, AudioFormat.ENCODING_PCM_16BIT, 1)

        val app = application as? AvazApplication
        val customLexicon = if (app != null) {
            runBlocking { app.container.repository.getLexiconSnapshotMap() }
        } else emptyMap()

        val speechRate = (request.speechRate / 100f).coerceIn(0.6f, 1.8f)
        val pitch = (request.pitch / 100f).coerceIn(0.75f, 1.35f)
        val config = SynthesisConfig(
            voice = PersianVoices.DARA,
            speed = speechRate,
            pitchMultiplier = pitch,
            sampleRate = sampleRate,
            lowLatencyMode = true
        )

        val g2p = PersianG2P.convert(text, customLexicon)
        val maxBuf = callback.maxBufferSize.coerceAtLeast(1024)

        synthesizer.synthesizeStreaming(
            tokens = g2p.tokens,
            config = config,
            isCancelled = { stopped.get() }
        ) { chunk ->
            if (stopped.get()) return@synthesizeStreaming
            val bytes = ByteArray(chunk.samples.size * 2)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(chunk.samples)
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
        callback.done()
    }
}
