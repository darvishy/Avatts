package com.example.engine.persian

/**
 * Pure Kotlin Persian text normalizer:
 * - Unifies Arabic/Persian letter variants (ي/ك/ة/أ/إ -> ی/ک/ه/ا)
 * - Normalizes digits (Persian ۰-۹, Arabic-Indic ٠-٩, Western 0-9) into spoken Persian words
 * - Expands common Persian abbreviations & mathematical symbols
 * - Preserves diacritics (harakat) optionally for exact G2P lookup
 */
object PersianTextNormalizer {

    // Diacritics (Unicode combining marks in Arabic/Persian block)
    const val FATHA = '\u064E'   // َ -> a
    const val KASRA = '\u0650'   // ِ -> e
    const val DAMMA = '\u064F'   // ُ -> o
    const val SHADDA = '\u0651'  // ّ -> gemination
    const val SUKUN = '\u0652'   // ْ -> silent vowel
    const val FATHATAN = '\u064B' // ً -> an
    const val KASRATAN = '\u064D' // ٍ -> en
    const val DAMMATAN = '\u064C' // ٌ -> on
    const val ZWNJ = '\u200C'    // نیم‌فاصله

    private val ONES = arrayOf(
        "", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه"
    )
    private val TEENS = arrayOf(
        "ده", "یازده", "دوازده", "سیزده", "چهارده", "پانزده",
        "شانزده", "هفده", "هجده", "نوزده"
    )
    private val TENS = arrayOf(
        "", "", "بیست", "سی", "چهل", "پنجاه", "شصت", "هفتاد", "هشتاد", "نود"
    )
    private val HUNDREDS = arrayOf(
        "", "صد", "دویست", "سیصد", "چهارصد", "پانصد",
        "ششصد", "هفتصد", "هشتصد", "نهصد"
    )

    private val ABBREVIATIONS = listOf(
        "ق.ظ" to "قبل از ظهر",
        "ب.ظ" to "بعد از ظهر",
        "ه.ش" to "هجری شمسی",
        "ه.ق" to "هجری قمری",
        "م." to "میلادی",
        "د." to "دکتر",
        "ص." to "صفحه",
        "ش." to "شماره",
        "تومان" to "تومان",
        "ریال" to "ریال"
    )

    private val NUMBER_REGEX = Regex("""(-?\d+)(?:\.(\d+))?""")
    private val TIME_REGEX = Regex("""\b(\d{1,2}):(\d{2})\b""")

