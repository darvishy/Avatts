package com.example.engine.persian

/**
 * Rule-based + Lexicon-assisted Persian Grapheme-to-Phoneme (G2P) converter.
 * Converts Persian text (with optional diacritics and custom dictionary overrides)
 * into a prosodically annotated PhonemeToken stream ready for low-latency synthesis.
 */
object PersianG2P {

    private val PUNCT_SPLIT = Regex("""([،.؟!]+|\s+)""")

    fun convert(
        rawText: String,
        customLexicon: Map<String, String> = emptyMap()
    ): G2PResult {
        val normalized = PersianTextNormalizer.normalize(rawText, keepDiacritics = true)
        val cleanDisplay = PersianTextNormalizer.stripDiacritics(normalized)

        if (normalized.isBlank()) {
            return G2PResult(
                originalText = rawText,
                normalizedText = "",
                tokens = emptyList(),
                wordCount = 0,
                ipaString = "",
                codeString = ""
            )
        }

        // Split into clauses ending with terminal punctuation (. ! ؟)
        val clauses = splitIntoClauses(normalized)
        val allTokens = mutableListOf<PhonemeToken>()
        var globalWordIndex = 0

        for ((clauseIndex, clause) in clauses.withIndex()) {
            val contour = clause.contour
            val wordsInClause = mutableListOf<List<PhonemeId>>()

            for (segment in clause.segments) {
                when (segment) {
                    is ClauseSegment.Comma -> {
                        if (allTokens.isNotEmpty() || wordsInClause.isNotEmpty()) {
                            // Sentinel encoded as single PAUSE_SHORT
                            wordsInClause.add(listOf(PhonemeId.PAUSE_SHORT))
                        }
                    }
                    is ClauseSegment.Word -> {
                        val phonemes = wordToPhonemes(segment.text, customLexicon)
                        if (phonemes.isNotEmpty()) {
                            wordsInClause.add(phonemes)
                        }
                    }
                }
            }

            // Emit clause tokens with relative position & Persian stress
            val clauseFlat = mutableListOf<PhonemeToken>()
            val totalUnits = wordsInClause.sumOf { it.size }.coerceAtLeast(1)
            var emitted = 0

            for (wordPhones in wordsInClause) {
                if (wordPhones.size == 1 && wordPhones[0] == PhonemeId.PAUSE_SHORT) {
                    clauseFlat.add(
                        PhonemeToken(
                            id = PhonemeId.PAUSE_SHORT,
                            relativePos = emitted.toFloat() / totalUnits,
                            contour = contour,
                            wordIndex = -1
                        )
                    )
                    emitted++
                    continue
                }

                // Determine Persian stress vowel index (final vowel for content words, first for می/نمی)
                val vowelIndices = wordPhones.indices.filter { wordPhones[it].isVowel }
                val stressedIndex = vowelIndices.lastOrNull() ?: -1

                for ((idx, ph) in wordPhones.withIndex()) {
                    val isStressed = idx == stressedIndex && wordPhones.size >= 3
                    clauseFlat.add(
                        PhonemeToken(
                            id = ph,
                            stress = if (isStressed) 1f else 0f,
                            relativePos = emitted.toFloat() / totalUnits,
                            contour = contour,
                            wordIndex = globalWordIndex
                        )
                    )
                    emitted++
                }
                globalWordIndex++

                // Short inter-word gap for crisp intelligibility
                clauseFlat.add(
                    PhonemeToken(
                        id = PhonemeId.PAUSE_WORD,
                        relativePos = emitted.toFloat() / totalUnits,
                        contour = contour,
                        wordIndex = -1
                    )
                )
            }

            // Drop trailing word pause before sentence boundary
            if (clauseFlat.isNotEmpty() && clauseFlat.last().id == PhonemeId.PAUSE_WORD) {
                clauseFlat.removeAt(clauseFlat.lastIndex)
            }
            allTokens.addAll(clauseFlat)

            // Add long pause between sentences or gentle end tail
            if (clauseIndex < clauses.lastIndex && allTokens.isNotEmpty()) {
                allTokens.add(
                    PhonemeToken(
                        id = PhonemeId.PAUSE_LONG,
                        relativePos = 1f,
                        contour = contour,
                        wordIndex = -1
                    )
                )
            }
        }

        val ipa = buildReadableString(allTokens) { it.ipa }
        val codes = buildReadableString(allTokens) { it.code }

        return G2PResult(
            originalText = rawText,
            normalizedText = cleanDisplay,
            tokens = allTokens,
            wordCount = globalWordIndex,
            ipaString = ipa,
            codeString = codes
        )
    }

