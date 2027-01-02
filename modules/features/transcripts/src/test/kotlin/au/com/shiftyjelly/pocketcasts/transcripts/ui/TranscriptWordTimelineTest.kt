package au.com.shiftyjelly.pocketcasts.transcripts.ui

import au.com.shiftyjelly.pocketcasts.models.to.TranscriptEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptWordTimelineTest {

    private fun cue(text: String, startMs: Long, endMs: Long, charStart: Int) = TranscriptEntry.WordTiming(
        text = text,
        startTimeMs = startMs,
        endTimeMs = endMs,
        charOffsetStart = charStart,
        charOffsetEnd = charStart + text.length,
    )

    private fun TranscriptWordTimeline.words(text: String) = (0 until size).map { text.substring(charStart(it), charEnd(it)) }

    @Test
    fun `splits a cue into its words`() {
        val text = "Hello there world"
        val timeline = TranscriptWordTimeline.build(listOf(TranscriptEntry.Text(text, startTimeMs = 1000, endTimeMs = 3000)))

        assertEquals(listOf("Hello", "there", "world"), timeline.words(text))
        assertEquals(1000L, timeline.startMs(0))
        assertTrue(timeline.startMs(1) > timeline.startMs(0))
        assertTrue(timeline.startMs(2) > timeline.startMs(1))
        assertTrue(timeline.startMs(2) < 3000L)
    }

    @Test
    fun `gives longer words more time`() {
        val text = "I understand it"
        val timeline = TranscriptWordTimeline.build(listOf(TranscriptEntry.Text(text, startTimeMs = 0, endTimeMs = 3000)))

        val shortWordMs = timeline.startMs(1) - timeline.startMs(0)
        val longWordMs = timeline.startMs(2) - timeline.startMs(1)
        assertTrue(longWordMs > shortWordMs * 3)
    }

    @Test
    fun `gives a word before a pause more time`() {
        val plain = TranscriptWordTimeline.build(listOf(TranscriptEntry.Text("word next", startTimeMs = 0, endTimeMs = 1000)))
        val paused = TranscriptWordTimeline.build(listOf(TranscriptEntry.Text("word. next", startTimeMs = 0, endTimeMs = 1000)))

        assertTrue(paused.startMs(1) > plain.startMs(1))
    }

    @Test
    fun `weighs pauses after closing quotes`() {
        assertEquals(TranscriptWordTimeline.weight("done."), TranscriptWordTimeline.weight("done.\""))
        assertTrue(TranscriptWordTimeline.weight("done,") > TranscriptWordTimeline.weight("done"))
        assertTrue(TranscriptWordTimeline.weight("done.") > TranscriptWordTimeline.weight("done,"))
    }

    @Test
    fun `gives punctuation on its own some time`() {
        assertTrue(TranscriptWordTimeline.weight("—") > 0)
    }

    @Test
    fun `times each cue of a joined entry on its own`() {
        val first = "One two"
        val second = "three four"
        val text = "$first $second"
        val entry = TranscriptEntry.Text(
            text,
            startTimeMs = 0,
            endTimeMs = 10_000,
            words = listOf(cue(first, 0, 1000, 0), cue(second, 9000, 10_000, first.length + 1)),
        )

        val timeline = TranscriptWordTimeline.build(listOf(entry))

        assertEquals(listOf("One", "two", "three", "four"), timeline.words(text))
        assertTrue(timeline.startMs(1) < 1000L)
        assertEquals(9000L, timeline.startMs(2))
    }

    @Test
    fun `finds the word being spoken`() {
        val text = "aaaa bbbb cccc dddd"
        val timeline = TranscriptWordTimeline.build(listOf(TranscriptEntry.Text(text, startTimeMs = 1000, endTimeMs = 5000)))

        assertEquals(-1, timeline.wordAt(999))
        assertEquals(0, timeline.wordAt(1000))
        assertEquals(1, timeline.wordAt(2000))
        assertEquals(1, timeline.wordAt(2999))
        assertEquals(2, timeline.wordAt(3000))
        assertEquals(3, timeline.wordAt(4500))
    }

    @Test
    fun `keeps the last word through a gap and after the end`() {
        val timeline = TranscriptWordTimeline.build(
            listOf(
                TranscriptEntry.Text("one", startTimeMs = 0, endTimeMs = 1000),
                TranscriptEntry.Text("two", startTimeMs = 5000, endTimeMs = 6000),
            ),
        )

        assertEquals(0, timeline.wordAt(3000))
        assertEquals(1, timeline.wordAt(60_000))
    }

    @Test
    fun `skips speakers and untimed entries`() {
        val timeline = TranscriptWordTimeline.build(
            listOf(
                TranscriptEntry.Speaker("Host"),
                TranscriptEntry.Text("untimed words"),
                TranscriptEntry.Text("timed words", startTimeMs = 0, endTimeMs = 1000),
            ),
        )

        assertEquals(2, timeline.size)
        assertEquals(2, timeline.entryIndex(0))
        assertEquals(0, timeline.firstWordOf(2))
        assertEquals(-1, timeline.firstWordOf(1))
    }

    @Test
    fun `finds the first word of an entry`() {
        val timeline = TranscriptWordTimeline.build(
            listOf(
                TranscriptEntry.Text("a b c", startTimeMs = 0, endTimeMs = 1000),
                TranscriptEntry.Text("d e", startTimeMs = 1000, endTimeMs = 2000),
            ),
        )

        assertEquals(0, timeline.firstWordOf(0))
        assertEquals(3, timeline.firstWordOf(1))
        assertEquals(-1, timeline.firstWordOf(2))
    }

    @Test
    fun `keeps word times in order when cues overlap`() {
        val timeline = TranscriptWordTimeline.build(
            listOf(
                TranscriptEntry.Text("one two three", startTimeMs = 0, endTimeMs = 3000),
                TranscriptEntry.Text("four five", startTimeMs = 1000, endTimeMs = 4000),
            ),
        )

        for (word in 1 until timeline.size) {
            assertTrue(timeline.startMs(word) >= timeline.startMs(word - 1))
        }
        assertEquals(3, timeline.wordAt(timeline.startMs(3)))
    }

    @Test
    fun `ignores cues with offsets outside the text`() {
        val entry = TranscriptEntry.Text(
            "short",
            startTimeMs = 0,
            endTimeMs = 1000,
            words = listOf(TranscriptEntry.WordTiming("short and long", 0, 1000, 0, 40), TranscriptEntry.WordTiming("x", -1, -1, 0, 1)),
        )

        val timeline = TranscriptWordTimeline.build(listOf(entry))

        assertEquals(1, timeline.size)
        assertEquals(5, timeline.charEnd(0))
    }
}
