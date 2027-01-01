package com.example.engine.neural

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Lightweight broadcast vocal mastering DSP chain applied locally to raw neural VITS output.
 *
 * Removes the subtle thin/metallic feel of INT8 vocoder output while preserving natural clarity:
 * 1. DC / sub-bass high-pass (55 Hz)
 * 2. Warmth low-shelf boost (185 Hz, +2.0 dB) for fuller human chest tone
 * 3. Gentle anti-robotic peaking dip (3200 Hz, -1.8 dB) to tame vocoder harshness
 * 4. Presence/air high-shelf polish (6400 Hz, +1.2 dB) for crisp Persian consonants
 * 5. Soft-knee loudness leveling + transparent tanh ceiling
 * 6. Cosine micro-fades on segment boundaries to eliminate clicks/pops between sentences
 */
object VoiceMasteringProcessor {

    private class Biquad {
        private var b0 = 1f
        private var b1 = 0f
        private var b2 = 0f
        private var a1 = 0f
        private var a2 = 0f
        private var z1 = 0f
        private var z2 = 0f

        fun setHighPass(freqHz: Float, sampleRate: Int, q: Float = 0.707f) {
            val w0 = (2.0 * PI * freqHz / sampleRate).toFloat()
            val cosW = cos(w0)
            val alpha = sin(w0) / (2f * q)
            val norm = 1f / (1f + alpha)
            b0 = ((1f + cosW) * 0.5f) * norm
            b1 = -(1f + cosW) * norm
            b2 = ((1f + cosW) * 0.5f) * norm
            a1 = (-2f * cosW) * norm
            a2 = (1f - alpha) * norm
        }

        fun setLowShelf(freqHz: Float, gainDb: Float, sampleRate: Int, slope: Float = 0.85f) {
            val a = 10.0.pow((gainDb / 40.0)).toFloat()
            val w0 = (2.0 * PI * freqHz / sampleRate).toFloat()
            val cosW = cos(w0)
            val sinW = sin(w0)
            val alpha = sinW / 2f * sqrt(((a + 1f / a) * (1f / slope - 1f) + 2f).coerceAtLeast(0.01f))
            val twoSqrtAAlpha = 2f * sqrt(a) * alpha
            val a0 = (a + 1f) + (a - 1f) * cosW + twoSqrtAAlpha
            val norm = 1f / a0
            b0 = a * ((a + 1f) - (a - 1f) * cosW + twoSqrtAAlpha) * norm
            b1 = 2f * a * ((a - 1f) - (a + 1f) * cosW) * norm
            b2 = a * ((a + 1f) - (a - 1f) * cosW - twoSqrtAAlpha) * norm
            a1 = -2f * ((a - 1f) + (a + 1f) * cosW) * norm
            a2 = ((a + 1f) + (a - 1f) * cosW - twoSqrtAAlpha) * norm
        }

        fun setHighShelf(freqHz: Float, gainDb: Float, sampleRate: Int, slope: Float = 0.85f) {
            val a = 10.0.pow((gainDb / 40.0)).toFloat()
            val w0 = (2.0 * PI * freqHz / sampleRate).toFloat()
            val cosW = cos(w0)
            val sinW = sin(w0)
            val alpha = sinW / 2f * sqrt(((a + 1f / a) * (1f / slope - 1f) + 2f).coerceAtLeast(0.01f))
            val twoSqrtAAlpha = 2f * sqrt(a) * alpha
            val a0 = (a + 1f) - (a - 1f) * cosW + twoSqrtAAlpha
            val norm = 1f / a0
            b0 = a * ((a + 1f) + (a - 1f) * cosW + twoSqrtAAlpha) * norm
            b1 = -2f * a * ((a - 1f) + (a + 1f) * cosW) * norm
            b2 = a * ((a + 1f) + (a - 1f) * cosW - twoSqrtAAlpha) * norm
            a1 = 2f * ((a - 1f) - (a + 1f) * cosW) * norm
            a2 = ((a + 1f) - (a - 1f) * cosW - twoSqrtAAlpha) * norm
        }

        fun setPeaking(freqHz: Float, gainDb: Float, q: Float, sampleRate: Int) {
            val a = 10.0.pow((gainDb / 40.0)).toFloat()
            val w0 = (2.0 * PI * freqHz / sampleRate).toFloat()
            val cosW = cos(w0)
            val alpha = sin(w0) / (2f * q)
            val a0 = 1f + alpha / a
            val norm = 1f / a0
            b0 = (1f + alpha * a) * norm
            b1 = (-2f * cosW) * norm
            b2 = (1f - alpha * a) * norm
            a1 = (-2f * cosW) * norm
            a2 = (1f - alpha / a) * norm
        }

        fun process(x: Float): Float {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }
    }

    /**
     * Masters a neural speech segment in-place and returns the mastered array.
     */
    fun master(input: FloatArray, sampleRate: Int): FloatArray {
        if (input.size < 32 || sampleRate <= 0) return input

        val out = FloatArray(input.size)
        val hp = Biquad().apply { setHighPass(55f, sampleRate) }
        val warmth = Biquad().apply { setLowShelf(185f, 2.0f, sampleRate) }
        val deHarsh = Biquad().apply { setPeaking(3200f, -1.8f, 1.6f, sampleRate) }
        val air = Biquad().apply { setHighShelf(6400f, 1.2f, sampleRate) }

        var activeSumSq = 0.0
        var activeCount = 0
        for (i in input.indices) {
            val s = air.process(deHarsh.process(warmth.process(hp.process(input[i]))))
            out[i] = s
            val absS = if (s < 0f) -s else s
            if (absS > 0.015f) {
                activeSumSq += (s * s).toDouble()
                activeCount++
            }
        }

        // Transparent loudness leveling using active speech RMS (ignoring leading/trailing silence)
        val targetRms = 0.19f
        val gain = if (activeCount > sampleRate / 40) {
            val rms = sqrt(activeSumSq / activeCount).toFloat().coerceAtLeast(0.02f)
            (targetRms / rms).coerceIn(0.70f, 1.80f)
        } else {
            1.0f
        }

        // Micro cosine fades prevent boundary clicks/pops between streamed sentences
        val fadeInLen = (sampleRate * 0.006f).toInt().coerceIn(8, out.size / 4)
        val fadeOutLen = (sampleRate * 0.014f).toInt().coerceIn(16, out.size / 4)

        for (i in out.indices) {
            var v = out[i] * gain
            // Soft ceiling limiter (transparent below ~0.75, smoothly rounds peaks below 0.94)
            v = (0.94 * tanh((v / 0.94).toDouble())).toFloat()

            if (i < fadeInLen) {
                val env = 0.5f * (1f - cos(PI.toFloat() * i / fadeInLen))
                v *= env
            } else if (i >= out.size - fadeOutLen) {
                val remain = (out.size - 1 - i).coerceAtLeast(0)
                val env = 0.5f * (1f - cos(PI.toFloat() * remain / fadeOutLen))
                v *= env
            }
            out[i] = v
        }
        return out
    }
}
