package kiwi.ashley.nicole.beatstudio.player

import android.os.SystemClock

/**
 * Song clock in seconds. With audio, it follows the player's position and smooths it
 * between position updates (players report position in coarse steps). Without audio it
 * runs on the system clock.
 */
class PlaybackClock(private val audioPositionMs: (() -> Long)?) {
    private var anchorSongSeconds = 0.0
    private var anchorNanos = SystemClock.elapsedRealtimeNanos()
    private var lastAudioMs = Long.MIN_VALUE
    /**
     * After a start or a seek, the player takes a moment before its position moves again. Time
     * waits for it (up to [HOLD_NANOS]) instead of running ahead and jumping back when it starts.
     */
    private var holdSinceNanos = Long.MIN_VALUE
    private var holdAudioMs = Long.MIN_VALUE

    private fun hold() {
        val pos = audioPositionMs ?: return
        holdAudioMs = pos()
        holdSinceNanos = SystemClock.elapsedRealtimeNanos()
    }
    var rate = 1.0
    var isRunning = false
        private set

    fun start() {
        anchorSongSeconds = now()
        anchorNanos = SystemClock.elapsedRealtimeNanos()
        isRunning = true
        hold()
    }

    fun pause() {
        anchorSongSeconds = now()
        isRunning = false
    }

    fun seek(seconds: Double) {
        anchorSongSeconds = seconds
        anchorNanos = SystemClock.elapsedRealtimeNanos()
        lastAudioMs = Long.MIN_VALUE
        if (isRunning) hold()
    }

    fun now(): Double {
        if (!isRunning) return anchorSongSeconds
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        audioPositionMs?.let { pos ->
            val ms = pos()
            if (holdSinceNanos != Long.MIN_VALUE) {
                if (ms == holdAudioMs && nowNanos - holdSinceNanos < HOLD_NANOS) {
                    // Still waiting for the music to move: time stands at the anchor.
                    anchorNanos = nowNanos
                    return anchorSongSeconds
                }
                holdSinceNanos = Long.MIN_VALUE
                if (ms != holdAudioMs) {
                    lastAudioMs = ms
                    anchorSongSeconds = ms / 1000.0
                    anchorNanos = nowNanos
                    return anchorSongSeconds
                }
            }
            if (ms != lastAudioMs) {
                lastAudioMs = ms
                val interpolated = anchorSongSeconds + (nowNanos - anchorNanos) / 1e9 * rate
                val reported = ms / 1000.0
                // Re-anchor on the reported position unless it would make time jump back a little.
                if (kotlin.math.abs(reported - interpolated) > 0.030 || reported > interpolated) {
                    anchorSongSeconds = reported
                    anchorNanos = nowNanos
                }
            }
        }
        return anchorSongSeconds + (nowNanos - anchorNanos) / 1e9 * rate
    }

    private companion object {
        const val HOLD_NANOS = 300_000_000L
    }
}
