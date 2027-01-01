package com.example.engine.persian

/**
 * Offline Persian linguistic preprocessor engineered for Piper VITS + espeak-ng neural TTS.
 *
 * Addresses the #1 causes of robotic or mispronounced Persian neural speech:
 * 1. Preserves user-supplied Persian harakat (َ ِ ُ ّ ْ) instead of stripping them.
 * 2. Applies curated disambiguation/vocalization for commonly misread Persian & tech loanwords.
 * 3. Detects contextual Ezāfe (کسره اضافه) links between Persian noun phrases (e.g., صدایِ فارسیِ آفلاین).
 * 4. Applies user custom lexicon overrides (Persian script or Latin phoneme approximations).
 * 5. Adds natural prosodic breathing commas in long uninterrupted clauses and segments sentences
 *    with natural inter-sentence pause timings.
 */
object PersianNeuralPreprocessor {

    data class SpeechSegment(
        val text: String,
        val pauseAfterMs: Int
    )

    private const val KASRA = PersianTextNormalizer.KASRA
    private const val FATHA = PersianTextNormalizer.FATHA
    private const val DAMMA = PersianTextNormalizer.DAMMA
    private const val SHADDA = PersianTextNormalizer.SHADDA
    private const val SUKUN = PersianTextNormalizer.SUKUN

    private val DIACRITICS = setOf(
        FATHA, KASRA, DAMMA, SHADDA, SUKUN,
        PersianTextNormalizer.FATHATAN,
        PersianTextNormalizer.KASRATAN,
        PersianTextNormalizer.DAMMATAN
    )

    /**
     * Words where espeak-ng's default fa_dict commonly drops or misguesses short vowels or shadda.
     * Kept conservative so words espeak-ng already reads natively stay clean and natural.
     */
    private val VOCALIZED_FIXES: Map<String, String> = mapOf(
        "موتور" to "موتُر",
        "مدل" to "مُدِل",
        "محتوا" to "مُحتَوا",
        "کیفیت" to "کِیفِیَّت",
        "دقت" to "دِقَّت",
        "پروژه" to "پُروژه",
        "تنظیمات" to "تَنظیمات",
        "اپلیکیشن" to "اَپلیکِیشِن",
        "الگوریتم" to "اَلگوریتم",
        "پردازش" to "پَردازِش",
        "تلفظ" to "تَلَفُّظ",
        "محیط" to "مُحیط",
        "معماری" to "مِعماری",
        "فناوری" to "فَنّاوَری",
        "مصنوعی" to "مَصنوعی",
        "برنامه" to "بَرنامه",
        "نسخه" to "نُسخه",
        "کیبورد" to "کیبُرد",
        "میکروفون" to "میکروفُن",
        "گفتار" to "گُفتار",
        "سرعت" to "سُرعَت",
        "تأخیر" to "تَأخیر",
        "تاخیر" to "تَأخیر",
        "حافظه" to "حافِظه",
        "آپدیت" to "آپدِیت",
        "دانلود" to "دانلُد",
        "ویدیو" to "ویدیو",
        "صفحه" to "صَفحه",
        "خودرو" to "خُدرو",
        "سفر" to "سَفَر",
        "سلامت" to "سَلامَت",
        "موفقیت" to "مُوَفَّقِیَّت",
        "اطلاعات" to "اِطِّلاعات",
        "ارتباط" to "اِرتِباط",
        "مدیریت" to "مُدیریَّت",
        "تجربه" to "تَجرُبه",
        "کاربر" to "کاربَر",
        "مناسب" to "مُناسِب",
        "سریع" to "سَریع",
        "راحت" to "راحَت",
        "دقیقه" to "دَقیقه",
        "ثانیه" to "ثانیه",
        "شماره" to "شُماره",
        "درجه" to "دَرَجه",
        "تخفیف" to "تَخفیف",
        "دمای" to "دَمای",
        "هوای" to "هَوای",
        "صدای" to "صِدای",
        "صدا" to "صِدا",
        "متشکرم" to "مُتِشَکِّرَم",
        "سپاسگزارم" to "سِپاسگُزارَم",
        "ممنون" to "مَمنون",
        "ببخشید" to "بِبَخشید",
        "چطوره" to "چِطوره",
        "چطوری" to "چِطوری",
        "حالتون" to "حالِتون",
        "اعضای" to "اَعضای",
        "یکدیگرند" to "یِکدیگَرَند",
        "آفرینش" to "آفَرینِش",
        "گوهرند" to "گُوهَرَند",
        "ممیز" to "مُمَیِّز",
        "درصد" to "دَرصَد",
        "منفی" to "مَنفی",
        "کلمه" to "کَلِمه",
        "جمله" to "جُمله",
        "مشخصات" to "مُشَخَّصات",
        "متفاوت" to "مُتَفاوِت",
        "طبیعی" to "طَبیعی",
        "روان" to "رَوان",
        "دستیار" to "دَستیار",
        "تغییرات" to "تَغییرات",
        "آماده" to "آماده",
        "بنی" to "بَنی",
        "کتاب" to "کِتاب",
        "زبان" to "زَبان",
        "فرهنگ" to "فَرهَنگ",
        "لغت" to "لُغَت",
        "آدرس" to "آدرِس",
        "ایمیل" to "ایمِیل",
        "لینک" to "لینک",
        "کنترل" to "کُنترُل",
        "سیستم" to "سیستِم",
        "استاندارد" to "اِستاندارد"
    )

