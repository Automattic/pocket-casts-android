package au.com.shiftyjelly.pocketcasts.transcripts.ui

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Turns the player position into the transcript time that the word highlight follows.
 *
 * The transcript and the episode are the same speech, so they run at the same rate and differ only
 * by an offset, which changes where the episode has audio the transcript doesn't, such as an
 * inserted ad. The clock keeps that offset and adds it to the player position, which moves
 * smoothly every frame. The fingerprint mapping is only used to measure the offset:
 *
 * - Small differences between the mapping and the offset are noise. They are averaged in slowly.
 * - A large difference is only taken once the mapping has agreed with itself for a short while,
 *   so a single bad measurement can't throw the highlight to another paragraph.
 * - When the mapping has no answer for a moment, the clock carries on with the offset it has.
 *   It stops only when the mapping has had no answer for longer than [unmatchedGraceMs].
 * - The time never steps back a little, which would light a word, dim it and light it again. It
 *   only goes back when the player itself jumps back, or when a correction is too large to hold.
 */
internal class TranscriptWordClock(
    private val jumpThresholdMs: Long = JUMP_THRESHOLD_MS,
    private val jumpConfirmMs: Long = JUMP_CONFIRM_MS,
    private val smoothingMs: Long = SMOOTHING_MS,
    private val unmatchedGraceMs: Long = UNMATCHED_GRACE_MS,
    private val maxHoldMs: Long = MAX_HOLD_MS,
) {
    private var offsetMs: Double? = null
    private var lastNowMs: Long? = null
    private var lastPositionMs: Long? = null
    private var lastOutputMs: Long? = null
    private var unmatchedSinceMs: Long? = null
    private var jumpSinceMs: Long = 0L
    private var jumpSumMs: Double = 0.0
    private var jumpCount: Int = 0

    /**
     * @param nowMs a monotonic clock, such as the frame time.
     * @param positionMs the player position.
     * @param measuredMs the transcript time the fingerprint mapping gives for [positionMs], or null when it has none.
     * @return the transcript time to highlight, or null when there is nothing to highlight.
     */
    fun update(nowMs: Long, positionMs: Long, measuredMs: Long?): Long? {
        val elapsedMs = lastNowMs?.let { (nowMs - it).coerceIn(0L, MAX_STEP_MS) } ?: 0L
        lastNowMs = nowMs
        val previousPositionMs = lastPositionMs
        lastPositionMs = positionMs

        if (measuredMs == null) {
            onUnmatched(nowMs)
        } else {
            unmatchedSinceMs = null
            onMeasured(nowMs, elapsedMs, (measuredMs - positionMs).toDouble())
        }

        val offset = offsetMs
        if (offset == null) {
            lastOutputMs = null
            return null
        }
        val timeMs = positionMs + offset.roundToLong()
        val previousOutputMs = lastOutputMs
        val playerJumpedBack = previousPositionMs != null && previousPositionMs - positionMs > SEEK_JUMP_MS
        val outputMs = if (previousOutputMs != null && !playerJumpedBack && timeMs < previousOutputMs && previousOutputMs - timeMs <= maxHoldMs) {
            previousOutputMs
        } else {
            timeMs
        }
        lastOutputMs = outputMs
        return outputMs
    }

    private fun onUnmatched(nowMs: Long) {
        val since = unmatchedSinceMs ?: nowMs.also { unmatchedSinceMs = it }
        if (nowMs - since > unmatchedGraceMs) {
            // Probably audio the transcript doesn't have. Measure afresh when the mapping is back.
            offsetMs = null
            clearJump()
        }
    }

    private fun onMeasured(nowMs: Long, elapsedMs: Long, measuredOffsetMs: Double) {
        val offset = offsetMs
        if (offset == null) {
            offsetMs = measuredOffsetMs
            clearJump()
            return
        }
        if (abs(measuredOffsetMs - offset) <= jumpThresholdMs) {
            clearJump()
            val weight = (elapsedMs.toDouble() / smoothingMs).coerceAtMost(1.0)
            offsetMs = offset + (measuredOffsetMs - offset) * weight
            return
        }
        // A large change. Take it once the measurements have agreed for long enough.
        val jumpAverage = if (jumpCount > 0) jumpSumMs / jumpCount else null
        if (jumpAverage == null || abs(measuredOffsetMs - jumpAverage) > jumpThresholdMs) {
            jumpSinceMs = nowMs
            jumpSumMs = 0.0
            jumpCount = 0
        }
        jumpSumMs += measuredOffsetMs
        jumpCount++
        if (nowMs - jumpSinceMs >= jumpConfirmMs) {
            offsetMs = jumpSumMs / jumpCount
            clearJump()
        }
    }

    private fun clearJump() {
        jumpSumMs = 0.0
        jumpCount = 0
    }

    companion object {
        const val JUMP_THRESHOLD_MS = 400L
        const val JUMP_CONFIRM_MS = 500L
        const val SMOOTHING_MS = 1_500L
        // The live fingerprint match can miss several windows in a row, such as over music or
        // crosstalk, so keep going through long holes. Inserted ads usually run longer than this.
        const val UNMATCHED_GRACE_MS = 12_000L
        const val MAX_HOLD_MS = 1_000L
        const val SEEK_JUMP_MS = 1_000L
        const val MAX_STEP_MS = 250L
    }
}
