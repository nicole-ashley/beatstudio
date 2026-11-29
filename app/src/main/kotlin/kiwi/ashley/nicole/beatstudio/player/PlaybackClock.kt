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
    var rate = 1.0
    var isRunning = false
        private set

    fun start() {
        anchorSongSeconds = now()
        anchorNanos = SystemClock.elapsedRealtimeNanos()
        isRunning = true
    }

    fun pause() {
        anchorSongSeconds = now()
        isRunning = false
    }

    fun seek(seconds: Double) {
        anchorSongSeconds = seconds
        anchorNanos = SystemClock.elapsedRealtimeNanos()
        lastAudioMs = Long.MIN_VALUE
    }

    fun now(): Double {
        if (!isRunning) return anchorSongSeconds
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        audioPositionMs?.let { pos ->
            val ms = pos()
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
}