    /**
     * Common head nouns & relational words that reliably take Persian Ezāfe (ِ)
     * when followed by a modifier noun, adjective, or pronoun.
     */
    private val EZAFE_HEAD_WORDS: Set<String> = setOf(
        "صدا", "صدای", "دمای", "هوای", "بهای", "فضای", "محتوای", "اجرای", "اعضای",
        "بنی", "روی", "زیر", "کنار", "بین", "داخل", "خارج", "مقابل", "نزدیک", "پشت",
        "بالای", "پایین", "وسط", "هنگام", "زمان", "مکان", "سال", "ماه", "روز", "شب",
        "صبح", "عصر", "ساعت", "شماره", "نسخه", "حالت", "کیفیت", "سرعت", "میزان",
        "مقدار", "تعداد", "اندازه", "رنگ", "طعم", "بوی", "نوع", "مدل", "زبان", "موتور",
        "سیستم", "برنامه", "تنظیمات", "اطلاعات", "مشخصات", "پردازش", "تولید", "تبدیل",
        "پخش", "توقف", "کتاب", "اتاق", "نام", "شهر", "کشور", "دنیای", "زندگی",
        "قلب", "چشم", "دست", "پای", "متن", "فایل", "پوشه", "حساب", "رمز", "کلید",
        "دکمه", "تصویر", "صوت", "آهنگ", "موسیقی", "شعر", "داستان", "تاریخ", "آغاز",
        "پایان", "ابتدای", "انتهای", "فناوری", "هوش", "گفتار", "دقت", "تلفظ", "محیط",
        "تأخیر", "تاخیر", "تجربه", "فرهنگ", "آوای", "گوش", "سخن", "پیام",
        "فصل", "درس", "سطح", "دوره", "نقشه", "مسیر", "قانون", "هدف", "نتیجه"
    )

    /**
     * Words that mark the END of a noun phrase and must NOT receive a trailing ezāfe.
     */
    private val EZAFE_BLOCK_PREV: Set<String> = setOf(
        "و", "در", "به", "از", "با", "بی", "تا", "یا", "که", "را", "هم", "نه", "اما",
        "ولی", "اگر", "چون", "زیرا", "پس", "نیز", "فقط", "حتی", "این", "آن", "یک",
        "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه", "ده", "است", "هست",
        "نیست", "بود", "شد", "بودم", "بودی", "بودند", "شدم", "شدی", "شدند", "دارد",
        "دارم", "داری", "داریم", "دارید", "دارند", "می", "نمی", "بسیار", "خیلی",
        "کمی", "بیشتر", "کمتر", "هنوز", "الان", "اکنون", "همیشه", "هرگز", "دوباره",
        "سلام", "درود", "لطفا", "ببخشید", "ممنون", "مرسی", "سپاس", "خداحافظ", "بله",
        "خوب", "عالی", "بنی", "آیا", "چرا", "چطور", "کجا", "کی", "چه"
    ).minus("بنی")

