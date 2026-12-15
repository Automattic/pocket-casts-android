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
 * - A large difference, or the first measurement, is only taken once the mapping has agreed with
 *   itself for a short while, so a single bad measurement can't throw the highlight elsewhere.
 * - When the mapping has no answer, the clock carries on for [carryMs], which covers a short miss,
 *   then holds the word it reached. That could be an ad, so it doesn't run on through words
 *   nobody is saying, and it doesn't go dark. It lets go after [unmatchedGraceMs] without an answer.
 *   After a seek into audio the mapping hasn't reached yet, it carries on for the whole grace.
 * - After a seek, the first measurement is taken at once, since a seek can cross an inserted ad.
 * - The time never steps back a little, which would light a word, dim it and light it again. It
 *   only goes back when the player itself jumps back, or when a correction is too large to hold.
 */
internal class TranscriptWordClock(
    private val jumpThresholdMs: Long = JUMP_THRESHOLD_MS,
    private val jumpConfirmMs: Long = JUMP_CONFIRM_MS,
    private val smoothingMs: Long = SMOOTHING_MS,
    private val carryMs: Long = CARRY_MS,
    private val unmatchedGraceMs: Long = UNMATCHED_GRACE_MS,
    private val maxHoldMs: Long = MAX_HOLD_MS,
) {
    private var offsetMs: Double? = null
    private var lastNowMs: Long? = null
    private var lastPositionMs: Long? = null
    private var lastOutputMs: Long? = null
    private var unmatchedSinceMs: Long? = null

    // Holding the last word until the mapping agrees with the clock again.
    private var isHolding = false

    // The player jumped, so a gap in the mapping is expected and the offset is still the best guess.
    private var isCarryingSeek = false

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
        val sinceLastMs = lastNowMs?.let { (nowMs - it).coerceAtLeast(0L) } ?: 0L
        val elapsedMs = sinceLastMs.coerceAtMost(MAX_STEP_MS)
        lastNowMs = nowMs
        val previousPositionMs = lastPositionMs
        lastPositionMs = positionMs
        val positionStepMs = previousPositionMs?.let { positionMs - it } ?: 0L
        // Measured against the capped step, so a seek after a long pause still counts as one.
        val playerJumped = abs(positionStepMs) > SEEK_JUMP_MS + elapsedMs * MAX_PLAYBACK_SPEED
        if (playerJumped) {
            isCarryingSeek = true
            isHolding = false
        }

        if (measuredMs == null) {
            onUnmatched(nowMs)
        } else {
            unmatchedSinceMs = null
            val measuredOffsetMs = (measuredMs - positionMs).toDouble()
            if (isCarryingSeek) {
                // A seek is an expected break, such as across an inserted ad, so the first
                // measurement after it is taken as it is.
                offsetMs = measuredOffsetMs
                clearJump()
                isHolding = false
                isCarryingSeek = false
            } else if (onMeasured(nowMs, elapsedMs, measuredOffsetMs)) {
                isHolding = false
            }
        }

        val offset = offsetMs
        if (offset == null) {
            lastOutputMs = null
            return null
        }
        val timeMs = positionMs + offset.roundToLong()
        val previousOutputMs = lastOutputMs
        val outputMs = when {
            previousOutputMs == null || playerJumped -> timeMs
            isHolding -> previousOutputMs
            timeMs < previousOutputMs && previousOutputMs - timeMs <= maxHoldMs -> previousOutputMs
            else -> timeMs
        }
        lastOutputMs = outputMs
        return outputMs
    }

    /**
     * A one-off update, such as while paused, when there won't be a stream of measurements to
     * confirm against. When the player has moved, such as after a seek, it takes the measurement
     * as it is. Otherwise, such as on pausing, it keeps the time it has.
     */
    fun sync(nowMs: Long, positionMs: Long, measuredMs: Long?): Long? {
        lastNowMs = nowMs
        val previousPositionMs = lastPositionMs
        val previousOutputMs = lastOutputMs
        if (previousOutputMs != null && previousPositionMs != null && abs(positionMs - previousPositionMs) <= SEEK_JUMP_MS) {
            return previousOutputMs
        }
        lastPositionMs = positionMs
        isHolding = false
        // With no answer yet, the next measurement, maybe once playing, is the first after a seek.
        isCarryingSeek = measuredMs == null
        clearJump()
        if (measuredMs != null) {
            unmatchedSinceMs = null
            offsetMs = (measuredMs - positionMs).toDouble()
        }
        lastOutputMs = offsetMs?.let { positionMs + it.roundToLong() }
        return lastOutputMs
    }

    private fun onUnmatched(nowMs: Long) {
        val since = unmatchedSinceMs ?: nowMs.also { unmatchedSinceMs = it }
        val unmatchedForMs = nowMs - since
        if (unmatchedForMs > unmatchedGraceMs) {
            // Audio the transcript doesn't have. Measure afresh when the mapping is back.
            offsetMs = null
            isHolding = false
            isCarryingSeek = false
            clearJump()
        } else if (unmatchedForMs > carryMs && !isCarryingSeek) {
            isHolding = true
        }
    }

    /** Returns true when the measurement agrees with the offset, which is then up to date. */
    private fun onMeasured(nowMs: Long, elapsedMs: Long, measuredOffsetMs: Double): Boolean {
        val offset = offsetMs
        if (offset != null && abs(measuredOffsetMs - offset) <= jumpThresholdMs) {
            clearJump()
            val weight = (elapsedMs.toDouble() / smoothingMs).coerceAtMost(1.0)
            offsetMs = offset + (measuredOffsetMs - offset) * weight
            return true
        }
        // A new offset. Take it once the measurements have agreed for long enough.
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
            return true
        }
        return false
    }

    private fun clearJump() {
        jumpSumMs = 0.0
        jumpCount = 0
    }

    companion object {
        const val JUMP_THRESHOLD_MS = 400L
        const val JUMP_CONFIRM_MS = 500L
        const val SMOOTHING_MS = 1_500L

        // Long enough to ride over a missed match or two, short enough not to run far into an ad.
        const val CARRY_MS = 1_500L

        // The live fingerprint match can miss several windows in a row, such as over music or
        // crosstalk, so keep the word lit through long holes. Inserted ads usually run longer.
        const val UNMATCHED_GRACE_MS = 12_000L

        // At least [CARRY_MS], so the clock never steps back after carrying on into an ad.
        const val MAX_HOLD_MS = 1_500L
        const val SEEK_JUMP_MS = 1_000L
        const val MAX_STEP_MS = 250L
        const val MAX_PLAYBACK_SPEED = 4L
    }
}
