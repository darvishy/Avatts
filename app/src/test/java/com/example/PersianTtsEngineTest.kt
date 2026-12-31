package com.example

import com.example.engine.dsp.PersianFormantSynthesizer
import com.example.engine.dsp.PersianVoices
import com.example.engine.dsp.SynthesisConfig
import com.example.engine.dsp.WavExporter
import com.example.engine.persian.PersianG2P
import com.example.engine.persian.PersianTextNormalizer
import com.example.engine.persian.PhonemeId
import com.example.engine.persian.SentenceContour
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PersianTtsEngineTest {

    @Test
    fun normalizeUnifiesArabicVariantsAndConvertsPersianNumbers() {
        val raw = "سال ۱۴۰۵، دما ۲۴.۵° و تخفیف ۱۵٪ كافيه!"
        val normalized = PersianTextNormalizer.normalize(raw)
        assertTrue("Expected Persian Yeh/Kaf", normalized.contains("کافیه"))
        assertTrue("Expected year in words", normalized.contains("هزار و چهارصد و پنج"))
        assertTrue("Expected decimal word", normalized.contains("ممیز"))
        assertTrue("Expected percent word", normalized.contains("درصد"))
        assertTrue("Expected degree word", normalized.contains("درجه"))
    }

    @Test
    fun numberConverterHandlesZeroNegativesAndThousands() {
        assertEquals("صفر", PersianTextNormalizer.convertNumberToPersian(0))
        assertEquals("منفی دوازده", PersianTextNormalizer.convertNumberToPersian(-12))
        assertEquals("هزار و چهارصد و پنج", PersianTextNormalizer.convertNumberToPersian(1405))
        assertEquals("دویست و پنجاه و شش", PersianTextNormalizer.convertNumberToPersian(256))
    }

    @Test
    fun g2pUsesBuiltInLexiconAndCustomOverrideAndQuestionContour() {
        val res = PersianG2P.convert("سلام، حالتون چطوره؟")
        assertTrue(res.tokens.isNotEmpty())
        assertTrue(res.wordCount >= 3)
        assertTrue(res.tokens.any { it.contour == SentenceContour.QUESTION })
        assertTrue("Expected /salām/ phonemes, got ${res.codeString}", res.codeString.startsWith("sala:m"))

        val overrideMap = mapOf("آواز" to "o v e z")
        val custom = PersianG2P.convert("آواز", overrideMap)
        assertEquals(
            listOf(PhonemeId.V_O, PhonemeId.C_V, PhonemeId.V_E, PhonemeId.C_Z),
            custom.tokens.map { it.id }
        )
    }

    @Test
    fun g2pHandlesSilentWawAndZwnjCompounds() {
        val khab = PersianG2P.wordToPhonemes("خواب")
        assertFalse("Silent و in خواب must not emit V_U", khab.contains(PhonemeId.V_U))
        assertTrue(khab.contains(PhonemeId.C_KH))
        assertTrue(khab.contains(PhonemeId.V_AA))

        val miravam = PersianG2P.wordToPhonemes("می‌روم")
        assertEquals(PhonemeId.C_M, miravam.first())
        assertEquals(PhonemeId.V_I, miravam[1])
    }

    @Test
    fun formantSynthesizerProducesNonSilentLowLatencyAudioAndValidWav() {
        val g2p = PersianG2P.convert("سلام! به آواز خوش آمدید.")
        val synth = PersianFormantSynthesizer()
        val config = SynthesisConfig(voice = PersianVoices.DARA, sampleRate = 22050, lowLatencyMode = true)

        val (pcm, metrics) = synth.synthesizeFull(g2p.tokens, config)
        assertTrue("Expected non-empty PCM output", pcm.size > 1000)
        assertTrue("Expected audio energy above silence", pcm.any { abs(it.toInt()) > 500 })
        assertTrue("Expected faster-than-real-time synthesis (RTF < 1.0), got ${metrics.realTimeFactor}", metrics.realTimeFactor < 1.0f)

        val wav = WavExporter.encodeWavBytes(pcm, config.sampleRate)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals(44 + pcm.size * 2, wav.size)
    }
}
