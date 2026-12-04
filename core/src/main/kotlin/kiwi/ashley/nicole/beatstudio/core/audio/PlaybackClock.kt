package kiwi.ashley.nicole.beatstudio.core.audio

import kotlin.math.abs

/**
 * Song clock in seconds. With audio, it follows [audioPositionMs] (the song time being heard now,
 * which can trail the player's own position by the audio delay) and smooths it between updates.
 * Without audio it runs on [nanoTime].
 *
 * After a start or a seek, time stands still until the music is heard from there: until the
 * position has moved and reached the start. With a long output delay (Bluetooth) the position
 * starts behind the start by that delay, and following it at once would make the track jump back.
 */
class PlaybackClock(
    private val audioPositionMs: (() -> Long)?,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    private var anchorSongSeconds = 0.0
    private var anchorNanos = nanoTime()
    private var lastAudioMs = Long.MIN_VALUE
    private var holdSinceNanos = NOT_HOLDING
    private var holdAudioMs = Long.MIN_VALUE

    var rate = 1.0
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

    private fun hold() {
        val pos = audioPositionMs ?: return
        holdAudioMs = pos()
        holdSinceNanos = nanoTime()
    }

    fun now(): Double {
        if (!isRunning) return anchorSongSeconds
        val nowNanos = nanoTime()
        val ms = audioPositionMs?.invoke() ?: return interpolated(nowNanos)
        if (holdSinceNanos != NOT_HOLDING) {
            val waited = nowNanos - holdSinceNanos
            val notHeardYet = ms == holdAudioMs || ms + 1 < anchorSongSeconds * 1000
            anchorNanos = nowNanos
            if (notHeardYet && waited < HOLD_NANOS) return anchorSongSeconds
            // Heard from here (or the music is stuck): run on, from the music if it is ahead.
            holdSinceNanos = NOT_HOLDING
            lastAudioMs = ms
            anchorSongSeconds = maxOf(anchorSongSeconds, ms / 1000.0)
            return anchorSongSeconds
        }
        if (ms != lastAudioMs) {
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
        return interpolated(nowNanos)
    }

    private fun interpolated(nowNanos: Long) = anchorSongSeconds + (nowNanos - anchorNanos) / 1e9 * rate

    private companion object {
        const val NOT_HOLDING = Long.MIN_VALUE
        /** The longest wait for the music after a start or a seek: the largest audio delay and more. */
        const val HOLD_NANOS = 1_500_000_000L
        /** Further off the music than this, the clock jumps onto it instead of easing. */
        const val SNAP_SECONDS = 0.030
        /** The share of the gap to the music closed at each position update. */
        const val EASE = 0.1
        /** Easing back slows time by at most this share. */
        const val MAX_SLOWDOWN = 0.5
    }
}