    /**
     * Words that start a verb phrase, conjunction, or clause boundary — a word
     * immediately BEFORE any of these should NOT take an ezāfe kasra.
     */
    private val EZAFE_BLOCK_NEXT: Set<String> = setOf(
        "و", "در", "به", "از", "با", "تا", "یا", "که", "را", "هم", "اما", "ولی",
        "اگر", "چون", "زیرا", "پس", "نیز", "فقط", "حتی", "است", "هست", "نیست",
        "هستم", "هستی", "هستیم", "هستید", "هستند", "بود", "بودم", "بودی", "بودیم",
        "بودید", "بودند", "شد", "شدم", "شدی", "شدیم", "شدید", "شدند", "دارد", "دارم",
        "داری", "داریم", "دارید", "دارند", "کرد", "کردم", "کردی", "کردیم", "کردید",
        "کردند", "گفت", "آمد", "آمدید", "رفت", "داد", "شدن", "بودن", "داشتن", "کردن",
        "باشید", "باشم", "باشد", "باشند", "کنید", "کنم", "کند", "کنند", "شوید", "شود",
        "آماده", "خوش", "چطوره", "چطوری", "نیست", "بسیار", "خیلی", "ممیز", "درصد",
        "درجه", "دقیقه", "ثانیه"
    )

    private val CLAUSE_CONNECTORS: Set<String> = setOf(
        "اما", "ولی", "چون", "زیرا", "بنابراین", "همچنین", "اگرچه"
    )

    private val TOKEN_REGEX = Regex("""([\u0600-\u06FF\u200C]+|[A-Za-z0-9]+|[،؛؟!.,;?\n]+|\S+)""")

