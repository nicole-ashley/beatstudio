package kiwi.ashley.nicole.beatstudio.core.audio

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/** A value watched over time: the latest one, and the lowest and highest since the start. */
data class Spread(val now: Double, val low: Double, val high: Double)

/** Builds a [Spread] from the values added since the last [reset]. Not thread-safe. */
class SpreadTracker {
    var spread: Spread? = null
        private set

    fun add(v: Double) {
        val s = spread
        spread = if (s == null) Spread(v, v, v) else Spread(v, minOf(s.low, v), maxOf(s.high, v))
    }

    fun reset() {
        spread = null
    }
}

/**
 * The output delay the phone reports while an output plays: how far ahead of now each chunk is
 * heard, from the platform's timestamps (with Bluetooth, they include the headset's delay when the
 * phone knows it). [record] runs on the output's thread for every chunk. The chunks queued in front
 * of one add up to a few chunks, so each window of [windowNanos] keeps the shortest delay seen in
 * it, and [spread] follows these, in ms. A change shows that the phone saw the delay change.
 */
class OutputDelayMeter(private val windowNanos: Long = 1_000_000_000L) {
    private val lock = SynchronizedObject()
    private val tracker = SpreadTracker()
    private var windowStartNanos = NONE
    private var windowMinNanos = Long.MAX_VALUE

    /** A chunk rendered at [nowNanos] will be heard at [heardAtNanos]. */
    fun record(nowNanos: Long, heardAtNanos: Long) = synchronized(lock) {
        if (windowStartNanos == NONE) windowStartNanos = nowNanos
        windowMinNanos = minOf(windowMinNanos, heardAtNanos - nowNanos)
        if (nowNanos - windowStartNanos >= windowNanos) {
            tracker.add(windowMinNanos / 1e6)
            windowStartNanos = nowNanos
            windowMinNanos = Long.MAX_VALUE
        }
    }

    /** The delay over each full window since the last [reset], in ms; null until the first. */
    val spread: Spread? get() = synchronized(lock) { tracker.spread }

    fun reset() = synchronized(lock) {
        tracker.reset()
        windowStartNanos = NONE
        windowMinNanos = Long.MAX_VALUE
    }

    private companion object {
        const val NONE = Long.MIN_VALUE
    }
}