    private fun buildReadableString(
        tokens: List<PhonemeToken>,
        selector: (PhonemeId) -> String
    ): String {
        val sb = StringBuilder()
        for (tok in tokens) {
            when (tok.id) {
                PhonemeId.PAUSE_WORD -> sb.append(' ')
                PhonemeId.PAUSE_SHORT -> sb.append(" ، ")
                PhonemeId.PAUSE_LONG -> sb.append(" | ")
                else -> sb.append(selector(tok.id))
            }
        }
        return sb.toString().replace(Regex("""\s+"""), " ").trim()
    }

    private sealed interface ClauseSegment {
        data class Word(val text: String) : ClauseSegment
        data object Comma : ClauseSegment
    }

    private data class Clause(
        val segments: List<ClauseSegment>,
        val contour: SentenceContour
    )

    private fun splitIntoClauses(text: String): List<Clause> {
        val clauses = mutableListOf<Clause>()
        val current = mutableListOf<ClauseSegment>()
        val wordBuf = StringBuilder()

        fun flushWord() {
            if (wordBuf.isNotEmpty()) {
                val w = wordBuf.toString().trim()
                if (w.isNotEmpty()) current.add(ClauseSegment.Word(w))
                wordBuf.setLength(0)
            }
        }

        for (ch in text) {
            when (ch) {
                '،' -> {
                    flushWord()
                    current.add(ClauseSegment.Comma)
                }
                '؟' -> {
                    flushWord()
                    if (current.isNotEmpty()) {
                        clauses.add(Clause(current.toList(), SentenceContour.QUESTION))
                        current.clear()
                    }
                }
                '!' -> {
                    flushWord()
                    if (current.isNotEmpty()) {
                        clauses.add(Clause(current.toList(), SentenceContour.EXCLAMATION))
                        current.clear()
                    }
                }
                '.' -> {
                    flushWord()
                    if (current.isNotEmpty()) {
                        clauses.add(Clause(current.toList(), SentenceContour.STATEMENT))
                        current.clear()
                    }
                }
                ' ' -> flushWord()
                else -> wordBuf.append(ch)
            }
        }
        flushWord()
        if (current.isNotEmpty()) {
            clauses.add(Clause(current.toList(), SentenceContour.STATEMENT))
        }
        return clauses
    }

    fun wordToPhonemes(
        rawWord: String,
        customLexicon: Map<String, String> = emptyMap()
    ): List<PhonemeId> {
        val word = rawWord.trim(PersianTextNormalizer.ZWNJ, ' ', '-', '\'')
        if (word.isEmpty()) return emptyList()

        val stripped = PersianTextNormalizer.stripDiacritics(word)

        // 1. Custom user override (highest priority)
        customLexicon[word]?.let { override ->
            val parsed = PersianLexicon.parsePhonemeString(override)
            if (parsed.isNotEmpty()) return parsed
        }
        customLexicon[stripped]?.let { override ->
            val parsed = PersianLexicon.parsePhonemeString(override)
            if (parsed.isNotEmpty()) return parsed
        }

        // 2. Built-in lexicon lookup (both with & without ZWNJ)
        PersianLexicon.lookup(word)?.let { return it }
        PersianLexicon.lookup(stripped)?.let { return it }

        // 3. Compound splitting on ZWNJ (نیم‌فاصله): e.g. کتاب‌ها -> کتاب + ها, می‌روم -> می + روم
        if (word.contains(PersianTextNormalizer.ZWNJ)) {
            val parts = word.split(PersianTextNormalizer.ZWNJ).filter { it.isNotBlank() }
            if (parts.size > 1) {
                val combined = mutableListOf<PhonemeId>()
                for (part in parts) {
                    val cleanPart = PersianTextNormalizer.stripDiacritics(part)
                    val pPhones = when (cleanPart) {
                        "می" -> listOf(PhonemeId.C_M, PhonemeId.V_I)
                        "نمی" -> listOf(PhonemeId.C_N, PhonemeId.V_E, PhonemeId.C_M, PhonemeId.V_I)
                        "ها" -> listOf(PhonemeId.C_H, PhonemeId.V_AA)
                        "های" -> listOf(PhonemeId.C_H, PhonemeId.V_AA, PhonemeId.C_Y, PhonemeId.V_E)
                        "تر" -> listOf(PhonemeId.C_T, PhonemeId.V_A, PhonemeId.C_R)
                        "ترین" -> listOf(PhonemeId.C_T, PhonemeId.V_A, PhonemeId.C_R, PhonemeId.V_I, PhonemeId.C_N)
                        "ای" -> listOf(PhonemeId.V_I)
                        else -> wordToPhonemes(part, customLexicon)
                    }
                    combined.addAll(pPhones)
                }
                if (combined.isNotEmpty()) return combined
            }
        }

        // 4. Rule-based Persian G2P for unknown words + Latin fallback
        val result = ruleBasedPersianG2P(word)
        return result
    }

