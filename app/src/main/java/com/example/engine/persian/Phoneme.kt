package com.example.engine.persian

/**
 * Canonical Persian (Farsi) phoneme inventory using clear ASCII-safe IDs
 * mapped to IPA display symbols and acoustic synthesis classes.
 */
enum class PhonemeId(
    val code: String,
    val ipa: String,
    val isVowel: Boolean = false,
    val isVoiced: Boolean = true,
    val baseDurationMs: Float = 68f
) {
    // 6 Persian monophthongs + 2 diphthongs (preserving Persian short vs long contrast)
    V_A("a", "æ", isVowel = true, baseDurationMs = 74f),        // short front open vowel
    V_E("e", "e", isVowel = true, baseDurationMs = 70f),        // short mid front vowel
    V_O("o", "o", isVowel = true, baseDurationMs = 72f),        // short mid back rounded vowel
    V_AA("a:", "ɒː", isVowel = true, baseDurationMs = 128f),    // long back open vowel (آ / ا)
    V_I("i", "iː", isVowel = true, baseDurationMs = 118f),      // long close front vowel (ای / ی)
    V_U("u", "uː", isVowel = true, baseDurationMs = 120f),      // long close back rounded vowel (او / و)
    V_EY("ey", "ej", isVowel = true, baseDurationMs = 126f),    // diphthong ey
    V_OW("ow", "ow", isVowel = true, baseDurationMs = 128f),    // diphthong ow

    // Plosives
    C_B("b", "b", isVoiced = true, baseDurationMs = 56f),
    C_P("p", "p", isVoiced = false, baseDurationMs = 68f),
    C_T("t", "t", isVoiced = false, baseDurationMs = 66f),
    C_D("d", "d", isVoiced = true, baseDurationMs = 54f),
    C_K("k", "k", isVoiced = false, baseDurationMs = 70f),
    C_G("g", "ɡ", isVoiced = true, baseDurationMs = 58f),
    C_Q("q", "ɢ", isVoiced = true, baseDurationMs = 62f),
    C_GLOTTAL("'", "ʔ", isVoiced = false, baseDurationMs = 34f),

    // Affricates
    C_CH("ch", "tʃ", isVoiced = false, baseDurationMs = 88f),
    C_J("j", "dʒ", isVoiced = true, baseDurationMs = 78f),

    // Fricatives
    C_F("f", "f", isVoiced = false, baseDurationMs = 74f),
    C_V("v", "v", isVoiced = true, baseDurationMs = 56f),
    C_S("s", "s", isVoiced = false, baseDurationMs = 84f),
    C_Z("z", "z", isVoiced = true, baseDurationMs = 64f),
    C_SH("sh", "ʃ", isVoiced = false, baseDurationMs = 86f),
    C_ZH("zh", "ʒ", isVoiced = true, baseDurationMs = 66f),
    C_KH("kh", "x", isVoiced = false, baseDurationMs = 78f),
    C_H("h", "h", isVoiced = false, baseDurationMs = 54f),

    // Nasals
    C_M("m", "m", isVoiced = true, baseDurationMs = 60f),
    C_N("n", "n", isVoiced = true, baseDurationMs = 56f),

    // Liquids & Glides
    C_L("l", "l", isVoiced = true, baseDurationMs = 56f),
    C_R("r", "ɾ", isVoiced = true, baseDurationMs = 48f),
    C_Y("y", "j", isVoiced = true, baseDurationMs = 54f),

    // Silence & prosody pauses (clear inter-word separation)
    PAUSE_WORD("_", "·", isVoiced = false, baseDurationMs = 26f),
    PAUSE_SHORT(",", ",", isVoiced = false, baseDurationMs = 145f),
    PAUSE_LONG(".", ".", isVoiced = false, baseDurationMs = 260f);

    companion object {
        private val byCode = entries.associateBy { it.code.lowercase() }

        fun fromCode(raw: String): PhonemeId? {
            val cleaned = raw.trim().lowercase()
            return when (cleaned) {
                "ā", "aa", "ɒ", "ɒː" -> V_AA
                "æ" -> V_A
                "i:" -> V_I
                "u:" -> V_U
                "ej", "ei" -> V_EY
                "ow", "ou" -> V_OW
                "tʃ", "c" -> C_CH
                "dʒ", "dzh" -> C_J
                "ʃ", "š" -> C_SH
                "ʒ", "ž" -> C_ZH
                "x", "kh" -> C_KH
                "ʁ", "ɢ", "gh" -> C_Q
                "ʔ" -> C_GLOTTAL
                "ɡ" -> C_G
                "ɾ" -> C_R
                "j" -> C_Y
                else -> byCode[cleaned]
            }
        }
    }
}

enum class SentenceContour {
    STATEMENT,
    QUESTION,
    EXCLAMATION
}

data class PhonemeToken(
    val id: PhonemeId,
    val stress: Float = 0f,           // 0f unstressed, 1f primary stress
    val relativePos: Float = 0.5f,    // 0f start of clause, 1f end of clause
    val contour: SentenceContour = SentenceContour.STATEMENT,
    val wordIndex: Int = -1,
    val durationScale: Float = 1f
)

data class G2PResult(
    val originalText: String,
    val normalizedText: String,
    val tokens: List<PhonemeToken>,
    val wordCount: Int,
    val ipaString: String,
    val codeString: String
)
