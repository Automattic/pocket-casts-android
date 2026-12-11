package au.com.shiftyjelly.pocketcasts.transcripts.ui

import au.com.shiftyjelly.pocketcasts.models.to.TranscriptEntry
import kotlin.math.roundToLong

/**
 * Estimates when each word of a transcript is spoken.
 *
 * Transcripts only time whole cues. After sanitizing, a [TranscriptEntry.Text] is a sentence whose
 * [TranscriptEntry.Text.words] hold the cues it was joined from, or none when it came from a
 * single cue. This shares each cue's duration between its words in proportion to how long each
 * one takes to say: an estimated syllable count plus a pause after commas and sentence ends.
 */
internal object TranscriptWordInterpolator {

    /** Extra weight, in syllables, for the pause a speaker makes after a comma-like mark. */
    const val SHORT_PAUSE_WEIGHT = 0.5

    /** Extra weight, in syllables, for the pause a speaker makes at the end of a sentence. */
    const val LONG_PAUSE_WEIGHT = 1.0

    private val WordRegex = """\S+""".toRegex()
    private val ShortPauseMarks = setOf(',', ';', ':', '–', '—')
    private val LongPauseMarks = setOf('.', '!', '?', '…')
    private val ClosingMarks = charArrayOf('"', '\'', ')', ']', '”', '’')
    private val Vowels = setOf('a', 'e', 'i', 'o', 'u', 'y')

    /**
     * Returns [entries] with each timed [TranscriptEntry.Text] carrying one interpolated
     * [TranscriptEntry.WordTiming] per word, in reading order. Untimed entries are left as they are.
     */
    fun interpolate(entries: List<TranscriptEntry>): List<TranscriptEntry> = entries.map { entry ->
        if (entry is TranscriptEntry.Text) {
            val words = words(entry)
            if (words.isNotEmpty()) entry.copy(words = words) else entry
        } else {
            entry
        }
    }

    /**
     * Splits [entry] into words and interpolates when each is spoken. Within each cue the words
     * cover its whole duration back to back, with each word's span holding the pause that follows
     * it. Cues without timing are skipped.
     */
    fun words(entry: TranscriptEntry.Text): List<TranscriptEntry.WordTiming> {
        val cues = entry.words.ifEmpty {
            listOf(
                TranscriptEntry.WordTiming(
                    text = entry.value,
                    startTimeMs = entry.startTimeMs,
                    endTimeMs = entry.endTimeMs,
                    charOffsetStart = 0,
                    charOffsetEnd = entry.value.length,
                ),
            )
        }
        return cues.flatMap { cue -> wordsInCue(entry.value, cue) }
    }

    private fun wordsInCue(text: String, cue: TranscriptEntry.WordTiming): List<TranscriptEntry.WordTiming> {
        if (cue.startTimeMs < 0) return emptyList()
        val start = cue.charOffsetStart.coerceIn(0, text.length)
        val end = cue.charOffsetEnd.coerceIn(start, text.length)
        if (start == end) return emptyList()

        val tokens = WordRegex.findAll(text.substring(start, end)).map { match ->
            Token(
                text = match.value,
                start = start + match.range.first,
                end = start + match.range.last + 1,
                weight = weight(match.value),
            )
        }.toList()
        if (tokens.isEmpty()) return emptyList()

        val totalWeight = tokens.sumOf(Token::weight)
        val cueEndMs = maxOf(cue.startTimeMs, cue.endTimeMs)
        val durationMs = cueEndMs - cue.startTimeMs
        var elapsedWeight = 0.0

        return tokens.mapIndexed { index, token ->
            val wordStartMs = cue.startTimeMs + (durationMs * elapsedWeight / totalWeight).roundToLong()
            elapsedWeight += token.weight
            // Pin the last word to the cue's end so rounding never leaves a gap.
            val wordEndMs = if (index == tokens.lastIndex) {
                cueEndMs
            } else {
                cue.startTimeMs + (durationMs * elapsedWeight / totalWeight).roundToLong()
            }
            TranscriptEntry.WordTiming(
                text = token.text,
                startTimeMs = wordStartMs,
                endTimeMs = wordEndMs,
                charOffsetStart = token.start,
                charOffsetEnd = token.end,
            )
        }
    }

    /** How long [word] takes to say, in syllables, with the pause after any trailing punctuation. */
    fun weight(word: String): Double {
        // A standalone mark such as "—" isn't spoken: it only stands for the pause it makes.
        val isSpoken = word.any { it.isLetter() || it.isDigit() }
        val spoken = if (isSpoken) syllableCount(word).toDouble() else 0.0
        // Never zero, so every token gets some time and the weights can't all sum to zero.
        val unpunctuated = if (isSpoken) spoken else SHORT_PAUSE_WEIGHT
        // Look past closing quotes and brackets: `said."` still ends a sentence.
        val last = word.trimEnd(*ClosingMarks).lastOrNull() ?: return unpunctuated
        return when (last) {
            in LongPauseMarks -> spoken + LONG_PAUSE_WEIGHT
            in ShortPauseMarks -> spoken + SHORT_PAUSE_WEIGHT
            else -> unpunctuated
        }
    }

    /**
     * A rough syllable count. Never less than 1, so every word gets some time on screen.
     *
     * - Latin script: counts vowel groups, dropping a silent final "e" ("make", but not "table").
     * - Numbers: one syllable per digit, since "1999" takes a while to read out.
     * - Other scripts, where vowel groups mean nothing: one syllable per two letters.
     */
    fun syllableCount(word: String): Int {
        val letters = word.lowercase().filter(Char::isLetter)
        val digits = word.count(Char::isDigit)

        if (letters.isEmpty()) {
            return maxOf(1, digits)
        }

        if (letters.none { it in Vowels }) {
            // "hmm" and "shh" are a single beat; scripts without these vowels are not.
            val isLatin = letters.all { it.code < 128 }
            return maxOf(1, digits + if (isLatin) 1 else (letters.length + 1) / 2)
        }

        var count = 0
        var previousWasVowel = false
        for (character in letters) {
            val isVowel = character in Vowels
            if (isVowel && !previousWasVowel) {
                count++
            }
            previousWasVowel = isVowel
        }

        if (count > 1 && letters.endsWith("e") && !letters.endsWith("le") && !letters.endsWith("ee")) {
            count--
        }

        return maxOf(1, count + digits)
    }

    private class Token(
        val text: String,
        val start: Int,
        val end: Int,
        val weight: Double,
    )
}
