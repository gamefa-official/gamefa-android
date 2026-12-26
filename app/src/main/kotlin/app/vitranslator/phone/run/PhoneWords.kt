package app.vitranslator.phone.run

/**
 * F246 (owner 2026-12-26: "the phone's own simple translation ... complete, with the best quality"): what goes to the phone's own
 * translators and what comes back, made as good as such a small translator can: the game's spoken, curse-filled and sometimes
 * misread English said plainly first (measured on 101 lines the players' phones had read: "Lunatic motherfucker!" came back as
 * "dead grandmother"), and no answer shown that is no Persian, has a word the owner does not want, or is the model talking about
 * the line instead of translating it. Pure text: PhoneWordsTest.
 */
object PhoneWords {
    private fun r(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    /** the OCR's usual slips: l and I for one another, an apostrophe lost */
    private val READ = listOf(
        Regex("\\bl(?=['’](?:m|ll|ve|d)\\b)") to "I", Regex("\\bI['’]I[Il]\\b") to "I'll", Regex("(?<=[A-Za-z])['’]I[Il]\\b") to "'ll", Regex("\\bl\\b") to "I",
        Regex("\\bl(?=[tnsf]\\b|t['’]s)") to "I", r("\\bfu(?:e+c?|ce|a)k") to "fuck", r("\\bfuc[hli]?(?!\\w)") to "fuck",
    )

    /** as people say it -> as a translator knows it */
    private val SPOKEN = listOf(
        r("\\bc['’]?mon\\b") to "come on", r("\\bgonna\\b") to "going to", r("(?<=['’](?:ve|s|d) )gotta\\b") to "got to", r("\\bgotta\\b") to "have to", r("\\bwanna\\b") to "want to",
        r("\\bgimme\\b") to "give me", r("\\blemme\\b") to "let me", r("\\bkinda\\b") to "kind of", r("\\bsorta\\b") to "sort of", r("\\boutta\\b") to "out of",
        r("\\bdunno\\b") to "do not know", r("(?<!\\w)['’](?:cause|cuz|cos)\\b|\\bcuz\\b|\\bcoz\\b") to "because", r("(?<!\\w)['’]em\\b") to "them", r("(?<!\\w)['’]bout\\b") to "about",
        r("\\b(?:I['’]?mma|imma)\\b") to "I am going to", r("\\by['’]?all\\b") to "you all", r("\\b(?:ya|yo)\\b(?=\\s+\\w)") to "you", r("\\byo\\b") to "hey", r("\\bnah\\b") to "no", r("\\b(?:yep|yup)\\b") to "yes",
        r("\\b(I)\\s+ain['’]t\\b") to "I am not", r("\\bain['’]t\\b") to "is not", r("\\b(\\w{2,})in['’](?!\\w)") to "$1ing", r("\\bwhatcha\\b") to "what are you", r("\\bgotcha\\b") to "I understand",
    )

    /** the curses, mild (gtr's en_clean): the small translators put them in Persian word for word, or left them as they were */
    private val MILD = listOf(
        r("\\bwhat\\s+the\\s+(?:fuck|shit|hell)\\b") to "what", r("\\b(who|where|why|how)\\s+the\\s+(?:fuck|hell)\\b") to "$1", r("\\bshut\\s+the\\s+(?:fuck|hell)\\s+up\\b") to "shut up", r("\\bthe\\s+(?:fuck|hell)\\s+(?=up|out|off|away|down)") to "",
        r("\\bfuck(?:ing|in['’]?)?\\s+off\\b") to "get lost", r("\\bfuck\\s+(?:you|u)\\b") to "damn you", r("\\bfuck\\s+(him|her|them|that|this|it)\\b") to "forget $1", r("\\bholy\\s+(?:shit|fuck)\\b") to "oh my god",
        r("\\bmother\\s*-?\\s*f\\w*s\\b") to "bastards", r("\\bmother\\s*-?\\s*f\\w*") to "bastard", r("\\bf+u+c*k+(?:ing|in['’]?|en)(?!\\w)\\s*") to "", r("\\bf+u+c*k+(?:er|a)s\\b") to "bastards", r("\\bf+u+c*k+(?:er|a)\\b") to "bastard",
        r("\\bf+u+c*k+ed\\s+up\\b") to "ruined", r("\\bf+u+c*k+ed\\b") to "ruined", r("\\bf+u+c*k+s?\\b") to "damn it", r("\\bbull\\s*-?\\s*shit\\b") to "nonsense", r("\\bshitty\\b") to "bad",
        r("\\b(?:this|that|the|some|my|your)\\s+shit\\b") to "this thing", r("\\bshit\\b") to "damn it", r("\\bgod\\s*-?\\s*dam+n?\\s*-?\\s*it\\b|\\bdam+n\\s*-?\\s*it\\b") to "damn it", r("\\bgod\\s*-?\\s*dam+n?\\s*") to "damn ",
        r("\\bson\\s+of\\s+a\\s+b\\w*") to "bastard", r("\\bbitch(?:ing|in['’])(?!\\w)") to "complaining", r("\\bbitches\\b") to "bastards", r("\\bbitch\\b") to "bastard", r("\\bdumb\\s*-?\\s*ass\\b|\\bjack\\s*-?\\s*ass\\b") to "idiot",
        r("\\bbad\\s*-?\\s*ass\\b") to "tough", r("\\bass\\s*-?\\s*holes\\b") to "bastards", r("\\bass\\s*-?\\s*hole\\b") to "bastard", r("\\b(?:my|your|his|her)\\s+(?:white\\s+|black\\s+|dumb\\s+)?ass\\b") to "myself", r("\\bass(?:es)?\\b") to "body",
        r("\\b(?:dick(?:head)?|prick|cunt|twat|cock(?:sucker)?|wanker)\\b") to "bastard", r("\\b(?:pussy|pussies)\\b") to "coward", r("\\b(?:whore|slut|hoe|hooker)s?\\b") to "bad woman", r("\\bnigg(?:a|er|ah)s\\b") to "guys", r("\\bnigg(?:a|er|ah)\\b") to "guy",
        r("\\bfag(?:got)?s?\\b|\\bretard(?:ed|s)?\\b") to "idiot", r("\\bpiss(?:ed)?\\s+off\\b|\\bpissed\\b") to "angry", r("\\bsexy\\b") to "attractive", r("\\b(?:boobs?|tits?|titties)\\b") to "chest", r("\\bcrap\\b") to "nonsense",
    )

    /** The line in plain English, for the small translator. */
    fun plain(en: String): String {
        var s = en.replace('’', '\'').replace(Regex("\\s+"), " ").trim()
        for ((a, b) in READ) s = a.replace(s, b)
        // (written all in capitals, every word is a name to it)
        val letters = s.filter { it.isLetter() }
        if (letters.length >= 6 && s.contains(' ') && letters.count { it.isUpperCase() } > letters.length * 0.75) s = s.lowercase().replaceFirstChar { it.uppercase() }
        for ((a, b) in SPOKEN + MILD) s = a.replace(s) { m ->
            val t = if (m.groupValues.size > 1) b.replace("$1", m.groupValues[1]) else b
            if (m.value.first().isUpperCase()) t.replaceFirstChar { it.uppercase() } else t
        }
        return s.replace(Regex("\\s+"), " ").replace(Regex("\\s+([.,!?])"), "$1").trim()
    }

    /** Its sentences: the small translator does one well and loses its way in a few ("One pair. Go to the penthouse"). */
    fun sentences(s: String): List<String> = s.split(Regex("(?<=[.!?…])\\s+(?=[\"'(\\[A-Z0-9])")).map { it.trim() }.filter { it.isNotEmpty() }
        .fold(ArrayList<String>()) { out, x ->
            // (a scrap goes with the one before: "Mr." is no sentence)
            if (out.isNotEmpty() && Regex("\\b(?:Mr|Mrs|Ms|Dr|St|No|vs)\\.$").containsMatchIn(out.last())) out[out.size - 1] = out.last() + " " + x else out.add(x)
            out
        }

    private const val L = "(?<![\\u0621-\\u064A\\u0671-\\u06D3\\u200c])"
    private const val E = "(?![\\u0621-\\u064A\\u0671-\\u06D3])"

    /** (the owner 2026-12-25: none of the ugly or sexual words; «لعنتی», «حرومزاده», «پدرسگ» may stay) */
    private val SOFT = listOf(
        "فاک" to "لعنتی", "گه" to "لعنتی", "گوه" to "لعنتی", "مادر ?جنده" to "حرومزاده", "جنده" to "حرومزاده", "فاحشه" to "عوضی", "هرزه" to "عوضی", "کون" to "پشت", "الاغ لعنتی" to "لعنتی",
        "سکسی" to "جذاب", "کیر" to "لعنتی", "خدا (?:آن|ان) را لعنت(?: کند)?" to "لعنتی", "لعنت به آن" to "لعنتی", "نیگا" to "رفیق", "کاکاسیاه" to "رفیق",
    ).map { (a, b) -> Regex(L + a + E) to b }
    private val BAN = Regex("$L(?:جنده|کون|کونی|کیر|کیری|کص|کس[\\u200c ]?کش|گایید\\S*|گاییدن|ساک زدن|مقعد\\S*|سکس\\S*|پورن\\S*|جق|تجاوز جنسی|آلت\\S*|واژن|پستان\\S*|پستون\\S*|شهوت\\S*|حشری|فاحشه|روسپی|جنسی|فاک|دیک|بیضه\\S*|خایه\\S*)$E")

    private fun persian(c: Char) = c in '\u0600'..'\u06FF' || c in '\uFB50'..'\uFDFF' || c in '\uFE70'..'\uFEFF'

    /** Persian letters, half-spaces and marks as gamefa's lines have them. */
    fun tidy(fa: String): String {
        var s = fa.replace('ي', 'ی').replace('ى', 'ی').replace('ك', 'ک').replace(Regex("[\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069]"), "")
        s = s.replace(Regex("(?<=[\\u0600-\\u06FF\\u200c»)\\s])\\?"), "؟").replace(Regex("(?<=[\\u0600-\\u06FF])\\s*,"), "،").replace(Regex("(?<=[\\u0600-\\u06FF])\\s*;"), "؛")
        s = s.replace(Regex("$L(ن?می) (?=[\\u0621-\\u06D3])"), "$1\u200c").replace(Regex("(?<=[\\u0621-\\u06D3]) (ها|های|هایی|هایم|هایت|هایش)$E"), "\u200c$1")
        return s.replace(Regex("\\s+"), " ").replace(Regex("\\s+([.!؟،؛:])"), "$1").trim()
    }

    /** The game's people and places left in English letters: as gamefa writes them. */
    fun names(fa: String, of: (String) -> String?): String =
        Regex("[A-Za-z][A-Za-z'’\\-]*").replace(fa) { m -> of(m.value) ?: m.value }

    /** What a translator gave for [en], fit to be shown, or null (the game's own English stays). */
    fun shown(en: String, raw: String, names: (String) -> String? = { null }): String? {
        var s = tidy(raw.trim().trim('"', '“', '”', '«', '»').trim())
        for ((a, b) in SOFT) s = a.replace(s, b)
        s = names(s, names)
        val fa = s.count { persian(it) && it.isLetter() }
        val latin = s.count { it in 'A'..'Z' || it in 'a'..'z' }
        val strange = s.count { it.isLetter() && !persian(it) && it !in 'A'..'Z' && it !in 'a'..'z' && it.code > 0x24F }
        return when {
            fa < 2 || latin > fa || strange > 0 -> null
            BAN.containsMatchIn(s) -> null
            // (made up: far longer than what was said)
            s.length > 40 + en.length * 5 / 2 -> null
            // (the same word over and over: a small model going round in circles)
            Regex("(\\S{2,})(?:\\s+\\1){3,}").containsMatchIn(s) -> null
            else -> s
        }
    }

    /** The larger model's answer: only the translation, never its thoughts about it. */
    fun answer(en: String, raw: String, names: (String) -> String? = { null }): String? {
        val lines = raw.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty() || lines.size > 1 + en.lines().size) return null
        val s = lines.joinToString(" ")
        if ("**" in s || "`" in s || s.startsWith("(") && !en.trim().startsWith("(")) return null
        if (Regex("ترجمه|زیرنویس|انگلیسی|Translation").containsMatchIn(s) && !Regex("translat|subtitle|English", RegexOption.IGNORE_CASE).containsMatchIn(en)) return null
        return shown(en, s, names)
    }
}
