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
        val config = SynthesisConfig(voice = PersianVoices.AMIR, sampleRate = 22050, lowLatencyMode = true)

        val (pcm, metrics) = synth.synthesizeFull(g2p.tokens, config)
        val peak = pcm.maxOfOrNull { abs(it.toInt()) } ?: 0
        val rms = kotlin.math.sqrt(pcm.map { it.toDouble() * it.toDouble() }.average())
        println("SYNTH_STATS: samples=${pcm.size}, peak=$peak, rms=${rms.toInt()}, rtf=${metrics.realTimeFactor}")
        assertTrue("Expected non-empty PCM output", pcm.size > 1000)
        assertTrue("Expected clear audible peak > 4000, got $peak", peak > 4000)
        assertTrue("Expected clean non-clipping headroom < 32500, got $peak", peak < 32500)
        assertTrue("Expected faster-than-real-time synthesis (RTF < 1.0), got ${metrics.realTimeFactor}", metrics.realTimeFactor < 1.0f)

        val wav = WavExporter.encodeWavBytes(pcm, config.sampleRate)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals(44 + pcm.size * 2, wav.size)
    }

    @Test
    fun neuralPreprocessorExpandsTimeInsertsEzafeAndPreservesUserHarakat() {
        val timeText = PersianTextNormalizer.normalize("ساعت ۱۴:۳۵ است.", naturalSpeech = true)
        assertTrue("Expected natural time words, got: $timeText", timeText.contains("چهارده و سی و پنج دقیقه"))

        val prepared = com.example.engine.persian.PersianNeuralPreprocessor.prepare(
            rawText = "صدای فارسی آفلاین آماده است.",
            enableProsodyEnhancement = true
        )
        assertTrue("Expected ezāfe kasra in: $prepared", prepared.contains('\u0650'))

        val withUserHarakat = com.example.engine.persian.PersianNeuralPreprocessor.prepare(
            rawText = "کِتابِ مَن",
            enableProsodyEnhancement = true
        )
        assertTrue("Expected user harakat preserved in: $withUserHarakat", withUserHarakat.contains("کِتابِ"))
    }

    @Test
    fun neuralPreprocessorAppliesPersianAndLatinLexiconOverrides() {
        val custom = mapOf(
            "آواز" to "آواْز",
            "کافه" to "k a: f e"
        )
        val out = com.example.engine.persian.PersianNeuralPreprocessor.prepare(
            rawText = "آواز در کافه.",
            customLexicon = custom,
            enableProsodyEnhancement = true
        )
        assertTrue("Expected Persian override in: $out", out.contains("آواْز"))
        assertTrue("Expected Latin-to-Persian override in: $out", out.contains("کافِ"))
    }

    @Test
    fun neuralPreprocessorSplitsSegmentsWithNaturalPauses() {
        val segments = com.example.engine.persian.PersianNeuralPreprocessor.splitIntoSegments(
            "سلام! حالتون چطوره؟ همه چیز آماده است."
        )
        assertEquals(3, segments.size)
        assertEquals(260, segments[0].pauseAfterMs)
        assertEquals(300, segments[1].pauseAfterMs)
        assertEquals(0, segments[2].pauseAfterMs)
        assertFalse(segments[2].text.contains('.'))

        val commaPeriod = com.example.engine.persian.PersianNeuralPreprocessor.splitIntoSegments(
            "سلام، خوبی. همه چیز عالیه، ممنون."
        )
        assertEquals(4, commaPeriod.size)
        assertEquals("سلام", commaPeriod[0].text)
        assertEquals(130, commaPeriod[0].pauseAfterMs)
        assertEquals("خوبی", commaPeriod[1].text)
        assertEquals(240, commaPeriod[1].pauseAfterMs)
        assertEquals("همه چیز عالیه", commaPeriod[2].text)
        assertEquals(130, commaPeriod[2].pauseAfterMs)
        assertEquals("ممنون", commaPeriod[3].text)
        assertEquals(0, commaPeriod[3].pauseAfterMs)
        commaPeriod.forEach { seg ->
            assertFalse("Period must not remain in spoken text: ${seg.text}", seg.text.contains('.'))
            assertFalse("Persian comma must not remain in spoken text: ${seg.text}", seg.text.contains('،'))
            assertFalse("ASCII comma must not remain in spoken text: ${seg.text}", seg.text.contains(','))
        }

        val onlyPunct = com.example.engine.persian.PersianNeuralPreprocessor.splitIntoSegments("... ،. (،.)")
        assertTrue("Punctuation-only input must produce no spoken segments", onlyPunct.isEmpty())
    }

    @Test
    fun voiceMasteringProcessorLevelsLoudnessWithoutClippingOrNaN() {
        val sr = 22050
        val input = FloatArray(sr / 2) { i ->
            0.09f * kotlin.math.sin(2.0 * Math.PI * 220.0 * i / sr).toFloat()
        }
        val mastered = com.example.engine.neural.VoiceMasteringProcessor.master(input, sr)
        assertEquals(input.size, mastered.size)
        var maxAbs = 0f
        var sumSq = 0.0
        for (s in mastered) {
            assertFalse("Unexpected NaN/Inf in mastered output", s.isNaN() || s.isInfinite())
            val a = abs(s)
            if (a > maxAbs) maxAbs = a
            sumSq += (s * s).toDouble()
        }
        val rmsIn = kotlin.math.sqrt(input.map { it.toDouble() * it.toDouble() }.average())
        val rmsOut = kotlin.math.sqrt(sumSq / mastered.size)
        assertTrue("Expected loudness boost (in=$rmsIn, out=$rmsOut)", rmsOut > rmsIn)
        assertTrue("Expected soft ceiling below 0.95, got $maxAbs", maxAbs <= 0.95f)
    }
}