    fun normalize(
        input: String,
        keepDiacritics: Boolean = false,
        naturalSpeech: Boolean = false
    ): String {
        if (input.isBlank()) return ""

        // Convert Persian/Arabic digits first when expanding HH:MM naturally
        val preProcessed = if (naturalSpeech) {
            val digitUnified = buildString(input.length) {
                for (ch in input) {
                    when (ch) {
                        in '۰'..'۹' -> append('0' + (ch - '۰'))
                        in '٠'..'٩' -> append('0' + (ch - '٠'))
                        else -> append(ch)
                    }
                }
            }
            TIME_REGEX.replace(digitUnified) { m ->
                val h = m.groupValues[1].toIntOrNull()
                val min = m.groupValues[2].toIntOrNull()
                if (h != null && min != null && h in 0..23 && min in 0..59) {
                    val hWord = convertNumberToPersian(h.toLong())
                    if (min == 0) {
                        " $hWord "
                    } else {
                        " $hWord و ${convertNumberToPersian(min.toLong())} دقیقه "
                    }
                } else {
                    m.value
                }
            }
        } else {
            input
        }

        val sb = StringBuilder(preProcessed.length + 16)
        for (ch in preProcessed) {
            when (ch) {
                // Unify Arabic Yeh forms to Persian Yeh
                'ي', 'ى', 'ۍ', 'ې' -> sb.append('ی')
                // Unify Arabic Kaf forms to Persian Kaf
                'ك', 'ڪ' -> sb.append('ک')
                // Ta marbuta -> Heh
                'ة', 'ۀ' -> sb.append('ه')
                // Hamza carriers
                'ؤ' -> sb.append('و')
                'أ', 'إ', 'ٱ' -> sb.append('ا')
                // Tatweel (kashida) removal
                'ـ' -> Unit
                // Persian/Arabic digits -> Western ASCII digits for unified number conversion
                in '۰'..'۹' -> sb.append(('0' + (ch - '۰')))
                in '٠'..'٩' -> sb.append(('0' + (ch - '٠')))
                // Persian punctuation unification
                '،' -> sb.append("، ")
                '؛' -> sb.append("، ")
                '؟' -> sb.append("؟ ")
                '?' -> sb.append("؟ ")
                '!' -> sb.append("! ")
                '«', '»', '"', '“', '”' -> sb.append(' ')
                '—', '–' -> sb.append("، ")
                '٪', '%' -> sb.append(" درصد ")
                '+' -> sb.append(" به علاوه ")
                '=' -> sb.append(" مساوی ")
                '×' -> sb.append(" ضربدر ")
                '÷' -> sb.append(" تقسیم بر ")
                '°' -> sb.append(" درجه ")
                '&' -> sb.append(" و ")
                ':' -> sb.append("، ")
                '\u200D', '\u200E', '\u200F', '\uFEFF' -> Unit
                '\u00A0', '\t', '\n', '\r' -> sb.append(' ')
                FATHA, KASRA, DAMMA, SHADDA, SUKUN, FATHATAN, KASRATAN, DAMMATAN -> {
                    if (keepDiacritics) sb.append(ch)
                }
                else -> sb.append(ch)
            }
        }

        var text = sb.toString()

        // Expand abbreviations
        for ((abbr, expansion) in ABBREVIATIONS) {
            if (text.contains(abbr)) {
                text = text.replace(abbr, expansion)
            }
        }

        // Convert numbers (including decimals and negatives) to spoken Persian words
        text = NUMBER_REGEX.replace(text) { match ->
            val intPartRaw = match.groupValues[1]
            val fracPartRaw = match.groupValues[2]
            val intWords = if (intPartRaw.startsWith("-")) {
                "منفی " + convertIntegerString(intPartRaw.substring(1))
            } else {
                convertIntegerString(intPartRaw)
            }
            if (fracPartRaw.isNotEmpty()) {
                val fracWords = fracPartRaw.map { c -> ONES.getOrElse(c - '0') { "صفر" }.ifEmpty { "صفر" } }
                    .joinToString(" ")
                " $intWords ممیز $fracWords "
            } else {
                " $intWords "
            }
        }

        // Normalize whitespace around punctuation
        return text
            .replace(Regex("""\s+([،.؟!])"""), "$1")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun stripDiacritics(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                FATHA, KASRA, DAMMA, SHADDA, SUKUN, FATHATAN, KASRATAN, DAMMATAN -> Unit
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun convertNumberToPersian(number: Long): String {
        if (number == 0L) return "صفر"
        if (number < 0L) return "منفی " + convertNumberToPersian(-number)

        val scales = arrayOf("", "هزار", "میلیون", "میلیارد", "تریلیون")
        val parts = mutableListOf<String>()
        var remaining = number
        var scaleIdx = 0

        while (remaining > 0 && scaleIdx < scales.size) {
            val chunk = (remaining % 1000L).toInt()
            if (chunk > 0) {
                val chunkText = convertUnderThousand(chunk)
                val scale = scales[scaleIdx]
                val combined = when {
                    scale.isEmpty() -> chunkText
                    chunk == 1 && scale == "هزار" -> "هزار"
                    else -> "$chunkText $scale"
                }
                parts.add(0, combined)
            }
            remaining /= 1000L
            scaleIdx++
        }

        return parts.joinToString(" و ")
    }

    private fun convertIntegerString(digits: String): String {
        val cleaned = digits.trimStart('0')
        if (cleaned.isEmpty()) return "صفر"
        val parsed = cleaned.toLongOrNull()
        return if (parsed != null) {
            convertNumberToPersian(parsed)
        } else {
            // Very long digit string (e.g. phone number): read digit by digit
            digits.map { d ->
                val idx = d - '0'
                if (idx == 0) "صفر" else ONES.getOrElse(idx) { "" }
            }.joinToString(" ")
        }
    }

    private fun convertUnderThousand(num: Int): String {
        val parts = mutableListOf<String>()
        val h = num / 100
        val rem = num % 100
        if (h > 0) parts.add(HUNDREDS[h])
        if (rem >= 20) {
            parts.add(TENS[rem / 10])
            if (rem % 10 > 0) parts.add(ONES[rem % 10])
        } else if (rem >= 10) {
            parts.add(TEENS[rem - 10])
        } else if (rem > 0) {
            parts.add(ONES[rem])
        }
        return parts.joinToString(" و ")
    }
}
