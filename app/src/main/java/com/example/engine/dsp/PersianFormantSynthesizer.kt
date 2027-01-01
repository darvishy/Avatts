package com.example.engine.dsp

import com.example.engine.persian.PhonemeId
import com.example.engine.persian.PhonemeToken
import com.example.engine.persian.SentenceContour
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Calibrated Klatt-style Parallel Formant Synthesizer for Persian (Farsi).
 *
 * Key acoustic design for high intelligibility:
 * - Unit-peak-gain 2nd-order digital resonators (eliminates cascade bass mud & clipping)
 * - Alternating-sign parallel formant summing (+F1 - F2 + F3 - F4) for clean spectral peaks
 * - Lip-radiation first-order differentiator on the glottal source (+6 dB/oct natural brightness)
 * - Place-of-articulation consonant loci, crisp plosive bursts + VOT, and shaped fricative noise
 * - Continuous state across connected phonemes inside words (no inter-phoneme amplitude dips)
 */
class PersianFormantSynthesizer {

    private enum class Manner {
        VOWEL,
        NASAL,
        APPROXIMANT,
        TAP,
        FRICATIVE,
        PLOSIVE,
        AFFRICATE,
        PAUSE
    }

    private data class FormantTarget(
        val f1: Float, val b1: Float, val a1: Float,
        val f2: Float, val b2: Float, val a2: Float,
        val f3: Float, val b3: Float, val a3: Float,
        val manner: Manner,
        val voicedGain: Float,
        val noiseGain: Float,
        val noiseFreq: Float,
        val noiseBw: Float,
        val votFraction: Float = 0f,     // fraction of phoneme after burst that stays unvoiced (VOT)
        val endF1: Float = f1,
        val endF2: Float = f2,
        val endF3: Float = f3
    )

    /**
     * Exact unit-peak-gain 2-pole digital bandpass resonator.
     * Peak gain at f0 is strictly 1.0 regardless of frequency or bandwidth.
     */
    private class PeakResonator {
        private var a = 0f
        private var b = 0f
        private var c = 0f
        private var y1 = 0f
        private var y2 = 0f

        fun configure(freqHz: Float, bwHz: Float, sampleRate: Float) {
            val f = freqHz.coerceIn(70f, sampleRate * 0.45f)
            val bw = bwHz.coerceIn(35f, 2400f)
            val r = exp((-PI * bw / sampleRate)).toFloat()
            val omega = (2.0 * PI * f / sampleRate).toFloat()
            b = 2f * r * cos(omega)
            c = -(r * r)
            val peakTerm = sqrt((1f - 2f * r * cos(2f * omega) + r * r).coerceAtLeast(1e-6f))
            a = (1f - r) * peakTerm
        }

        fun process(x: Float): Float {
            val y = a * x + b * y1 + c * y2
            y2 = y1
            y1 = y
            return y
        }

        fun reset() {
            y1 = 0f
            y2 = 0f
        }
    }

