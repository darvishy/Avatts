package com.example.engine.dsp

/**
 * Calibrated acoustic voice presets for the local Persian formant synthesizer.
 */
data class VoiceProfile(
    val id: String,
    val nameEn: String,
    val nameFa: String,
    val description: String,
    val baseF0Hz: Float,          // Fundamental pitch frequency
    val formantScale: Float,      // Vocal tract length scaling (lower = deeper, higher = brighter)
    val breathiness: Float,       // Subtle glottal aspiration noise [0..0.18]
    val brightness: Float,        // High-frequency tilt [0.6..1.3]
    val speakingRateBias: Float   // Relative default tempo
)

object PersianVoices {
    val KAVEH = VoiceProfile(
        id = "kaveh",
        nameEn = "Kaveh",
        nameFa = "کاوه",
        description = "Deep, resonant male voice",
        baseF0Hz = 112f,
        formantScale = 0.94f,
        breathiness = 0.03f,
        brightness = 0.88f,
        speakingRateBias = 0.96f
    )

    val DARA = VoiceProfile(
        id = "dara",
        nameEn = "Dara",
        nameFa = "دارا",
        description = "Warm, balanced narrator",
        baseF0Hz = 128f,
        formantScale = 1.00f,
        breathiness = 0.04f,
        brightness = 1.00f,
        speakingRateBias = 1.00f
    )

    val SARA = VoiceProfile(
        id = "sara",
        nameEn = "Sara",
        nameFa = "سارا",
        description = "Clear, articulate female voice",
        baseF0Hz = 212f,
        formantScale = 1.15f,
        breathiness = 0.055f,
        brightness = 1.12f,
        speakingRateBias = 1.02f
    )

    val NEGIN = VoiceProfile(
        id = "negin",
        nameEn = "Negin",
        nameFa = "نگین",
        description = "Soft, gentle storytelling tone",
        baseF0Hz = 228f,
        formantScale = 1.18f,
        breathiness = 0.085f,
        brightness = 0.98f,
        speakingRateBias = 0.94f
    )

    val AVAZ = VoiceProfile(
        id = "avaz",
        nameEn = "Avaz Studio",
        nameFa = "آواز",
        description = "Crisp low-latency announcer",
        baseF0Hz = 148f,
        formantScale = 1.04f,
        breathiness = 0.025f,
        brightness = 1.18f,
        speakingRateBias = 1.06f
    )

    val ALL: List<VoiceProfile> = listOf(DARA, SARA, KAVEH, NEGIN, AVAZ)

    fun byId(id: String): VoiceProfile = ALL.firstOrNull { it.id == id } ?: DARA
}

data class SynthesisConfig(
    val voice: VoiceProfile = PersianVoices.DARA,
    val speed: Float = 1.0f,           // 0.6x .. 1.8x
    val pitchMultiplier: Float = 1.0f, // 0.75x .. 1.35x
    val intonationDepth: Float = 1.0f, // 0.0 .. 1.6
    val pauseScale: Float = 1.0f,      // 0.4 .. 1.8
    val sampleRate: Int = 22050,       // 16000 / 22050 / 24000
    val lowLatencyMode: Boolean = true
)

data class SynthesisMetrics(
    val ttfaMs: Long = 0L,             // Time To First Audio (ms)
    val totalSynthMs: Long = 0L,       // Total CPU synthesis duration (ms)
    val audioDurationMs: Long = 0L,    // Total audio length (ms)
    val realTimeFactor: Float = 0f,    // totalSynthMs / audioDurationMs (lower is faster)
    val sampleRate: Int = 22050,
    val phonemeCount: Int = 0
)

data class SynthesisChunk(
    val samples: ShortArray,
    val wordIndex: Int,
    val phonemeIndex: Int,
    val rmsEnergy: Float
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SynthesisChunk) return false
        return wordIndex == other.wordIndex &&
            phonemeIndex == other.phonemeIndex &&
            samples.contentEquals(other.samples)
    }

    override fun hashCode(): Int {
        var result = samples.contentHashCode()
        result = 31 * result + wordIndex
        result = 31 * result + phonemeIndex
        return result
    }
}
