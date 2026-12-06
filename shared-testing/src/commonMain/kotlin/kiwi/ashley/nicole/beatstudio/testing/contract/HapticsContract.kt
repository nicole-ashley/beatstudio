package kiwi.ashley.nicole.beatstudio.testing.contract

import kiwi.ashley.nicole.beatstudio.core.play.HapticKind
import kiwi.ashley.nicole.beatstudio.platform.Haptics
import kotlin.test.Test

/**
 * What every [Haptics] must do: scheduling, cancelling and releasing never fail, with or without a
 * vibrator. (How strong a vibration is cannot be measured.)
 */
abstract class HapticsContract {
    /** A new [Haptics]. */
    protected abstract fun open(): Haptics

    /** The clock vibrations are scheduled on, in nanoseconds. */
    protected abstract fun nanoTime(): Long

    @Test
    fun schedulingAndCancellingNeverFail() {
        val haptics = open()
        try {
            val now = nanoTime()
            val tag = Any()
            for ((i, kind) in HapticKind.entries.withIndex()) haptics.schedule(now + (i + 1) * 50_000_000L, kind)
            haptics.schedule(now + 400_000_000L, HapticKind.entries.first(), tag)
            haptics.cancel(tag)
            haptics.cancel(Any())
            haptics.cancelScheduled()
            haptics.now(HapticKind.entries.last())
            // A time already past.
            haptics.schedule(now - 1_000_000_000L, HapticKind.entries.first())
        } finally {
            haptics.release()
        }
    }

    @Test
    fun releasingTwiceIsFine() {
        val haptics = open()
        haptics.release()
        haptics.release()
    }
}