    private fun ruleBasedPersianG2P(word: String): List<PhonemeId> {
        val chars = word.toCharArray()
        val hasExplicitDiacritics = chars.any {
            it == PersianTextNormalizer.FATHA ||
                it == PersianTextNormalizer.KASRA ||
                it == PersianTextNormalizer.DAMMA ||
                it == PersianTextNormalizer.SUKUN
        }

        val raw = mutableListOf<PhonemeId>()
        var i = 0
        while (i < chars.size) {
            val ch = chars[i]
            val next = chars.getOrNull(i + 1)
            val prev = chars.getOrNull(i - 1)

            // Silent 'و' after 'خ' followed by 'ا' (e.g. خواهر، خواب، خواست)
            if (ch == 'و' && prev == 'خ' && next == 'ا') {
                i++
                continue
            }

            when (ch) {
                'آ' -> raw.add(PhonemeId.V_AA)
                'ا' -> {
                    when {
                        i == 0 && next == 'و' -> {
                            raw.add(PhonemeId.V_U)
                            i++
                        }
                        i == 0 && next == 'ی' -> {
                            raw.add(PhonemeId.V_I)
                            i++
                        }
                        i == 0 -> raw.add(PhonemeId.V_A)
                        else -> raw.add(PhonemeId.V_AA)
                    }
                }
                'ب' -> raw.add(PhonemeId.C_B)
                'پ' -> raw.add(PhonemeId.C_P)
                'ت', 'ط' -> raw.add(PhonemeId.C_T)
                'ث', 'س', 'ص' -> raw.add(PhonemeId.C_S)
                'ج' -> raw.add(PhonemeId.C_J)
                'چ' -> raw.add(PhonemeId.C_CH)
                'ح', 'ه' -> {
                    // Word-final ه in Persian is typically pronounced /e/ (e.g. خانه -> xāne)
                    if (ch == 'ه' && i == chars.lastIndex && chars.size > 2) {
                        if (raw.lastOrNull()?.isVowel == false) {
                            raw.add(PhonemeId.V_E)
                        } else {
                            raw.add(PhonemeId.C_H)
                        }
                    } else {
                        raw.add(PhonemeId.C_H)
                    }
                }
                'خ' -> raw.add(PhonemeId.C_KH)
                'د' -> raw.add(PhonemeId.C_D)
                'ذ', 'ز', 'ض', 'ظ' -> raw.add(PhonemeId.C_Z)
                'ر' -> raw.add(PhonemeId.C_R)
                'ژ' -> raw.add(PhonemeId.C_ZH)
                'ش' -> raw.add(PhonemeId.C_SH)
                'ع', 'ء', 'ئ' -> {
                    if (i > 0 && i < chars.lastIndex) raw.add(PhonemeId.C_GLOTTAL)
                }
                'غ', 'ق' -> raw.add(PhonemeId.C_Q)
                'ف' -> raw.add(PhonemeId.C_F)
                'ک' -> raw.add(PhonemeId.C_K)
                'گ' -> raw.add(PhonemeId.C_G)
                'ل' -> raw.add(PhonemeId.C_L)
                'م' -> raw.add(PhonemeId.C_M)
                'ن' -> raw.add(PhonemeId.C_N)
                'و' -> {
                    when {
                        i == 0 -> raw.add(PhonemeId.C_V)
                        raw.lastOrNull()?.isVowel == true -> raw.add(PhonemeId.C_V)
                        else -> raw.add(PhonemeId.V_U)
                    }
                }
                'ی' -> {
                    when {
                        i == 0 -> raw.add(PhonemeId.C_Y)
                        raw.lastOrNull()?.isVowel == true -> raw.add(PhonemeId.C_Y)
                        else -> raw.add(PhonemeId.V_I)
                    }
                }
                // Explicit Persian diacritics
                PersianTextNormalizer.FATHA -> raw.add(PhonemeId.V_A)
                PersianTextNormalizer.KASRA -> raw.add(PhonemeId.V_E)
                PersianTextNormalizer.DAMMA -> raw.add(PhonemeId.V_O)
                PersianTextNormalizer.FATHATAN -> {
                    raw.add(PhonemeId.V_A)
                    raw.add(PhonemeId.C_N)
                }
                PersianTextNormalizer.SHADDA -> {
                    // Geminate previous consonant
                    raw.lastOrNull()?.takeIf { !it.isVowel }?.let { raw.add(it) }
                }
                // Basic Latin letter fallback (for acronyms or loanwords mixed into Persian text)
                in 'a'..'z', in 'A'..'Z' -> raw.addAll(latinLetterToPhonemes(ch.lowercaseChar()))
                else -> Unit
            }
            i++
        }

        if (raw.isEmpty()) return emptyList()
        return if (hasExplicitDiacritics) raw else insertShortVowels(raw)
    }