    private fun targetFor(id: PhonemeId): FormantTarget = when (id) {
        // Persian 6 monophthongs (distinct F1/F2 vowel triangle + balanced formant amplitudes)
        PhonemeId.V_A -> FormantTarget(
            710f, 80f, 1.00f, 1650f, 100f, 0.72f, 2550f, 140f, 0.36f,
            Manner.VOWEL, voicedGain = 1.00f, noiseGain = 0f, noiseFreq = 2000f, noiseBw = 600f
        )
        PhonemeId.V_E -> FormantTarget(
            470f, 68f, 0.96f, 2020f, 95f, 0.78f, 2680f, 135f, 0.42f,
            Manner.VOWEL, voicedGain = 1.00f, noiseGain = 0f, noiseFreq = 2200f, noiseBw = 600f
        )
        PhonemeId.V_O -> FormantTarget(
            460f, 72f, 1.00f, 890f, 85f, 0.62f, 2400f, 135f, 0.28f,
            Manner.VOWEL, voicedGain = 1.00f, noiseGain = 0f, noiseFreq = 1400f, noiseBw = 500f
        )
        PhonemeId.V_AA -> FormantTarget(
            640f, 78f, 1.00f, 1030f, 90f, 0.68f, 2520f, 140f, 0.32f,
            Manner.VOWEL, voicedGain = 1.00f, noiseGain = 0f, noiseFreq = 1600f, noiseBw = 500f
        )
        PhonemeId.V_I -> FormantTarget(
            285f, 60f, 0.88f, 2360f, 95f, 0.85f, 3040f, 150f, 0.50f,
            Manner.VOWEL, voicedGain = 0.96f, noiseGain = 0f, noiseFreq = 2600f, noiseBw = 600f
        )
        PhonemeId.V_U -> FormantTarget(
            310f, 64f, 0.95f, 740f, 80f, 0.58f, 2280f, 130f, 0.24f,
            Manner.VOWEL, voicedGain = 0.96f, noiseGain = 0f, noiseFreq = 1200f, noiseBw = 450f
        )

        // Diphthongs with clear gliding end formants
        PhonemeId.V_EY -> FormantTarget(
            490f, 72f, 0.96f, 1880f, 95f, 0.76f, 2620f, 140f, 0.40f,
            Manner.VOWEL, voicedGain = 1.00f, noiseGain = 0f, noiseFreq = 2200f, noiseBw = 600f,
            endF1 = 295f, endF2 = 2340f, endF3 = 2980f
        )
        PhonemeId.V_OW -> FormantTarget(
            470f, 74f, 0.98f, 930f, 88f, 0.62f, 2400f, 135f, 0.28f,
            Manner.VOWEL, voicedGain = 1.00f, noiseGain = 0f, noiseFreq = 1400f, noiseBw = 500f,
            endF1 = 315f, endF2 = 740f, endF3 = 2280f
        )

        // Nasals (clear low nasal murmur without overpowering adjacent vowels)
        PhonemeId.C_M -> FormantTarget(
            260f, 75f, 0.62f, 1050f, 140f, 0.28f, 2250f, 180f, 0.14f,
            Manner.NASAL, voicedGain = 0.68f, noiseGain = 0f, noiseFreq = 1000f, noiseBw = 400f
        )
        PhonemeId.C_N -> FormantTarget(
            270f, 75f, 0.62f, 1580f, 140f, 0.32f, 2550f, 180f, 0.18f,
            Manner.NASAL, voicedGain = 0.68f, noiseGain = 0f, noiseFreq = 1500f, noiseBw = 450f
        )

        // Liquids & Glide
        PhonemeId.C_L -> FormantTarget(
            360f, 75f, 0.78f, 1280f, 110f, 0.52f, 2720f, 150f, 0.30f,
            Manner.APPROXIMANT, voicedGain = 0.80f, noiseGain = 0f, noiseFreq = 1800f, noiseBw = 500f
        )
        PhonemeId.C_R -> FormantTarget(
            380f, 85f, 0.72f, 1450f, 120f, 0.50f, 1880f, 150f, 0.34f,
            Manner.TAP, voicedGain = 0.76f, noiseGain = 0.08f, noiseFreq = 2200f, noiseBw = 700f
        )
        PhonemeId.C_Y -> FormantTarget(
            275f, 65f, 0.82f, 2320f, 100f, 0.72f, 2960f, 150f, 0.42f,
            Manner.APPROXIMANT, voicedGain = 0.86f, noiseGain = 0.02f, noiseFreq = 2800f, noiseBw = 700f
        )

        // Voiced Fricatives
        PhonemeId.C_V -> FormantTarget(
            320f, 95f, 0.50f, 1120f, 150f, 0.30f, 2380f, 180f, 0.18f,
            Manner.FRICATIVE, voicedGain = 0.54f, noiseGain = 0.24f, noiseFreq = 2500f, noiseBw = 1400f
        )
        PhonemeId.C_Z -> FormantTarget(
            300f, 95f, 0.48f, 1680f, 140f, 0.32f, 2600f, 180f, 0.20f,
            Manner.FRICATIVE, voicedGain = 0.50f, noiseGain = 0.46f, noiseFreq = 5800f, noiseBw = 1600f
        )
        PhonemeId.C_ZH -> FormantTarget(
            310f, 95f, 0.48f, 1880f, 140f, 0.34f, 2520f, 180f, 0.22f,
            Manner.FRICATIVE, voicedGain = 0.52f, noiseGain = 0.42f, noiseFreq = 2850f, noiseBw = 950f
        )

        // Unvoiced Fricatives (zero glottal voicing, distinct spectral bands)
        PhonemeId.C_F -> FormantTarget(
            380f, 140f, 0.18f, 1300f, 180f, 0.22f, 2450f, 200f, 0.18f,
            Manner.FRICATIVE, voicedGain = 0f, noiseGain = 0.34f, noiseFreq = 3600f, noiseBw = 2000f
        )
        PhonemeId.C_S -> FormantTarget(
            360f, 140f, 0.12f, 1720f, 160f, 0.22f, 2650f, 190f, 0.24f,
            Manner.FRICATIVE, voicedGain = 0f, noiseGain = 0.62f, noiseFreq = 6100f, noiseBw = 1500f
        )
        PhonemeId.C_SH -> FormantTarget(
            360f, 140f, 0.14f, 1950f, 160f, 0.26f, 2550f, 180f, 0.24f,
            Manner.FRICATIVE, voicedGain = 0f, noiseGain = 0.56f, noiseFreq = 2750f, noiseBw = 900f
        )
        PhonemeId.C_KH -> FormantTarget(
            460f, 140f, 0.24f, 1200f, 170f, 0.32f, 2320f, 200f, 0.20f,
            Manner.FRICATIVE, voicedGain = 0.04f, noiseGain = 0.48f, noiseFreq = 1650f, noiseBw = 750f
        )
        PhonemeId.C_H -> FormantTarget(
            540f, 160f, 0.28f, 1520f, 180f, 0.34f, 2500f, 200f, 0.22f,
            Manner.FRICATIVE, voicedGain = 0.08f, noiseGain = 0.36f, noiseFreq = 1550f, noiseBw = 1100f
        )

        // Voiced Plosives (voice bar + rapid burst + crisp formant locus)
        PhonemeId.C_B -> FormantTarget(
            240f, 100f, 0.42f, 820f, 140f, 0.32f, 2220f, 180f, 0.16f,
            Manner.PLOSIVE, voicedGain = 0.42f, noiseGain = 0.28f, noiseFreq = 750f, noiseBw = 650f, votFraction = 0.08f
        )
        PhonemeId.C_D -> FormantTarget(
            255f, 100f, 0.42f, 1760f, 140f, 0.38f, 2640f, 180f, 0.22f,
            Manner.PLOSIVE, voicedGain = 0.42f, noiseGain = 0.38f, noiseFreq = 3700f, noiseBw = 1300f, votFraction = 0.10f
        )
        PhonemeId.C_G -> FormantTarget(
            265f, 100f, 0.42f, 2020f, 140f, 0.38f, 2360f, 180f, 0.20f,
            Manner.PLOSIVE, voicedGain = 0.42f, noiseGain = 0.34f, noiseFreq = 1950f, noiseBw = 850f, votFraction = 0.12f
        )
        PhonemeId.C_Q -> FormantTarget(
            360f, 110f, 0.42f, 980f, 140f, 0.34f, 2240f, 180f, 0.18f,
            Manner.PLOSIVE, voicedGain = 0.40f, noiseGain = 0.38f, noiseFreq = 1250f, noiseBw = 700f, votFraction = 0.14f
        )

        // Unvoiced Plosives (silent closure + crisp burst + aspirated VOT)
        PhonemeId.C_P -> FormantTarget(
            280f, 120f, 0.22f, 840f, 150f, 0.26f, 2220f, 190f, 0.16f,
            Manner.PLOSIVE, voicedGain = 0f, noiseGain = 0.44f, noiseFreq = 850f, noiseBw = 800f, votFraction = 0.32f
        )
        PhonemeId.C_T -> FormantTarget(
            300f, 120f, 0.22f, 1780f, 150f, 0.32f, 2660f, 190f, 0.22f,
            Manner.PLOSIVE, voicedGain = 0f, noiseGain = 0.58f, noiseFreq = 4200f, noiseBw = 1400f, votFraction = 0.35f
        )
        PhonemeId.C_K -> FormantTarget(
            310f, 120f, 0.22f, 2060f, 150f, 0.32f, 2380f, 190f, 0.20f,
            Manner.PLOSIVE, voicedGain = 0f, noiseGain = 0.52f, noiseFreq = 2150f, noiseBw = 900f, votFraction = 0.38f
        )
        PhonemeId.C_GLOTTAL -> FormantTarget(
            420f, 120f, 0.25f, 1400f, 150f, 0.22f, 2450f, 180f, 0.14f,
            Manner.PLOSIVE, voicedGain = 0.08f, noiseGain = 0.16f, noiseFreq = 1400f, noiseBw = 650f, votFraction = 0.15f
        )

        // Affricates (stop closure + fricated release)
        PhonemeId.C_CH -> FormantTarget(
            340f, 130f, 0.16f, 1980f, 150f, 0.28f, 2580f, 180f, 0.24f,
            Manner.AFFRICATE, voicedGain = 0f, noiseGain = 0.60f, noiseFreq = 3250f, noiseBw = 1100f
        )
        PhonemeId.C_J -> FormantTarget(
            300f, 100f, 0.44f, 1920f, 140f, 0.34f, 2540f, 180f, 0.22f,
            Manner.AFFRICATE, voicedGain = 0.48f, noiseGain = 0.46f, noiseFreq = 3100f, noiseBw = 1050f
        )

        PhonemeId.PAUSE_WORD, PhonemeId.PAUSE_SHORT, PhonemeId.PAUSE_LONG -> FormantTarget(
            480f, 140f, 0f, 1480f, 180f, 0f, 2500f, 200f, 0f,
            Manner.PAUSE, voicedGain = 0f, noiseGain = 0f, noiseFreq = 1800f, noiseBw = 600f
        )
    }

