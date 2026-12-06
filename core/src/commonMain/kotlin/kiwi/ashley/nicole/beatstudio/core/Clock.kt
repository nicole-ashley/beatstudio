package kiwi.ashley.nicole.beatstudio.core

import kotlin.time.TimeSource

private val origin = TimeSource.Monotonic.markNow()

/**
 * Nanoseconds on a monotonic clock, for measuring time between two calls. The zero point is
 * arbitrary: compare only with other values from this function.
 */
fun monotonicNanos(): Long = origin.elapsedNow().inWholeNanoseconds

/** The wall clock: milliseconds since 1970-01-01 UTC (the common-code `System.currentTimeMillis()`). */
fun wallClockMillis(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()
