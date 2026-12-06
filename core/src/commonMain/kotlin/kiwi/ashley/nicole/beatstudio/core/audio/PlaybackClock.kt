package kiwi.ashley.nicole.beatstudio.core.audio

import kiwi.ashley.nicole.beatstudio.core.monotonicNanos
import kotlin.math.abs

/**
 * Song clock in seconds. With audio, it takes the song time from [audioPositionMs] (the song time
 * being heard now, which can trail the player's own position by the audio delay) when the music
 * starts, then runs on [nanoTime]. Without audio it runs on [nanoTime] throughout.
 *
 * The player's position is read only while settling: for [SETTLE_NANOS] after the music is
 * heard from a start or a seek, or after [resettle] (the audio delay or the speed changed). After
 * that it is not read at all. Over Bluetooth it wanders (240 ms behind in 11 s, then caught up)
 * while the sound itself keeps time with the system clock to a fraction of a millisecond, so
 * following it made the track drift from what is heard.
 *
 * After a start or a seek, time stands still until the music is heard from there: until the
 * position has moved and reached the start. With a long output delay (Bluetooth) the position
 * starts behind the start by that delay, and following it at once would make the track jump back.
 */
class PlaybackClock(
    private val audioPositionMs: (() -> Long)?,
    private val nanoTime: () -> Long = ::monotonicNanos,
) {
    private var anchorSongSeconds = 0.0
    private var anchorNanos = nanoTime()
    private var lastAudioMs = Long.MIN_VALUE
    private var holdSinceNanos = NONE
    private var holdAudioMs = Long.MIN_VALUE
    /** The clock follows the player's position until then (NONE: it does not). */
    private var settleUntilNanos = NONE

    /** The music speed. A change keeps the song time where it is, then settles on the music again. */
    var rate = 1.0
        set(value) {
            if (value == field) return
            anchorSongSeconds = now()
            anchorNanos = nanoTime()
            field = value
            resettle()
        }

    var isRunning = false
        private set

    fun start() {
        anchorSongSeconds = now()
        anchorNanos = nanoTime()
        isRunning = true
        hold()
    }

    fun pause() {
        anchorSongSeconds = now()
        isRunning = false
    }

    fun seek(seconds: Double) {
        anchorSongSeconds = seconds
        anchorNanos = nanoTime()
        lastAudioMs = Long.MIN_VALUE
        if (isRunning) hold()
    }

    /** Settles on the music again, without waiting for it (the audio delay or the speed changed). */
    fun resettle() {
        if (isRunning && holdSinceNanos == NONE && audioPositionMs != null) settleUntilNanos = nanoTime() + SETTLE_NANOS
    }

    private fun hold() {
        settleUntilNanos = NONE
        val pos = audioPositionMs ?: return
        holdAudioMs = pos()
        holdSinceNanos = nanoTime()
    }

    fun now(): Double {
        if (!isRunning) return anchorSongSeconds
        val nowNanos = nanoTime()
        val pos = audioPositionMs ?: return interpolated(nowNanos)
        if (holdSinceNanos != NONE) {
            val ms = pos()
            val waited = nowNanos - holdSinceNanos
            val notHeardYet = ms == holdAudioMs || ms + 1 < anchorSongSeconds * 1000
            anchorNanos = nowNanos
            if (notHeardYet && waited < HOLD_NANOS) return anchorSongSeconds
            // Heard from here (or the music is stuck): run on, from the music if it is ahead.
            holdSinceNanos = NONE
            settleUntilNanos = nowNanos + SETTLE_NANOS
            lastAudioMs = ms
            anchorSongSeconds = maxOf(anchorSongSeconds, ms / 1000.0)
            return anchorSongSeconds
        }
        if (settleUntilNanos != NONE) {
            if (nowNanos >= settleUntilNanos) {
                settleUntilNanos = NONE
            } else {
                settle(pos(), nowNanos)
            }
        }
        return interpolated(nowNanos)
    }

    /** Moves the clock onto the player's position [ms]. */
    private fun settle(ms: Long, nowNanos: Long) {
        if (ms == lastAudioMs) return
        lastAudioMs = ms
        val smooth = interpolated(nowNanos)
        val error = ms / 1000.0 - smooth
        anchorSongSeconds = if (abs(error) > SNAP_SECONDS) {
            ms / 1000.0
        } else {
            // Eases onto the music in both directions, so the clock cannot settle a little off it.
            // Going back, it only slows down: time never runs backwards between two calls.
            val ran = (nowNanos - anchorNanos) / 1e9 * rate
            smooth + (error * EASE).coerceAtLeast(-ran * MAX_SLOWDOWN)
        }
        anchorNanos = nowNanos
    }

    private fun interpolated(nowNanos: Long) = anchorSongSeconds + (nowNanos - anchorNanos) / 1e9 * rate

    private companion object {
        const val NONE = Long.MIN_VALUE
        /** The longest wait for the music after a start or a seek: the largest audio delay and more. */
        const val HOLD_NANOS = 1_500_000_000L
        /** How long the clock follows the player's position once the music is heard. */
        const val SETTLE_NANOS = 2_000_000_000L
        /** Further off the music than this, the clock jumps onto it instead of easing. */
        const val SNAP_SECONDS = 0.030
        /** The share of the gap to the music closed at each position update. */
        const val EASE = 0.1
        /** Easing back slows time by at most this share. */
        const val MAX_SLOWDOWN = 0.5
    }
}