    /**
     * Inserts natural Persian short vowels (/a/, /e/, /o/) to break illegal
     * unvocalized consonant clusters according to Persian syllable structure CV(C)(C).
     */
    private fun insertShortVowels(input: List<PhonemeId>): List<PhonemeId> {
        val out = mutableListOf<PhonemeId>()
        var consonantRun = 0
        var hasVowelInWord = input.any { it.isVowel }

        for (i in input.indices) {
            val ph = input[i]
            val next = input.getOrNull(i + 1)

            if (ph.isVowel) {
                out.add(ph)
                consonantRun = 0
                hasVowelInWord = true
            } else {
                consonantRun++
                out.add(ph)

                // Word-initial CC -> break with /a/ or /e/
                if (i == 0 && next != null && !next.isVowel) {
                    val epenthetic = when (ph) {
                        PhonemeId.C_M, PhonemeId.C_B, PhonemeId.C_N, PhonemeId.C_D -> PhonemeId.V_E
                        PhonemeId.C_KH, PhonemeId.C_G, PhonemeId.C_K, PhonemeId.C_Q -> PhonemeId.V_O
                        else -> PhonemeId.V_A
                    }
                    out.add(epenthetic)
                    consonantRun = 0
                    hasVowelInWord = true
                } else if (consonantRun >= 2 && next != null && !next.isVowel) {
                    // Break CCC consonant cluster inside a word
                    out.add(PhonemeId.V_A)
                    consonantRun = 0
                    hasVowelInWord = true
                }
            }
        }

        // Single/double consonant word with zero vowels -> insert /a/ after first consonant
        if (!hasVowelInWord && out.size >= 2) {
            out.add(1, PhonemeId.V_A)
        } else if (!hasVowelInWord && out.size == 1) {
            out.add(PhonemeId.V_A)
        }

        return out
    }

    private fun latinLetterToPhonemes(ch: Char): List<PhonemeId> = when (ch) {
        'a' -> listOf(PhonemeId.V_A)
        'b' -> listOf(PhonemeId.C_B)
        'c' -> listOf(PhonemeId.C_K)
        'd' -> listOf(PhonemeId.C_D)
        'e' -> listOf(PhonemeId.V_E)
        'f' -> listOf(PhonemeId.C_F)
        'g' -> listOf(PhonemeId.C_G)
        'h' -> listOf(PhonemeId.C_H)
        'i' -> listOf(PhonemeId.V_I)
        'j' -> listOf(PhonemeId.C_J)
        'k' -> listOf(PhonemeId.C_K)
        'l' -> listOf(PhonemeId.C_L)
        'm' -> listOf(PhonemeId.C_M)
        'n' -> listOf(PhonemeId.C_N)
        'o' -> listOf(PhonemeId.V_O)
        'p' -> listOf(PhonemeId.C_P)
        'q' -> listOf(PhonemeId.C_Q)
        'r' -> listOf(PhonemeId.C_R)
        's' -> listOf(PhonemeId.C_S)
        't' -> listOf(PhonemeId.C_T)
        'u' -> listOf(PhonemeId.V_U)
        'v' -> listOf(PhonemeId.C_V)
        'w' -> listOf(PhonemeId.C_V)
        'x' -> listOf(PhonemeId.C_K, PhonemeId.C_S)
        'y' -> listOf(PhonemeId.C_Y)
        'z' -> listOf(PhonemeId.C_Z)
        else -> emptyList()
    }
}
