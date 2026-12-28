package app.vitranslator.phone.run

/**
 * Each line of the game is said once (F243, owner 2026-12-25: "the dialogues must not be repeated twice"; support #1655).
 * The game shows a line for seconds and it is read again and again: a letter off, some of its words missed the first time
 * ("Lucia: Okay if I pet", then "... pet 'em"), its speaker's name read late, or the game paused with the line on the screen.
 * The rules are those of the Windows app (its 0.2.23, gamefa-dub.js); here two speakers whose names are read well and differ
 * may say the same words.
 */
class SaidOnce(private val forMs: Long = 30_000L, /** the game's texts: two goals or messages may share most words */ private val texts: Boolean = false) {
    private class Said(val en: String, val fa: String, var at: Long)

    private val said = ArrayList<Said>()

    /** Is this a line said a moment ago? Read again it stays said: counted from the last time it was seen, not the first. */
    fun again(en: String, fa: String, now: Long): Boolean {
        said.removeAll { now - it.at > forMs }
        val s = said.lastOrNull { if (texts) Dub.similar(it.en, en) else same(it.en, it.fa, en, fa) } ?: return false
        s.at = now
        return true
    }

    fun add(en: String, fa: String, now: Long) {
        said.add(Said(en, fa, now))
    }

    companion object {
        // F279 (support #1834, #1835): one speaker right after another read as one line ("Mia: I figured it out. Lucia: You
        // cannot go…"): it was a new line, and what each had said was said again. Cut where a sentence ends and a name begins.
        private val TURN = Regex("(?<=[.!?…\\]\"'”’)–—-])\\s+(?=[A-Z][\\w.'’&-]*(?: [A-Z][\\w.'’&-]*){0,2}:\\s)")
        private val TURN_FA = Regex("(?<=[.!?؟…\\]\"'”’»)–—-])\\s+(?=[\\u0621-\\u06cc\\u200c]+(?: [\\u0621-\\u06cc\\u200c]+){0,2}:\\s)")

        /** each speaker's own line (its English, its Persian); one line as it is when the Persian does not part the same way */
        fun turns(en: String, fa: String): List<Pair<String, String>> {
            if (colon(en) <= 0) return listOf(en to fa)
            val e = en.split(TURN)
            val f = fa.split(TURN_FA)
            return if (e.size > 1 && e.size == f.size) e.zip(f) else listOf(en to fa)
        }

        fun same(en1: String, fa1: String, en2: String, fa2: String): Boolean {
            if (Dub.similar(en1, en2)) return true
            val a = nameOf(en1)
            val b = nameOf(en2)
            if (a != null && b != null && !oneName(a, b)) return false
            val x = bodyOf(en1)
            val y = bodyOf(en2)
            // (a short "Okay." may be anyone's)
            if ((a == null) != (b == null) && minOf(letters(x), letters(y)) >= 10 && Dub.similar(x, y)) return true
            return partOf(x, y) || faOf(fa1).let { it.length >= 8 && it == faOf(fa2) }
        }

        private fun letters(s: String) = s.count { it.isLetter() }

        private fun colon(s: String) = s.take(48).indexOf(": ")

        private fun bodyOf(s: String): String = colon(s).let { if (it >= 0) s.substring(it + 2).trim() else s }

        /** the speaker's name as read; null: none, or the game's language tag alone */
        private fun nameOf(en: String): String? {
            val c = colon(en)
            if (c <= 0 || Dub.languageTag(en)) return null
            return en.substring(0, c).uppercase(java.util.Locale.US).substringBefore(" IN ").filter { it in 'A'..'Z' }.ifEmpty { null }
        }

        /** "LUCLA" is Lucia, "EESAMEJASON" Jason */
        private fun oneName(a: String, b: String): Boolean =
            a.contains(b) || b.contains(a) || Dub.lettersOff(a, b) <= maxOf(1, minOf(a.length, b.length) / 3)

        private val APOSTROPHE = Regex("[‘’']")
        private val BETWEEN = Regex("[^a-z0-9]+")

        private fun wordsOf(s: String) = s.lowercase(java.util.Locale.US).replace(APOSTROPHE, "").split(BETWEEN).filter { it.isNotEmpty() }

        // F288 (support #1863, Uncharted 4: "and not to beat on my inmates." then "andnot to beat ... But here we are" was said twice): two words read as one
        private fun parted(w: List<String>, like: List<String>): List<String> {
            val two = like.zipWithNext().associateBy { it.first + it.second }
            return w.flatMap { x -> two[x]?.takeIf { x !in like }?.toList() ?: listOf(x) }
        }

        /** nearly all the words of the shorter one, in their order, are in the longer one, and it is at least 60% of it */
        private fun partOf(a: String, b: String): Boolean {
            val wa = wordsOf(a)
            val wb = wordsOf(b)
            var x = parted(wa, wb)
            var y = parted(wb, wa)
            fun size(w: List<String>) = w.sumOf { it.length }
            if (size(x) > size(y)) x = y.also { y = x }
            if (x.size < 3 || size(x) < 10 || size(x) < 0.6 * size(y)) return false
            var row = IntArray(y.size + 1)
            for (w in x) {
                val next = IntArray(y.size + 1)
                for (j in 1..y.size) next[j] = if (w == y[j - 1]) row[j - 1] + 1 else maxOf(row[j], next[j - 1])
                row = next
            }
            return row[y.size] >= 0.85 * x.size
        }

        /** the Persian's letters alone, without its «name:» */
        private fun faOf(s: String): String = bodyOf(s).filter { it in '\u0621'..'\u06FF' || it in '0'..'9' }
    }
}
