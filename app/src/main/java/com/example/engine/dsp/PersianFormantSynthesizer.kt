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
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Pure-Kotlin Klatt-style Cascade/Parallel Formant Synthesizer optimized for
 * Persian (Farsi) acoustics and sub-10ms Time-To-First-Audio (TTFA).
 *
 * Zero external dependencies, zero network access, zero native binary loading.
 */
class PersianFormantSynthesizer {

    private data class FormantTarget(
        val f1: Float, val b1: Float,
        val f2: Float, val b2: Float,
        val f3: Float, val b3: Float,
        val voicedGain: Float,
        val noiseGain: Float,
        val noiseFreq: Float,
        val noiseBw: Float,
        val isPlosive: Boolean = false,
        val isNasal: Boolean = false,
        val isTap: Boolean = false,
        val isAffricate: Boolean = false,
        val endF1: Float = f1,
        val endF2: Float = f2,
        val endF3: Float = f3
    )

    // Standard acoustic resonator (2nd-order digital biquad bandpass/formant filter)
    private class Resonator {
        private var a = 0f
        private var b = 0f
        private var c = 0f
        private var y1 = 0f
        private var y2 = 0f

        fun configure(freqHz: Float, bwHz: Float, sampleRate: Float) {
            val f = freqHz.coerceIn(80f, sampleRate * 0.45f)
            val bw = bwHz.coerceIn(30f, 1800f)
            val r = exp((-PI * bw / sampleRate)).toFloat()
            val omega = (2.0 * PI * f / sampleRate).toFloat()
            c = -(r * r)
            b = 2f * r * cos(omega)
            a = (1f - b - c)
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
        // Persian vowels (calibrated for clear Tehran Persian vowel space)
        PhonemeId.V_A -> FormantTarget(680f, 90f, 1680f, 120f, 2520f, 160f, 0.96f, 0.0f, 2000f, 500f)
        PhonemeId.V_E -> FormantTarget(490f, 75f, 1980f, 110f, 2650f, 150f, 0.95f, 0.0f, 2200f, 500f)
        PhonemeId.V_O -> FormantTarget(470f, 80f, 940f, 95f, 2420f, 140f, 0.95f, 0.0f, 1400f, 400f)
        PhonemeId.V_AA -> FormantTarget(640f, 85f, 1080f, 105f, 2540f, 150f, 1.00f, 0.0f, 1600f, 450f)
        PhonemeId.V_I -> FormantTarget(295f, 65f, 2320f, 115f, 2980f, 180f, 0.92f, 0.0f, 2600f, 600f)
        PhonemeId.V_U -> FormantTarget(325f, 70f, 780f, 85f, 2320f, 140f, 0.92f, 0.0f, 1200f, 400f)

        // Persian diphthongs (gliding formants)
        PhonemeId.V_EY -> FormantTarget(
            520f, 80f, 1850f, 115f, 2600f, 155f, 0.96f, 0.0f, 2200f, 500f,
            endF1 = 300f, endF2 = 2300f, endF3 = 2950f
        )
        PhonemeId.V_OW -> FormantTarget(
            480f, 80f, 960f, 95f, 2420f, 140f, 0.96f, 0.0f, 1400f, 400f,
            endF1 = 330f, endF2 = 760f, endF3 = 2300f
        )

        // Nasals
        PhonemeId.C_M -> FormantTarget(265f, 110f, 1120f, 200f, 2280f, 220f, 0.72f, 0.0f, 1000f, 400f, isNasal = true)
        PhonemeId.C_N -> FormantTarget(280f, 110f, 1650f, 210f, 2550f, 230f, 0.74f, 0.0f, 1500f, 450f, isNasal = true)

        // Liquids & glide
        PhonemeId.C_L -> FormantTarget(370f, 95f, 1260f, 130f, 2680f, 180f, 0.78f, 0.0f, 1800f, 500f)
        PhonemeId.C_R -> FormantTarget(390f, 110f, 1420f, 150f, 1880f, 170f, 0.74f, 0.06f, 2200f, 700f, isTap = true)
        PhonemeId.C_Y -> FormantTarget(285f, 70f, 2280f, 120f, 2940f, 180f, 0.84f, 0.02f, 2800f, 700f)

        // Voiced fricatives
        PhonemeId.C_V -> FormantTarget(340f, 130f, 1150f, 200f, 2380f, 220f, 0.45f, 0.30f, 2600f, 1100f)
        PhonemeId.C_Z -> FormantTarget(310f, 130f, 1680f, 180f, 2620f, 210f, 0.42f, 0.46f, 5200f, 1500f)
        PhonemeId.C_ZH -> FormantTarget(320f, 130f, 1880f, 180f, 2520f, 200f, 0.44f, 0.44f, 2900f, 950f)

        // Unvoiced fricatives
        PhonemeId.C_F -> FormantTarget(420f, 180f, 1320f, 250f, 2480f, 250f, 0.0f, 0.38f, 3400f, 1600f)
        PhonemeId.C_S -> FormantTarget(380f, 180f, 1720f, 220f, 2650f, 240f, 0.0f, 0.58f, 5600f, 1500f)
        PhonemeId.C_SH -> FormantTarget(380f, 170f, 1940f, 220f, 2560f, 230f, 0.0f, 0.54f, 2850f, 950f)
        PhonemeId.C_KH -> FormantTarget(480f, 180f, 1220f, 220f, 2350f, 260f, 0.06f, 0.48f, 1750f, 800f)
        PhonemeId.C_H -> FormantTarget(560f, 220f, 1540f, 260f, 2500f, 280f, 0.08f, 0.34f, 1600f, 1000f)

        // Plosives
        PhonemeId.C_B -> FormantTarget(250f, 150f, 920f, 200f, 2250f, 240f, 0.38f, 0.22f, 900f, 600f, isPlosive = true)
        PhonemeId.C_D -> FormantTarget(265f, 140f, 1680f, 200f, 2620f, 240f, 0.36f, 0.28f, 3400f, 1300f, isPlosive = true)
        PhonemeId.C_G -> FormantTarget(275f, 140f, 1960f, 220f, 2380f, 230f, 0.36f, 0.26f, 1900f, 800f, isPlosive = true)
        PhonemeId.C_Q -> FormantTarget(390f, 160f, 1020f, 200f, 2260f, 240f, 0.34f, 0.34f, 1300f, 700f, isPlosive = true)

        PhonemeId.C_P -> FormantTarget(300f, 180f, 980f, 220f, 2250f, 250f, 0.0f, 0.34f, 1100f, 800f, isPlosive = true)
        PhonemeId.C_T -> FormantTarget(320f, 180f, 1720f, 220f, 2650f, 250f, 0.0f, 0.42f, 3900f, 1400f, isPlosive = true)
        PhonemeId.C_K -> FormantTarget(330f, 180f, 2050f, 220f, 2380f, 250f, 0.0f, 0.38f, 2100f, 900f, isPlosive = true)
        PhonemeId.C_GLOTTAL -> FormantTarget(420f, 140f, 1400f, 200f, 2450f, 240f, 0.05f, 0.05f, 1400f, 600f, isPlosive = true)

        // Affricates
        PhonemeId.C_CH -> FormantTarget(350f, 170f, 1960f, 210f, 2580f, 230f, 0.0f, 0.56f, 3150f, 1050f, isAffricate = true)
        PhonemeId.C_J -> FormantTarget(310f, 140f, 1900f, 200f, 2540f, 220f, 0.42f, 0.44f, 3050f, 1000f, isAffricate = true)

        // Pauses
        PhonemeId.PAUSE_WORD, PhonemeId.PAUSE_SHORT, PhonemeId.PAUSE_LONG ->
            FormantTarget(480f, 150f, 1480f, 200f, 2500f, 240f, 0f, 0f, 1800f, 600f)
    }

