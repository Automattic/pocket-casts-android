package au.com.shiftyjelly.pocketcasts.transcripts.ui

import au.com.shiftyjelly.pocketcasts.models.to.TranscriptEntry
import au.com.shiftyjelly.pocketcasts.transcripts.ui.TranscriptWordInterpolator.LONG_PAUSE_WEIGHT
import au.com.shiftyjelly.pocketcasts.transcripts.ui.TranscriptWordInterpolator.SHORT_PAUSE_WEIGHT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptWordInterpolatorTest {

    private fun TranscriptEntry.Text.wordTexts() = TranscriptWordInterpolator.words(this).map { value.substring(it.charOffsetStart, it.charOffsetEnd) }

    // --- syllableCount ---

    @Test
    fun `syllable count for common words`() {
        assertEquals(1, TranscriptWordInterpolator.syllableCount("the"))
        assertEquals(1, TranscriptWordInterpolator.syllableCount("make"))
        assertEquals(2, TranscriptWordInterpolator.syllableCount("table"))
        assertEquals(2, TranscriptWordInterpolator.syllableCount("podcast"))
        assertEquals(3, TranscriptWordInterpolator.syllableCount("admissions."))
        assertEquals(3, TranscriptWordInterpolator.syllableCount("Researchers"))
    }

    @Test
    fun `syllable count is never zero`() {
        assertEquals(1, TranscriptWordInterpolator.syllableCount("—"))
        assertEquals(1, TranscriptWordInterpolator.syllableCount("hmm"))
    }

    @Test
    fun `numbers count one syllable per digit`() {
        assertEquals(4, TranscriptWordInterpolator.syllableCount("1999"))
    }

    @Test
    fun `non latin scripts count one syllable per two letters`() {
        assertEquals(2, TranscriptWordInterpolator.syllableCount("続きは"))
    }

    // --- weight ---

    @Test
    fun `punctuation adds a pause`() {
        assertEquals(1.0, TranscriptWordInterpolator.weight("right"), 0.0)
        assertEquals(1 + SHORT_PAUSE_WEIGHT, TranscriptWordInterpolator.weight("right,"), 0.0)
        assertEquals(1 + LONG_PAUSE_WEIGHT, TranscriptWordInterpolator.weight("right."), 0.0)
        assertEquals(1 + LONG_PAUSE_WEIGHT, TranscriptWordInterpolator.weight("right.\""), 0.0)
    }

    @Test
    fun `standalone marks only weigh their pause`() {
        assertEquals(SHORT_PAUSE_WEIGHT, TranscriptWordInterpolator.weight("\u2014"), 0.0)
        assertEquals(LONG_PAUSE_WEIGHT, TranscriptWordInterpolator.weight("\u2026"), 0.0)
        assertEquals(SHORT_PAUSE_WEIGHT, TranscriptWordInterpolator.weight("-"), 0.0)
    }

    // --- words ---

    @Test
    fun `words share the cue duration by syllables`() {
        // "go" is 1 syllable and "tomorrow" 3, so "go" gets a quarter of the cue.
        val entry = TranscriptEntry.Text("go tomorrow", startTimeMs = 10_000, endTimeMs = 14_000)

        val words = TranscriptWordInterpolator.words(entry)

        assertEquals(
            listOf(
                TranscriptEntry.WordTiming("go", 10_000, 11_000, 0, 2),
                TranscriptEntry.WordTiming("tomorrow", 11_000, 14_000, 3, 11),
            ),
            words,
        )
    }

    @Test
    fun `words cover the cue back to back`() {
        val entry = TranscriptEntry.Text(
            "Right, and that's why some researchers have floated the lottery idea.",
            startTimeMs = 3_000,
            endTimeMs = 9_500,
        )

        val words = TranscriptWordInterpolator.words(entry)

        assertEquals(3_000L, words.first().startTimeMs)
        assertEquals(9_500L, words.last().endTimeMs)
        words.zipWithNext().forEach { (previous, next) ->
            assertEquals(previous.endTimeMs, next.startTimeMs)
            assertTrue(previous.startTimeMs < previous.endTimeMs)
        }
    }

    @Test
    fun `each joined cue is interpolated inside its own time range`() {
        // A sentence joined from two cues: "Hello there," (0-1s) and "how are you?" (5-8s).
        val entry = TranscriptEntry.Text(
            "Hello there, how are you?",
            startTimeMs = 0,
            endTimeMs = 8_000,
            words = listOf(
                TranscriptEntry.WordTiming("Hello there,", 0, 1_000, 0, 12),
                TranscriptEntry.WordTiming("how are you?", 5_000, 8_000, 13, 25),
            ),
        )

        val words = TranscriptWordInterpolator.words(entry)

        assertEquals(listOf("Hello", "there,", "how", "are", "you?"), words.map { it.text })
        assertEquals(0L, words[0].startTimeMs)
        assertEquals(1_000L, words[1].endTimeMs)
        assertEquals(5_000L, words[2].startTimeMs)
        assertEquals(8_000L, words[4].endTimeMs)
    }

    @Test
    fun `untimed cues are skipped`() {
        val entry = TranscriptEntry.Text(
            "Hello world.",
            startTimeMs = 1_000,
            endTimeMs = 2_000,
            words = listOf(
                TranscriptEntry.WordTiming("Hello", -1, -1, 0, 5),
                TranscriptEntry.WordTiming("world.", 1_000, 2_000, 6, 12),
            ),
        )

        assertEquals(listOf("world."), entry.wordTexts())
    }

    @Test
    fun `untimed entry has no words`() {
        val entry = TranscriptEntry.Text("No timing here.")

        assertTrue(TranscriptWordInterpolator.words(entry).isEmpty())
    }

    @Test
    fun `zero length cue puts every word at its start`() {
        val entry = TranscriptEntry.Text("quick one", startTimeMs = 5_000, endTimeMs = 5_000)

        val words = TranscriptWordInterpolator.words(entry)

        assertEquals(listOf(5_000L, 5_000L), words.map { it.startTimeMs })
        assertEquals(1, TranscriptCueHelper.findWordIndex(entry.copy(words = words), 5_000))
    }

    @Test
    fun `blank cue has no words`() {
        val entry = TranscriptEntry.Text("   \n ", startTimeMs = 0, endTimeMs = 1_000)

        assertTrue(TranscriptWordInterpolator.words(entry).isEmpty())
    }

    @Test
    fun `offsets past the end of the text are clamped`() {
        val entry = TranscriptEntry.Text(
            "short",
            startTimeMs = 0,
            endTimeMs = 1_000,
            words = listOf(
                TranscriptEntry.WordTiming("short", 0, 500, 0, 50),
                TranscriptEntry.WordTiming("gone", 500, 1_000, 60, 70),
            ),
        )

        assertEquals(listOf("short"), entry.wordTexts())
    }

    // --- interpolate ---

    @Test
    fun `interpolate keeps speakers and untimed entries`() {
        val speaker = TranscriptEntry.Speaker("Speaker 1")
        val untimed = TranscriptEntry.Text("No timing here.")
        val timed = TranscriptEntry.Text("go tomorrow", startTimeMs = 10_000, endTimeMs = 14_000)

        val result = TranscriptWordInterpolator.interpolate(listOf(speaker, untimed, timed))

        assertSame(speaker, result[0])
        assertSame(untimed, result[1])
        assertEquals(listOf("go", "tomorrow"), (result[2] as TranscriptEntry.Text).words.map { it.text })
    }

    @Test
    fun `word lookup follows time`() {
        val entry = TranscriptEntry.Text("go tomorrow", startTimeMs = 10_000, endTimeMs = 14_000)
        val interpolated = entry.copy(words = TranscriptWordInterpolator.words(entry))

        assertEquals(null, TranscriptCueHelper.findWordIndex(interpolated, 9_000))
        assertEquals(0, TranscriptCueHelper.findWordIndex(interpolated, 10_500))
        assertEquals(1, TranscriptCueHelper.findWordIndex(interpolated, 11_000))
        assertEquals(1, TranscriptCueHelper.findWordIndex(interpolated, 20_000))
    }
}
