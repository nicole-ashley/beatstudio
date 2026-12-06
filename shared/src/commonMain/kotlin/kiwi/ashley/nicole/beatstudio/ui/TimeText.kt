package kiwi.ashley.nicole.beatstudio.ui

import kiwi.ashley.nicole.beatstudio.core.zeroPadded

/** A song time as minutes and seconds, such as "3:07" (negative times show as 0:00). */
internal fun minutesText(seconds: Double): String {
    val s = seconds.coerceAtLeast(0.0).toInt()
    return "${s / 60}:${zeroPadded((s % 60).toLong(), 2)}"
}
