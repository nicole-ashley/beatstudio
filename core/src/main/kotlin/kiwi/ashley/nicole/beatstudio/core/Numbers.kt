package kiwi.ashley.nicole.beatstudio.core

/**
 * A number as people and JSON files write it: whole numbers without ".0", otherwise the shortest
 * decimal form, rounded to [maxDecimals] places when given. Never depends on the phone's locale.
 */
fun plainNumber(v: Double, maxDecimals: Int? = null): String {
    val rounded = if (maxDecimals == null || v.isNaN() || v.isInfinite()) v else {
        val scale = Math.pow(10.0, maxDecimals.toDouble())
        Math.round(v * scale) / scale
    }
    return if (rounded == Math.rint(rounded) && kotlin.math.abs(rounded) < 1e15) rounded.toLong().toString() else rounded.toString()
}
