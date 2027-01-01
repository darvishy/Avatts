package com.example.engine.dsp

/**
 * Real neural Persian (fa-IR) Piper VITS INT8 voice models bundled locally for offline synthesis.
 * Each profile points to a distinct trained ONNX acoustic model sharing one lean espeak-ng-data directory.
 */
data class VoiceProfile(
    val id: String,
    val nameEn: String,
    val nameFa: String,
    val description: String,
    val modelDir: String,
    val onnxFileName: String,
    val sampleRate: Int = 22050,
    val noiseScale: Float = 0.667f,
    val noiseScaleW: Float = 0.8f,
    val speakingRateBias: Float = 1.0f,
    val modelSizeMb: Float = 17.7f
)

object PersianVoices {
    val AMIR = VoiceProfile(
        id = "amir",
        nameEn = "Amir",
        nameFa = "امیر",
        description = "Clear natural Persian narrator · Neural INT8",
        modelDir = "amir",
        onnxFileName = "fa_IR-amir-medium.onnx",
        sampleRate = 22050,
        noiseScale = 0.72f,
        noiseScaleW = 0.85f,
        speakingRateBias = 0.96f,
        modelSizeMb = 17.7f
    )

    val GYRO = VoiceProfile(
        id = "gyro",
        nameEn = "Gyro",
        nameFa = "جایرو",
        description = "Distinct warm Persian male voice · Neural INT8",
        modelDir = "gyro",
        onnxFileName = "fa_IR-gyro-medium.onnx",
        sampleRate = 22050,
        noiseScale = 0.70f,
        noiseScaleW = 0.84f,
        speakingRateBias = 0.97f,
        modelSizeMb = 17.5f
    )

    val GANJI_ADABI = VoiceProfile(
        id = "ganji_adabi",
        nameEn = "Ganji Literary",
        nameFa = "گنجی ادبی",
        description = "Formal & literary Persian voice · Neural INT8",
        modelDir = "ganji_adabi",
        onnxFileName = "fa_IR-ganji_adabi-medium.onnx",
        sampleRate = 22050,
        noiseScale = 0.74f,
        noiseScaleW = 0.86f,
        speakingRateBias = 0.94f,
        modelSizeMb = 17.7f
    )

    val GANJI = VoiceProfile(
        id = "ganji",
        nameEn = "Ganji",
        nameFa = "گنجی",
        description = "Smooth conversational Persian · Neural INT8",
        modelDir = "ganji",
        onnxFileName = "fa_IR-ganji-medium.onnx",
        sampleRate = 22050,
        noiseScale = 0.72f,
        noiseScaleW = 0.85f,
        speakingRateBias = 0.97f,
        modelSizeMb = 17.7f
    )

    val DEFAULT: VoiceProfile = AMIR

    val ALL: List<VoiceProfile> = listOf(AMIR, GYRO, GANJI_ADABI, GANJI)

    fun byId(id: String): VoiceProfile = when (id) {
        AMIR.id, "dara", "avaz" -> AMIR
        GYRO.id, "kaveh" -> GYRO
        GANJI_ADABI.id, "sara" -> GANJI_ADABI
        GANJI.id, "negin" -> GANJI
        else -> ALL.firstOrNull { it.id == id } ?: DEFAULT
    }
}

data class SynthesisConfig(
    val voice: VoiceProfile = PersianVoices.DEFAULT,
    val speed: Float = 1.0f,           // 0.6x .. 1.8x
    val pitchMultiplier: Float = 1.0f, // 0.75x .. 1.35x (via AudioTrack PlaybackParams)
    val intonationDepth: Float = 1.0f, // 0.0 .. 1.6 (maps gently to VITS noiseScale)
    val pauseScale: Float = 1.0f,      // 0.4 .. 1.8 (maps to Sherpa silenceScale)
    val sampleRate: Int = 22050,       // Native model rate (22050 Hz)
    val lowLatencyMode: Boolean = true,
    val naturalEnhancement: Boolean = true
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
