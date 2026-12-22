package au.com.shiftyjelly.pocketcasts.transcripts.ui

import au.com.shiftyjelly.pocketcasts.models.to.TranscriptEntry

/**
 * Every spoken word of a transcript on one timeline, so the word being spoken can be found with a
 * single binary search.
 *
 * Generated transcripts are timed per cue, a few words at a time, so the time of each word is
 * estimated: a cue's time is shared between its words in proportion to their length, plus a
 * little more for a word followed by a comma or a full stop, where speakers pause.
 *
 * Word start times never go down, so a later word can never be found before an earlier one.
 */
internal class TranscriptWordTimeline private constructor(
    private val startMs: LongArray,
    private val entryIndexes: IntArray,
    private val charStarts: IntArray,
    private val charEnds: IntArray,
) {
    val size: Int get() = startMs.size

    /** The last word that has started at [timeMs], or -1 before the first word. */
    fun wordAt(timeMs: Long): Int {
        var lo = 0
        var hi = startMs.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (startMs[mid] <= timeMs) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }

    /** The first word of the entry at [entryIndex], or -1 when it has no timed words. */
    fun firstWordOf(entryIndex: Int): Int {
        val index = entryIndexes.binarySearch(entryIndex)
        if (index < 0) return -1
        var first = index
        while (first > 0 && entryIndexes[first - 1] == entryIndex) first--
        return first
    }

    fun startMs(word: Int): Long = startMs[word]

    fun entryIndex(word: Int): Int = entryIndexes[word]

    fun charStart(word: Int): Int = charStarts[word]

    fun charEnd(word: Int): Int = charEnds[word]

    companion object {
        fun build(entries: List<TranscriptEntry>): TranscriptWordTimeline {
            val builder = Builder()
            entries.forEachIndexed { entryIndex, entry ->
                if (entry is TranscriptEntry.Text) {
                    builder.addEntry(entryIndex, entry)
                }
            }
            return builder.build()
        }

        /**
         * How much of a cue's time a word gets, measured in characters: its letters and digits,
         * one for the gap before the next word, and more when the speaker is likely to pause.
         */
        internal fun weight(word: String): Int {
            val spoken = word.count { it.isLetterOrDigit() }
            val pause = when (word.trimEnd(*CLOSING_MARKS).lastOrNull()) {
                '.', '!', '?', '…' -> LONG_PAUSE_WEIGHT
                ',', ';', ':', '—', '–' -> SHORT_PAUSE_WEIGHT
                else -> 0
            }
            return spoken.coerceAtLeast(1) + WORD_GAP_WEIGHT + pause
        }

        private val CLOSING_MARKS = charArrayOf('"', '\'', ')', ']', '”', '’', '»')
        private val WORD_PATTERN = Regex("\\S+")
        private const val WORD_GAP_WEIGHT = 1
        private const val SHORT_PAUSE_WEIGHT = 3
        private const val LONG_PAUSE_WEIGHT = 5
    }

    private class Builder {
        private val startMs = ArrayList<Long>()
        private val entryIndexes = ArrayList<Int>()
        private val charStarts = ArrayList<Int>()
        private val charEnds = ArrayList<Int>()

        fun addEntry(entryIndex: Int, entry: TranscriptEntry.Text) {
            val text = entry.value
            val cues = entry.words.ifEmpty {
                listOf(TranscriptEntry.WordTiming(text, entry.startTimeMs, entry.endTimeMs, 0, text.length))
            }
            for (cue in cues) {
                if (cue.startTimeMs < 0 || cue.endTimeMs < 0) continue
                val start = cue.charOffsetStart.coerceIn(0, text.length)
                val end = cue.charOffsetEnd.coerceIn(start, text.length)
                addCue(entryIndex, text, start, end, cue.startTimeMs, maxOf(cue.startTimeMs, cue.endTimeMs))
            }
        }

        private fun addCue(entryIndex: Int, text: String, charStart: Int, charEnd: Int, cueStartMs: Long, cueEndMs: Long) {
            val words = WORD_PATTERN.findAll(text.substring(charStart, charEnd)).toList()
            if (words.isEmpty()) return
            val weights = words.map { weight(it.value) }
            val totalWeight = weights.sum().toDouble()
            val durationMs = cueEndMs - cueStartMs
            var weightBefore = 0
            words.forEachIndexed { i, word ->
                val estimatedStartMs = cueStartMs + (durationMs * (weightBefore / totalWeight)).toLong()
                // Cues can overlap. Keep the timeline in order so a search never goes back.
                val wordStartMs = maxOf(estimatedStartMs, startMs.lastOrNull() ?: Long.MIN_VALUE)
                startMs += wordStartMs
                entryIndexes += entryIndex
                charStarts += charStart + word.range.first
                charEnds += charStart + word.range.last + 1
                weightBefore += weights[i]
            }
        }

        fun build() = TranscriptWordTimeline(
            startMs = startMs.toLongArray(),
            entryIndexes = entryIndexes.toIntArray(),
            charStarts = charStarts.toIntArray(),
            charEnds = charEnds.toIntArray(),
        )
    }
}