    /**
     * Synthesizes a phoneme token stream in ultra-low-latency chunks, invoking [onChunk]
     * as soon as each phoneme frame is ready so AudioTrack playback starts within milliseconds.
     */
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
        val f1Res = Resonator()
        val f2Res = Resonator()
        val f3Res = Resonator()
        val f4Res = Resonator()
        val nasalRes = Resonator()
        val noiseRes = Resonator()

        val rng = Random(42)
        var glottalPhase = 0.0
        var prevSample = 0f
        var dcPrevIn = 0f
        var dcPrevOut = 0f

        val voice = config.voice
        val effectiveRate = (config.speed * voice.speakingRateBias).coerceIn(0.55f, 2.0f)
        val baseF0 = (voice.baseF0Hz * config.pitchMultiplier).coerceIn(75f, 340f)
        val fScale = voice.formantScale
        val brightness = voice.brightness
        val breathiness = voice.breathiness
        val intonationDepth = config.intonationDepth.coerceIn(0f, 1.8f)

        f4Res.configure(3450f * fScale, 260f, sr)
        nasalRes.configure(255f, 95f, sr)

        var prevTarget = targetFor(PhonemeId.V_A)
        val controlStep = 32 // Update biquad coefficients every 32 samples (~1.4ms) for low CPU + smooth coarticulation