    fun synthesizeStreaming(
        tokens: List<PhonemeToken>,
        config: SynthesisConfig,
        isCancelled: () -> Boolean = { false },
        onChunk: (SynthesisChunk) -> Unit
    ): SynthesisMetrics {
        if (tokens.isEmpty()) return SynthesisMetrics(sampleRate = config.sampleRate)

        val startNs = System.nanoTime()
        var firstChunkNs = 0L
        var totalSamples = 0L

        val sr = config.sampleRate.toFloat()
        val f1Res = PeakResonator()
        val f2Res = PeakResonator()
        val f3Res = PeakResonator()
        val f4Res = PeakResonator()
        val noiseRes = PeakResonator()

        val rng = Random(42)
        var glottalPhase = 0.0
        var prevGlottal = 0f
        var prevVoicedGain = 0f
        var prevSample = 0f
        var dcPrevIn = 0f
        var dcPrevOut = 0f

        val voice = config.voice
        val effectiveRate = (config.speed * voice.speakingRateBias).coerceIn(0.55f, 2.0f)
        val baseF0 = (128f * config.pitchMultiplier).coerceIn(75f, 340f)
        val fScale = 1.00f
        val brightness = 1.00f
        val breathiness = 0.04f
        val intonationDepth = config.intonationDepth.coerceIn(0f, 1.8f)

        f4Res.configure(3500f * fScale, 220f, sr)

        var prevTarget = targetFor(PhonemeId.PAUSE_WORD)
        var wasSilence = true
        val controlStep = 24 // ~1ms control rate for razor-sharp CV transitions

        for (tokenIndex in tokens.indices) {
            if (isCancelled()) break

            val token = tokens[tokenIndex]
            val id = token.id
            val cur = targetFor(id)
            val isPause = cur.manner == Manner.PAUSE

            val durationMs = if (isPause) {
                id.baseDurationMs * config.pauseScale / effectiveRate
            } else {
                (id.baseDurationMs * token.durationScale) / effectiveRate
            }

            val numSamples = ((durationMs / 1000f) * sr).toInt().coerceAtLeast(32)
            val chunk = ShortArray(numSamples)

            if (isPause) {
                val fadeLen = minOf(numSamples, 96)
                for (i in 0 until numSamples) {
                    val decay = if (i < fadeLen) 1f - i.toFloat() / fadeLen else 0f
                    val s = prevSample * decay * 0.4f
                    chunk[i] = (s * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                }
                prevSample = 0f
                prevVoicedGain = 0f
                if (id != PhonemeId.PAUSE_WORD) {
                    f1Res.reset()
                    f2Res.reset()
                    f3Res.reset()
                    noiseRes.reset()
                    wasSilence = true
                }
                prevTarget = cur
                if (firstChunkNs == 0L) firstChunkNs = System.nanoTime()
                totalSamples += numSamples
                onChunk(SynthesisChunk(chunk, token.wordIndex, tokenIndex, 0f))
                continue
            }

            val nextToken = tokens.getOrNull(tokenIndex + 1)
            val nextRawTarget = nextToken?.let { targetFor(it.id) } ?: cur
            val nextIsPause = nextRawTarget.manner == Manner.PAUSE
            val nextTarget = if (nextIsPause) cur else nextRawTarget

            // Prosodic F0 contour
            val pos = token.relativePos.coerceIn(0f, 1f)
            val stressBoost = token.stress * 0.13f * intonationDepth
            val contourMod = when (token.contour) {
                SentenceContour.STATEMENT -> (0.09f - 0.21f * pos) * intonationDepth
                SentenceContour.QUESTION -> {
                    if (pos < 0.72f) (0.06f - 0.08f * pos) * intonationDepth
                    else ((pos - 0.72f) / 0.28f) * 0.34f * intonationDepth
                }
                SentenceContour.EXCLAMATION -> (0.15f - 0.13f * pos) * intonationDepth
            }
            val startF0 = baseF0 * (1f + contourMod + stressBoost).coerceIn(0.68f, 1.55f)
            val endF0 = if (token.contour == SentenceContour.QUESTION && pos > 0.75f) {
                startF0 * 1.12f
            } else {
                startF0 * (1f - 0.03f * intonationDepth)
            }

            val transitionIn = when {
                wasSilence -> 0f
                cur.manner == Manner.VOWEL && prevTarget.manner == Manner.PLOSIVE -> numSamples * 0.38f
                cur.manner == Manner.VOWEL -> numSamples * 0.24f
                else -> numSamples * 0.18f
            }.coerceAtLeast(1f)
            val transitionOut = if (nextIsPause) 0f else (numSamples * 0.18f).coerceAtLeast(1f)

            var sumSq = 0.0

            for (i in 0 until numSamples) {
                val t = i.toFloat() / numSamples.toFloat()

                if (i % controlStep == 0) {
                    val baseF1 = lerp(cur.f1, cur.endF1, t)
                    val baseF2 = lerp(cur.f2, cur.endF2, t)
                    val baseF3 = lerp(cur.f3, cur.endF3, t)

                    var f1 = if (!wasSilence && i < transitionIn) {
                        lerp(prevTarget.endF1, baseF1, smoothstep(i / transitionIn))
                    } else baseF1

                    var f2 = if (!wasSilence && i < transitionIn) {
                        lerp(prevTarget.endF2, baseF2, smoothstep(i / transitionIn))
                    } else baseF2

                    var f3 = if (!wasSilence && i < transitionIn) {
                        lerp(prevTarget.endF3, baseF3, smoothstep(i / transitionIn))
                    } else baseF3

                    if (transitionOut > 0f && i > numSamples - transitionOut) {
                        val outT = smoothstep((i - (numSamples - transitionOut)) / transitionOut) * 0.35f
                        f1 = lerp(f1, nextTarget.f1, outT)
                        f2 = lerp(f2, nextTarget.f2, outT)
                        f3 = lerp(f3, nextTarget.f3, outT)
                    }

                    f1Res.configure(f1 * fScale, cur.b1, sr)
                    f2Res.configure(f2 * fScale, cur.b2, sr)
                    f3Res.configure(f3 * fScale, cur.b3, sr)
                    noiseRes.configure(cur.noiseFreq * (0.94f + 0.06f * fScale), cur.noiseBw, sr)
                }

                // Klatt88 glottal flow derivative: sharp glottal closure excites F1/F2/F3 clearly
                val curF0 = lerp(startF0, endF0, t) * (1f + (rng.nextFloat() - 0.5f) * 0.006f)
                glottalPhase += curF0 / sr
                if (glottalPhase >= 1.0) glottalPhase -= 1.0
                val glottalDeriv = klatt88Derivative(glottalPhase.toFloat())
                // Slight high-frequency shimmer control
                val radiatedGlottal = (glottalDeriv - 0.25f * prevGlottal) * 2.6f
                prevGlottal = glottalDeriv

                val whiteNoise = rng.nextFloat() * 2f - 1f

                // Smooth voicing & noise envelopes (continuous across connected segments)
                val targetVoiced = computeVoicedLevel(t, cur, wasSilence, nextIsPause)
                val smoothedVoiced = lerp(prevVoicedGain, targetVoiced, if (i < 48) i / 48f else 1f)

                val voicedExcitation = (radiatedGlottal + whiteNoise * breathiness * 0.55f) * smoothedVoiced
                val noiseEnv = computeNoiseLevel(t, cur, wasSilence, nextIsPause)
                val fricationExcitation = whiteNoise * cur.noiseGain * noiseEnv

                // Parallel alternating-sign formant branches (+F1 - F2 + F3 - F4)
                val y1 = f1Res.process(voicedExcitation) * cur.a1
                val y2 = f2Res.process(voicedExcitation) * cur.a2 * brightness
                val y3 = f3Res.process(voicedExcitation) * cur.a3 * brightness
                val y4 = f4Res.process(voicedExcitation) * 0.18f * brightness

                val vocalPath = (y1 - y2 + y3 - y4) * 1.45f

                // Shaped consonant frication / burst path (10-15dB softer than vowels, crisp & unclipped)
                val noisePath = if (cur.noiseGain > 0f) {
                    val shaped = noiseRes.process(fricationExcitation)
                    val burstClick = if (cur.manner == Manner.PLOSIVE && t in 0.42f..0.52f) {
                        fricationExcitation * 0.16f
                    } else 0f
                    (shaped * 0.42f + burstClick) * brightness.coerceIn(0.85f, 1.25f)
                } else 0f

                var sample = vocalPath + noisePath

                // Gentle DC blocker
                val dcOut = sample - dcPrevIn + 0.995f * dcPrevOut
                dcPrevIn = sample
                dcPrevOut = dcOut
                sample = dcOut

                // Soft safety limiter only above 0.85 to preserve linear clarity
                if (sample > 0.85f) {
                    sample = 0.85f + 0.14f * ((sample - 0.85f) / (1f + (sample - 0.85f)))
                } else if (sample < -0.85f) {
                    sample = -0.85f - 0.14f * ((-sample - 0.85f) / (1f + (-sample - 0.85f)))
                }

                prevSample = sample
                chunk[i] = (sample * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                sumSq += (sample * sample).toDouble()
            }

            prevVoicedGain = cur.voicedGain
            prevTarget = cur
            wasSilence = false
            if (firstChunkNs == 0L) firstChunkNs = System.nanoTime()
            totalSamples += numSamples
            val rms = sqrt(sumSq / numSamples.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f)
            onChunk(SynthesisChunk(chunk, token.wordIndex, tokenIndex, rms))
        }

        val endNs = System.nanoTime()
        val totalSynthMs = ((endNs - startNs) / 1_000_000L).coerceAtLeast(1L)
        val ttfaMs = if (firstChunkNs > 0L) {
            ((firstChunkNs - startNs) / 1_000_000L).coerceAtLeast(1L)
        } else 0L
        val audioDurationMs = ((totalSamples * 1000L) / sr.toLong()).coerceAtLeast(1L)
        val rtf = totalSynthMs.toFloat() / audioDurationMs.toFloat()

        return SynthesisMetrics(
            ttfaMs = ttfaMs,
            totalSynthMs = totalSynthMs,
            audioDurationMs = audioDurationMs,
            realTimeFactor = rtf,
            sampleRate = config.sampleRate,
            phonemeCount = tokens.size
        )
    }

    fun synthesizeFull(
        tokens: List<PhonemeToken>,
        config: SynthesisConfig
    ): Pair<ShortArray, SynthesisMetrics> {
        val buffers = ArrayList<ShortArray>(tokens.size)
        var totalSize = 0
        val metrics = synthesizeStreaming(tokens, config) { chunk ->
            buffers.add(chunk.samples)
            totalSize += chunk.samples.size
        }
        val combined = ShortArray(totalSize)
        var offset = 0
        for (buf in buffers) {
            System.arraycopy(buf, 0, combined, offset, buf.size)
            offset += buf.size
        }
        return combined to metrics
    }

    private fun klatt88Derivative(phase: Float): Float {
        val openQuotient = 0.58f
        return if (phase < openQuotient) {
            val u = phase / openQuotient
            2f * u - 3f * u * u
        } else {
            0f
        }
    }

    private fun computeVoicedLevel(
        t: Float,
        target: FormantTarget,
        wasSilence: Boolean,
        nextIsPause: Boolean
    ): Float {
        val edgeAttack = if (wasSilence) smoothstep((t / 0.14f).coerceIn(0f, 1f)) else 1f
        val edgeRelease = if (nextIsPause) smoothstep(((1f - t) / 0.16f).coerceIn(0f, 1f)) else 1f
        val base = when (target.manner) {
            Manner.PLOSIVE -> when {
                t < 0.42f -> if (target.voicedGain > 0f) 0.24f else 0f // Voice bar vs silent closure
                t < 0.42f + target.votFraction -> if (target.voicedGain > 0f) 0.55f else 0f
                else -> target.voicedGain
            }
            Manner.AFFRICATE -> when {
                t < 0.28f -> if (target.voicedGain > 0f) 0.22f else 0f
                else -> target.voicedGain
            }
            Manner.TAP -> {
                val dip = if (t in 0.32f..0.58f) 0.28f + 0.72f * abs((t - 0.45f) / 0.13f) else 1f
                target.voicedGain * dip
            }
            Manner.VOWEL -> target.voicedGain * (0.94f + 0.06f * sin(PI.toFloat() * t))
            else -> target.voicedGain
        }
        return base * edgeAttack * edgeRelease
    }

    private fun computeNoiseLevel(
        t: Float,
        target: FormantTarget,
        wasSilence: Boolean,
        nextIsPause: Boolean
    ): Float {
        if (target.noiseGain <= 0f) return 0f
        return when (target.manner) {
            Manner.PLOSIVE -> when {
                t < 0.42f -> 0f
                t < 0.56f -> 1.0f // Crisp plosive burst
                else -> 0.52f * (1f - (t - 0.56f) / 0.44f).coerceAtLeast(0f) // VOT aspiration
            }
            Manner.AFFRICATE -> when {
                t < 0.28f -> 0f
                t < 0.44f -> 1.0f
                else -> 0.88f
            }
            else -> {
                val a = if (wasSilence) smoothstep((t / 0.14f).coerceIn(0f, 1f)) else smoothstep((t / 0.08f).coerceIn(0f, 1f))
                val r = if (nextIsPause) smoothstep(((1f - t) / 0.14f).coerceIn(0f, 1f)) else smoothstep(((1f - t) / 0.08f).coerceIn(0f, 1f))
                a * r
            }
        }
    }

    private fun smoothstep(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
