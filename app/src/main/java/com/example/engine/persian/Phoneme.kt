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
    val baseDurationMs: Float = 75f
) {
    // 6 Persian monophthongs + 2 diphthongs
    V_A("a", "æ", isVowel = true, baseDurationMs = 82f),        // short front open vowel (a as in سلام/salām first syl)
    V_E("e", "e", isVowel = true, baseDurationMs = 76f),        // short mid front vowel
    V_O("o", "o", isVowel = true, baseDurationMs = 80f),        // short mid back rounded vowel
    V_AA("a:", "ɒː", isVowel = true, baseDurationMs = 128f),    // long back open vowel (آ / ا)
    V_I("i", "iː", isVowel = true, baseDurationMs = 114f),      // long close front vowel (ای / ی)
    V_U("u", "uː", isVowel = true, baseDurationMs = 116f),      // long close back rounded vowel (او / و)
    V_EY("ey", "ej", isVowel = true, baseDurationMs = 126f),    // diphthong ey (مثلاً خیلی)
    V_OW("ow", "ow", isVowel = true, baseDurationMs = 130f),    // diphthong ow (مثلاً نوروز)

    // Plosives
    C_B("b", "b", isVoiced = true, baseDurationMs = 66f),
    C_P("p", "p", isVoiced = false, baseDurationMs = 78f),
    C_T("t", "t", isVoiced = false, baseDurationMs = 76f),
    C_D("d", "d", isVoiced = true, baseDurationMs = 62f),
    C_K("k", "k", isVoiced = false, baseDurationMs = 80f),
    C_G("g", "ɡ", isVoiced = true, baseDurationMs = 66f),
    C_Q("q", "ɢ", isVoiced = true, baseDurationMs = 74f),       // ق / غ uvular stop/fricative
    C_GLOTTAL("'", "ʔ", isVoiced = false, baseDurationMs = 42f),

    // Affricates
    C_CH("ch", "tʃ", isVoiced = false, baseDurationMs = 104f),
    C_J("j", "dʒ", isVoiced = true, baseDurationMs = 92f),

    // Fricatives
    C_F("f", "f", isVoiced = false, baseDurationMs = 88f),
    C_V("v", "v", isVoiced = true, baseDurationMs = 68f),
    C_S("s", "s", isVoiced = false, baseDurationMs = 96f),
    C_Z("z", "z", isVoiced = true, baseDurationMs = 74f),
    C_SH("sh", "ʃ", isVoiced = false, baseDurationMs = 98f),
    C_ZH("zh", "ʒ", isVoiced = true, baseDurationMs = 78f),
    C_KH("kh", "x", isVoiced = false, baseDurationMs = 92f),
    C_H("h", "h", isVoiced = false, baseDurationMs = 66f),

    // Nasals
    C_M("m", "m", isVoiced = true, baseDurationMs = 72f),
    C_N("n", "n", isVoiced = true, baseDurationMs = 66f),

    // Liquids & Glides
    C_L("l", "l", isVoiced = true, baseDurationMs = 66f),
    C_R("r", "ɾ", isVoiced = true, baseDurationMs = 58f),
    C_Y("y", "j", isVoiced = true, baseDurationMs = 62f),

    // Silence & prosody pauses
    PAUSE_WORD("_", "·", isVoiced = false, baseDurationMs = 48f),
    PAUSE_SHORT(",", ",", isVoiced = false, baseDurationMs = 185f),
    PAUSE_LONG(".", ".", isVoiced = false, baseDurationMs = 340f);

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
                "dʒ" -> C_J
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