        for (tokenIndex in tokens.indices) {
            if (isCancelled()) break

            val token = tokens[tokenIndex]
            val id = token.id
            val isPause = id == PhonemeId.PAUSE_WORD || id == PhonemeId.PAUSE_SHORT || id == PhonemeId.PAUSE_LONG

            val durationMs = when {
                id == PhonemeId.PAUSE_WORD -> id.baseDurationMs * config.pauseScale / effectiveRate
                id == PhonemeId.PAUSE_SHORT -> id.baseDurationMs * config.pauseScale / effectiveRate
                id == PhonemeId.PAUSE_LONG -> id.baseDurationMs * config.pauseScale / effectiveRate
                else -> (id.baseDurationMs * token.durationScale) / effectiveRate
            }

            val numSamples = ((durationMs / 1000f) * sr).toInt().coerceAtLeast(32)
            val chunk = ShortArray(numSamples)

            if (isPause) {
                // Softly ring out previous energy for pop-free silence transitions
                for (i in 0 until numSamples) {
                    val decay = if (i < 64) 1f - i / 64f else 0f
                    val s = prevSample * decay * 0.5f
                    chunk[i] = (s * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                }
                prevSample = 0f
                if (firstChunkNs == 0L) firstChunkNs = System.nanoTime()
                totalSamples += numSamples
                onChunk(SynthesisChunk(chunk, token.wordIndex, tokenIndex, 0f))
                continue
            }

            val cur = targetFor(id)
            val nextTarget = tokens.getOrNull(tokenIndex + 1)?.let {
                if (it.id == PhonemeId.PAUSE_WORD || it.id == PhonemeId.PAUSE_SHORT || it.id == PhonemeId.PAUSE_LONG) {
                    cur
                } else {
                    targetFor(it.id)
                }
            } ?: cur

            // Calculate pitch contour (Persian declination + stress + question rise!)
            val pos = token.relativePos.coerceIn(0f, 1f)
            val stressBoost = token.stress * 0.14f * intonationDepth
            val contourMod = when (token.contour) {
                SentenceContour.STATEMENT -> (0.10f - 0.22f * pos) * intonationDepth
                SentenceContour.QUESTION -> {
                    if (pos < 0.72f) (0.06f - 0.08f * pos) * intonationDepth
                    else ((pos - 0.72f) / 0.28f) * 0.34f * intonationDepth
                }
                SentenceContour.EXCLAMATION -> (0.16f - 0.14f * pos) * intonationDepth
            }
            val startF0 = baseF0 * (1f + contourMod + stressBoost).coerceIn(0.68f, 1.55f)
            val endF0 = if (token.contour == SentenceContour.QUESTION && pos > 0.75f) {
                startF0 * 1.12f
            } else {
                startF0 * (1f - 0.03f * intonationDepth)
            }

            var sumSq = 0.0
            val transitionIn = (numSamples * 0.22f).coerceAtLeast(1f)
            val transitionOut = (numSamples * 0.18f).coerceAtLeast(1f)

            for (i in 0 until numSamples) {
                val t = i.toFloat() / numSamples.toFloat()

                // Smooth coarticulation interpolation for formants
                if (i % controlStep == 0) {
                    val baseF1 = lerp(cur.f1, cur.endF1, t)
                    val baseF2 = lerp(cur.f2, cur.endF2, t)
                    val baseF3 = lerp(cur.f3, cur.endF3, t)

                    val inBlend = if (i < transitionIn) smoothstep(i / transitionIn) else 1f
                    val outBlend = if (i > numSamples - transitionOut) {
                        smoothstep((i - (numSamples - transitionOut)) / transitionOut) * 0.35f
                    } else 0f

                    var f1 = lerp(prevTarget.f1, baseF1, inBlend)
                    var f2 = lerp(prevTarget.f2, baseF2, inBlend)
                    var f3 = lerp(prevTarget.f3, baseF3, inBlend)

                    if (outBlend > 0f) {
                        f1 = lerp(f1, nextTarget.f1, outBlend)
                        f2 = lerp(f2, nextTarget.f2, outBlend)
                        f3 = lerp(f3, nextTarget.f3, outBlend)
                    }

                    f1Res.configure(f1 * fScale, cur.b1, sr)
                    f2Res.configure(f2 * fScale, cur.b2, sr)
                    f3Res.configure(f3 * fScale, cur.b3, sr)
                    noiseRes.configure(cur.noiseFreq * (0.92f + 0.08f * fScale), cur.noiseBw, sr)
                }

                // Dynamic amplitude envelope per phoneme manner of articulation
                val env = computeEnvelope(t, cur)

                // Glottal pitch excitation with subtle human micro-jitter
                val curF0 = lerp(startF0, endF0, t) * (1f + (rng.nextFloat() - 0.5f) * 0.008f)
                glottalPhase += curF0 / sr
                if (glottalPhase >= 1.0) glottalPhase -= 1.0
                val glottal = rosenbergPulse(glottalPhase.toFloat())

                // White noise source for fricatives, bursts, and natural breathiness
                val noise = (rng.nextFloat() * 2f - 1f)

                val voicedIn = (glottal + noise * breathiness) * cur.voicedGain * env
                val noiseLevel = computeNoiseLevel(t, cur)
                val unvoicedIn = noise * cur.noiseGain * noiseLevel

                // Cascade formant vocal tract filtering
                val y1 = f1Res.process(voicedIn)
                val y2 = f2Res.process(y1 * 0.85f + voicedIn * 0.25f)
                val y3 = f3Res.process(y2 * 0.72f + voicedIn * 0.14f)
                val y4 = f4Res.process(y3 * 0.50f)

                var vocalSample = if (cur.isNasal) {
                    nasalRes.process(voicedIn) * 0.72f + y1 * 0.42f + y2 * 0.22f
                } else {
                    y1 * 0.62f + y2 * 0.50f * brightness + y3 * 0.30f * brightness + y4 * 0.16f * brightness
                }

                // Parallel shaped frication/burst path
                val fricSample = if (cur.noiseGain > 0f) {
                    noiseRes.process(unvoicedIn) * 0.85f
                } else {
                    0f
                }

                var raw = (vocalSample + fricSample) * 1.15f

                // DC blocker to keep waveform cleanly centered
                val dcOut = raw - dcPrevIn + 0.995f * dcPrevOut
                dcPrevIn = raw
                dcPrevOut = dcOut
                raw = dcOut

                // Warm analog-style soft saturation limiting (prevents harsh clipping)
                val limited = tanh((raw * 0.95f).toDouble()).toFloat() * 0.86f

                // Tiny edge smoothing against inter-phoneme clicks
                val edge = when {
                    i < 16 -> i / 16f
                    i > numSamples - 16 -> (numSamples - i) / 16f
                    else -> 1f
                }
                val finalSample = limited * edge
                prevSample = finalSample

                chunk[i] = (finalSample * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                sumSq += (finalSample * finalSample).toDouble()
            }

            prevTarget = cur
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

    /**
     * Synthesizes full PCM buffer synchronously (for WAV export or fast benchmarking).
     */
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

    /**
     * Classic Rosenberg glottal pulse model: smoother, warmer vocal fold excitation
     * than a raw sawtooth wave.
     */
    private fun rosenbergPulse(phase: Float): Float {
        val openQuotient = 0.62f
        val skew = 0.72f
        val peak = openQuotient * skew
        return when {
            phase < peak -> {
                val u = phase / peak
                0.5f * (1f - cos(PI.toFloat() * u))
            }
            phase < openQuotient -> {
                val u = (phase - peak) / (openQuotient - peak)
                cos(0.5f * PI.toFloat() * u)
            }
            else -> 0f
        } - 0.31f
    }

    private fun computeEnvelope(t: Float, target: FormantTarget): Float = when {
        target.isPlosive -> when {
            t < 0.38f -> if (target.voicedGain > 0f) 0.16f else 0.02f // Stop closure / voice bar
            t < 0.56f -> smoothstep((t - 0.38f) / 0.18f) * 0.92f       // Burst release
            else -> 0.92f * (1f - 0.15f * t)
        }
        target.isAffricate -> when {
            t < 0.25f -> if (target.voicedGain > 0f) 0.14f else 0.02f
            t < 0.40f -> smoothstep((t - 0.25f) / 0.15f)
            else -> 1f - 0.22f * ((t - 0.40f) / 0.60f)
        }
        target.isTap -> {
            // Quick Persian alveolar flap modulation
            val dip = if (t in 0.32f..0.62f) 0.35f + 0.65f * abs((t - 0.47f) / 0.15f) else 1f
            smoothstep((t / 0.18f).coerceAtMost(1f)) * dip * smoothstep(((1f - t) / 0.18f).coerceAtMost(1f))
        }
        else -> {
            val attack = (t / 0.16f).coerceIn(0f, 1f)
            val release = ((1f - t) / 0.18f).coerceIn(0f, 1f)
            smoothstep(attack) * smoothstep(release)
        }
    }

    private fun computeNoiseLevel(t: Float, target: FormantTarget): Float = when {
        target.isPlosive -> when {
            t < 0.38f -> 0.0f
            t < 0.54f -> 1.0f // Crisp plosive burst transient
            else -> 0.45f * (1f - (t - 0.54f) / 0.46f).coerceAtLeast(0f) // Aspiration tail
        }
        target.isAffricate -> when {
            t < 0.26f -> 0.0f
            t < 0.42f -> 0.95f
            else -> 0.85f * (1f - (t - 0.42f) / 0.58f * 0.35f)
        }
        else -> {
            val a = (t / 0.15f).coerceIn(0f, 1f)
            val r = ((1f - t) / 0.15f).coerceIn(0f, 1f)
            smoothstep(a) * smoothstep(r)
        }
    }

    private fun smoothstep(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}