    /**
     * Full natural-speech preparation pipeline for neural Persian TTS.
     * When [enableProsodyEnhancement] is false, performs clean text normalization only.
     */
    fun prepare(
        rawText: String,
        customLexicon: Map<String, String> = emptyMap(),
        enableProsodyEnhancement: Boolean = true
    ): String {
        val normalized = PersianTextNormalizer.normalize(
            input = rawText,
            keepDiacritics = true,
            naturalSpeech = true
        )
        if (normalized.isBlank()) return ""

        val working = if (enableProsodyEnhancement) {
            applyPersianProsodyAndPronunciation(normalized, customLexicon)
        } else {
            normalized
        }

        // Convert Persian punctuation marks to ASCII equivalents so espeak-ng reliably applies
        // clause pauses and rising/falling question intonation contours.
        return working
            .replace('،', ',')
            .replace('؛', ';')
            .replace('؟', '?')
            .replace(Regex("""\s+([,.;!?])"""), "$1")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    /**
     * Splits prepared text into speech segments with pure silent pause durations.
     * Strips pause punctuation (., ،, ,, ;, ؛, …, :) from segment text so espeak-ng/Piper
     * never reads periods or commas aloud — instead emitting clean silent pauses.
     */
    fun splitIntoSegments(text: String): List<SpeechSegment> {
        if (text.isBlank()) return emptyList()
        val segments = mutableListOf<SpeechSegment>()
        val sb = StringBuilder()

        fun flushBuffer(pauseMs: Int) {
            val cleaned = sb.toString()
                .replace(Regex("""[.,،؛;…:\n]+"""), " ")
                .replace(Regex("""\s+([!?؟])"""), "$1")
                .replace(Regex("""\s+"""), " ")
                .trim()
            sb.setLength(0)
            if (cleaned.isNotEmpty() && cleaned.any { it.isLetterOrDigit() }) {
                segments.add(SpeechSegment(cleaned, pauseMs))
            } else if (segments.isNotEmpty() && pauseMs > segments.last().pauseAfterMs) {
                // Consecutive punctuation (e.g. "،." or "..."): extend previous pause instead of speaking
                val last = segments.removeAt(segments.lastIndex)
                segments.add(last.copy(pauseAfterMs = pauseMs))
            }
        }

        for (i in text.indices) {
            val ch = text[i]
            when (ch) {
                '.', '…', '\n' -> flushBuffer(240)
                ',', '،', ';', '؛', ':' -> flushBuffer(130)
                '!' -> {
                    sb.append('!')
                    flushBuffer(260)
                }
                '?', '؟' -> {
                    sb.append('?')
                    flushBuffer(300)
                }
                else -> {
                    sb.append(ch)
                    if (sb.length >= 175 && ch == ' ') {
                        flushBuffer(95)
                    }
                }
            }
        }
        flushBuffer(0)

        // Zero trailing pause after final segment
        return if (segments.isEmpty()) {
            emptyList()
        } else {
            segments.mapIndexed { idx, seg ->
                if (idx == segments.lastIndex) seg.copy(pauseAfterMs = 0) else seg
            }
        }
    }

    private fun applyPersianProsodyAndPronunciation(
        text: String,
        customLexicon: Map<String, String>
    ): String {
        val rawTokens = TOKEN_REGEX.findAll(text).map { it.value }.toMutableList()
        if (rawTokens.isEmpty()) return text

        // 1. Insert gentle breathing commas before discourse connectors inside long clauses
        var wordsSinceBreak = 0
        val withBreaths = mutableListOf<String>()
        for (tok in rawTokens) {
            if (isPunctuation(tok)) {
                wordsSinceBreak = 0
                withBreaths.add(tok)
                continue
            }
            val bare = PersianTextNormalizer.stripDiacritics(tok)
            if (wordsSinceBreak >= 6 && bare in CLAUSE_CONNECTORS) {
                if (withBreaths.isNotEmpty() && !isPunctuation(withBreaths.last())) {
                    withBreaths.add("،")
                }
                wordsSinceBreak = 0
            }
            withBreaths.add(tok)
            wordsSinceBreak++
        }

        // 2. Apply custom user lexicon overrides + vocalization fixes + contextual Ezāfe
        val result = ArrayList<String>(withBreaths.size)
        for (i in withBreaths.indices) {
            val tok = withBreaths[i]
            if (isPunctuation(tok) || !containsPersianLetters(tok)) {
                result.add(tok)
                continue
            }

            val hasUserDiacritics = tok.any { it in DIACRITICS }
            val bare = PersianTextNormalizer.stripDiacritics(tok)

            // Priority 1: User custom lexicon override
            val override = customLexicon[bare]
            var processed = if (!override.isNullOrBlank()) {
                if (containsPersianLetters(override)) {
                    override.trim()
                } else {
                    latinPhonemesToVocalizedPersian(override.trim())
                }
            } else if (!hasUserDiacritics) {
                // Priority 2: Curated vowel/shadda disambiguation
                VOCALIZED_FIXES[bare] ?: tok
            } else {
                tok
            }

            // Priority 3: Contextual Ezāfe (کسره اضافه) between noun phrase head and modifier
            val alreadyHasTrailingVowel = processed.lastOrNull() in DIACRITICS
            if (!alreadyHasTrailingVowel && i + 1 < withBreaths.size) {
                val nextTok = withBreaths[i + 1]
                if (!isPunctuation(nextTok) && containsPersianLetters(nextTok)) {
                    val nextBare = PersianTextNormalizer.stripDiacritics(nextTok)
                    if (shouldInsertEzafe(bare, nextBare)) {
                        processed = appendEzafe(processed, bare)
                    }
                }
            }

            result.add(processed)
        }

        return result.joinToString(" ")
    }

    private fun shouldInsertEzafe(bareWord: String, nextBareWord: String): Boolean {
        if (bareWord.length < 2) return false
        if (bareWord in EZAFE_BLOCK_PREV) return false
        if (nextBareWord in EZAFE_BLOCK_NEXT) return false
        // Avoid ezāfe before present/negative verbs starting with می‌ / نمی‌
        if (nextBareWord.startsWith("می‌") || nextBareWord.startsWith("نمی‌")) return false
        // Avoid ezāfe on words ending in verbal suffixes
        if (bareWord.endsWith("ند") || bareWord.endsWith("ید") || bareWord.endsWith("یم")) return false

        // Explicit ezāfe-marked words ending in های / ای / وی (e.g., صدایِ, کتاب‌هایِ, دمایِ)
        if ((bareWord.endsWith("ای") || bareWord.endsWith("های") || bareWord.endsWith("وی")) &&
            bareWord != "ولی" && bareWord != "برای" && bareWord != "کمی"
        ) {
            return true
        }
        return bareWord in EZAFE_HEAD_WORDS
    }

    private fun appendEzafe(vocalized: String, bare: String): String {
        val lastChar = bare.lastOrNull() ?: return vocalized
        // Handle pronounced-Heh words (e.g., ماهِ رمضان) vs silent-Heh (e.g., برنامه‌یِ)
        if (lastChar == 'ه' && bare in PRONOUNCED_HEH_WORDS) {
            return "$vocalized$KASRA"
        }
        return when (lastChar) {
            'ا' -> "${vocalized}ی$KASRA"
            'ه' -> "${vocalized}‌ی$KASRA"
            else -> "$vocalized$KASRA"
        }
    }

    private val PRONOUNCED_HEH_WORDS = setOf("ماه", "راه", "شاه", "نگاه", "گناه", "کوتاه", "سیاه", "تباه")

    /**
     * Converts user-entered space-separated Latin phoneme codes (e.g. "o v e z")
     * into vocalized Persian orthography so espeak-ng can apply the override inside neural TTS.
     */
    private fun latinPhonemesToVocalizedPersian(codes: String): String {
        val tokens = codes.split(Regex("""\s+""")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return codes
        val sb = StringBuilder()
        var needCarrier = true
        for (t in tokens) {
            when (t.lowercase()) {
                "a:" -> {
                    sb.append(if (needCarrier) "آ" else "ا")
                    needCarrier = false
                }
                "a" -> {
                    if (needCarrier) sb.append('ا')
                    sb.append(FATHA)
                    needCarrier = false
                }
                "e" -> {
                    if (needCarrier) sb.append('ا')
                    sb.append(KASRA)
                    needCarrier = false
                }
                "o" -> {
                    if (needCarrier) sb.append('ا')
                    sb.append(DAMMA)
                    needCarrier = false
                }
                "i" -> {
                    sb.append(if (needCarrier) "ای" else "ی")
                    needCarrier = false
                }
                "u" -> {
                    sb.append(if (needCarrier) "او" else "و")
                    needCarrier = false
                }
                "ey" -> {
                    sb.append(if (needCarrier) "اِی" else "${KASRA}ی")
                    needCarrier = false
                }
                "ow" -> {
                    sb.append(if (needCarrier) "اُو" else "${DAMMA}و")
                    needCarrier = false
                }
                "b" -> { sb.append('ب'); needCarrier = false }
                "p" -> { sb.append('پ'); needCarrier = false }
                "t" -> { sb.append('ت'); needCarrier = false }
                "s" -> { sb.append('س'); needCarrier = false }
                "j" -> { sb.append('ج'); needCarrier = false }
                "ch" -> { sb.append('چ'); needCarrier = false }
                "h" -> { sb.append('ه'); needCarrier = false }
                "kh" -> { sb.append('خ'); needCarrier = false }
                "d" -> { sb.append('د'); needCarrier = false }
                "z" -> { sb.append('ز'); needCarrier = false }
                "r" -> { sb.append('ر'); needCarrier = false }
                "zh" -> { sb.append('ژ'); needCarrier = false }
                "sh" -> { sb.append('ش'); needCarrier = false }
                "q" -> { sb.append('ق'); needCarrier = false }
                "f" -> { sb.append('ف'); needCarrier = false }
                "k" -> { sb.append('ک'); needCarrier = false }
                "g" -> { sb.append('گ'); needCarrier = false }
                "l" -> { sb.append('ل'); needCarrier = false }
                "m" -> { sb.append('م'); needCarrier = false }
                "n" -> { sb.append('ن'); needCarrier = false }
                "v" -> { sb.append('و'); needCarrier = false }
                "y" -> { sb.append('ی'); needCarrier = false }
                "'" -> { sb.append('ع'); needCarrier = false }
                else -> { sb.append(t); needCarrier = false }
            }
        }
        return sb.toString()
    }

    private fun isPunctuation(tok: String): Boolean {
        return tok.all { it in "،؛؟!.,;?\n-:" }
    }

    private fun containsPersianLetters(tok: String): Boolean {
        return tok.any { it in '\u0621'..'\u064A' || it in '\u067E'..'\u06CC' }
    }
}
