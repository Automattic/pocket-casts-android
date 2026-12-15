package au.com.shiftyjelly.pocketcasts.transcripts.ui

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptWordClockTest {

    private val clock = TranscriptWordClock()
    private var nowMs = 0L
    private var positionMs = 10_000L

    /** Plays for [durationMs] in 16 ms frames and returns every time the clock gave. */
    private fun play(durationMs: Long, measure: (positionMs: Long) -> Long?): List<Long?> {
        val times = mutableListOf<Long?>()
        var playedMs = 0L
        while (playedMs < durationMs) {
            nowMs += FRAME_MS
            positionMs += FRAME_MS
            playedMs += FRAME_MS
            times += clock.update(nowMs, positionMs, measure(positionMs))
        }
        return times
    }

    @Test
    fun `follows the player from the first measurement`() {
        val times = play(1000) { it + 2000 }

        assertEquals(positionMs + 2000, times.last())
    }

    @Test
    fun `has no time before the first measurement`() {
        val times = play(500) { null }

        assertTrue(times.all { it == null })
    }

    @Test
    fun `never steps back while measurements are noisy`() {
        val random = Random(42)
        val times = play(60_000) { it + 2000 + random.nextLong(-300, 300) }.filterNotNull()

        times.zipWithNext().forEach { (previous, next) -> assertTrue("$next after $previous", next >= previous) }
        assertTrue(abs(times.last() - (positionMs + 2000)) < 300)
    }

    @Test
    fun `stays close to a mapping that wanders slowly`() {
        // Anchors that are each a little off make the mapped time run fast, then slow.
        val times = play(30_000) { it + 2000 + ((it / 1000) % 2) * 150 }.filterNotNull()

        times.zipWithNext().forEach { (previous, next) -> assertTrue(next >= previous) }
        assertTrue(abs(times.last() - (positionMs + 2000)) <= 200)
    }

    @Test
    fun `ignores a single bad measurement`() {
        play(1000) { it + 2000 }
        val spike = play(FRAME_MS) { it + 30_000 }.single()
        assertEquals(positionMs + 2000, spike)

        val after = play(1000) { it + 2000 }
        assertEquals(positionMs + 2000, after.last())
    }

    @Test
    fun `takes a new offset once it holds`() {
        play(1000) { it + 2000 }
        val times = play(1000) { it - 30_000 }

        assertEquals(positionMs - 30_000, times.last())
        val jumpedAfterMs = times.indexOfFirst { it != null && it < positionMs } * FRAME_MS
        assertTrue(jumpedAfterMs >= TranscriptWordClock.JUMP_CONFIRM_MS - FRAME_MS)
    }

    @Test
    fun `carries on through a short gap in the mapping`() {
        play(1000) { it + 2000 }
        val gap = play(TranscriptWordClock.CARRY_MS - 100) { null }

        assertEquals(positionMs + 2000, gap.last())
    }

    @Test
    fun `holds the word through a longer gap instead of running on`() {
        play(1000) { it + 2000 }
        val gapStartMs = positionMs
        val gap = play(TranscriptWordClock.UNMATCHED_GRACE_MS - 500) { null }

        assertTrue(gap.all { it != null })
        assertTrue(gap.last()!! <= gapStartMs + 2000 + TranscriptWordClock.CARRY_MS + FRAME_MS)
    }

    @Test
    fun `picks up after an inserted ad without running ahead or stepping back`() {
        play(2000) { it + 2000 }
        val adStartMs = positionMs
        val duringAd = play(8000) { null }
        // After the ad the transcript carries on from where the ad started.
        val afterAd = play(3000) { it - 8000 + 2000 }
        val times = (duringAd + afterAd).filterNotNull()

        assertTrue(duringAd.all { it != null && it <= adStartMs + 2000 + TranscriptWordClock.CARRY_MS + FRAME_MS })
        times.zipWithNext().forEach { (previous, next) -> assertTrue("$next after $previous", next >= previous) }
        assertEquals(positionMs - 8000 + 2000, afterAd.last())
    }

    @Test
    fun `waits for the mapping to agree before the first highlight`() {
        val times = play(TranscriptWordClock.JUMP_CONFIRM_MS - 100) { it + 2000 }

        assertTrue(times.all { it == null })
    }

    @Test
    fun `stops after a long gap and measures afresh when the mapping is back`() {
        play(1000) { it + 2000 }
        val gap = play(TranscriptWordClock.UNMATCHED_GRACE_MS + 500) { null }
        val back = play(TranscriptWordClock.JUMP_CONFIRM_MS + 100) { it - 60_000 }

        assertNull(gap.last())
        assertEquals(positionMs - 60_000, back.last())
    }

    @Test
    fun `holds rather than step back on a small correction`() {
        play(1000) { it + 2000 }
        val before = clock.update(nowMs, positionMs, positionMs + 2000)!!
        val times = play(2000) { it + 1500 }.filterNotNull()

        times.zipWithNext().forEach { (previous, next) -> assertTrue(next >= previous) }
        assertTrue(times.first() >= before)
        assertEquals(positionMs + 1500, times.last())
    }

    @Test
    fun `goes back when the player seeks back`() {
        play(5000) { it + 2000 }
        positionMs -= 3000
        val time = clock.update(nowMs + FRAME_MS, positionMs, positionMs + 2000)

        assertEquals(positionMs + 2000, time)
    }

    @Test
    fun `keeps going after a seek into audio the mapping hasn't reached`() {
        play(1000) { it + 2000 }
        nowMs += FRAME_MS
        positionMs += 60_000
        val time = clock.update(nowMs, positionMs, null)
        val later = play(5000) { null }

        assertEquals(positionMs - 5008 + 2000, time)
        assertEquals(positionMs + 2000, later.last())
    }

    @Test
    fun `takes the new offset at once after a seek across an ad`() {
        play(2000) { it + 2000 }
        nowMs += FRAME_MS
        positionMs += 700_000

        assertEquals(positionMs - 97_000, clock.update(nowMs, positionMs, positionMs - 97_000))
        val after = play(1000) { it - 97_000 }
        assertEquals(positionMs - 97_000, after.last())
    }

    @Test
    fun `takes the new offset at once after a seek back across an ad`() {
        play(2000) { it - 97_000 }
        nowMs += FRAME_MS
        positionMs -= 700_000

        assertEquals(positionMs + 2000, clock.update(nowMs, positionMs, positionMs + 2000))
    }

    @Test
    fun `takes the first measurement after a seek even when the mapping answers late`() {
        play(2000) { it + 2000 }
        nowMs += FRAME_MS
        positionMs += 700_000
        play(500) { null }

        assertEquals(positionMs + FRAME_MS - 97_000, play(FRAME_MS) { it - 97_000 }.single())
    }

    @Test
    fun `notices a seek after a long pause`() {
        play(2000) { it + 2000 }
        nowMs += 10 * 60_000
        positionMs += 700_000

        assertEquals(positionMs - 97_000, clock.update(nowMs, positionMs, positionMs - 97_000))
    }

    @Test
    fun `takes the first measurement at once after a paused seek the mapping hadn't reached`() {
        play(2000) { it + 2000 }
        nowMs += 5000
        positionMs += 700_000
        clock.sync(nowMs, positionMs, null)

        assertEquals(positionMs + FRAME_MS - 97_000, play(FRAME_MS) { it - 97_000 }.single())
    }

    @Test
    fun `a one-off update takes the measurement at once`() {
        assertEquals(positionMs + 2000, clock.sync(nowMs, positionMs, positionMs + 2000))
    }

    @Test
    fun `a one-off update lets go of a held word and takes a new offset`() {
        play(1000) { it + 2000 }
        play(TranscriptWordClock.CARRY_MS + 1000) { null }
        nowMs += 60_000
        positionMs += 20_000

        assertEquals(positionMs - 30_000, clock.sync(nowMs, positionMs, positionMs - 30_000))
        val playing = play(1000) { it - 30_000 }
        assertEquals(positionMs - 30_000, playing.last())
    }

    @Test
    fun `a one-off update without a measurement keeps the offset`() {
        play(1000) { it + 2000 }
        nowMs += 1000
        positionMs += 5000

        assertEquals(positionMs + 2000, clock.sync(nowMs, positionMs, null))
    }

    @Test
    fun `pausing keeps the word it holds`() {
        play(1000) { it + 2000 }
        val held = play(TranscriptWordClock.CARRY_MS + 3000) { null }.last()
        nowMs += 100

        assertEquals(held, clock.sync(nowMs, positionMs, null))
        val resumed = play(1000) { null }
        assertTrue(resumed.all { it == held })
    }

    @Test
    fun `pausing doesn't step back`() {
        play(1000) { it + 2000 }
        val before = play(FRAME_MS) { it + 2000 }.single()

        assertEquals(before, clock.sync(nowMs + 100, positionMs, positionMs + 1200))
    }

    private companion object {
        const val FRAME_MS = 16L
    }
}
