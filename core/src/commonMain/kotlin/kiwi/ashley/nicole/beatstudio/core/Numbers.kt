package kiwi.ashley.nicole.beatstudio.core

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToLong

/**
 * A number as people and JSON files write it: whole numbers without ".0", otherwise the shortest
 * decimal form, rounded to [maxDecimals] places when given. Never depends on the phone's locale.
 */
fun plainNumber(v: Double, maxDecimals: Int? = null): String {
    val rounded = if (maxDecimals == null || v.isNaN() || v.isInfinite()) v else {
        val scale = 10.0.pow(maxDecimals)
        (v * scale).roundToLong() / scale
    }
    return if (rounded == round(rounded) && abs(rounded) < 1e15) rounded.toLong().toString() else rounded.toString()
}

/**
 * [v] with exactly [decimals] digits after the point, as Java's `"%.Nf"` with `Locale.ROOT` writes it:
 * the shortest decimal form of the double, rounded half up. Common code has no `String.format`.
 */
fun fixed(v: Double, decimals: Int): String {
    require(decimals >= 0) { "decimals < 0" }
    if (v.isNaN()) return "NaN"
    if (v.isInfinite()) return if (v > 0) "Infinity" else "-Infinity"
    val negative = v < 0 || (v == 0.0 && 1.0 / v < 0)
    // The shortest decimal form, split into its digits and the position of the point.
    val text = abs(v).toString()
    val e = text.indexOfFirst { it == 'E' || it == 'e' }
    val mantissa = if (e < 0) text else text.substring(0, e)
    val exponent = if (e < 0) 0 else text.substring(e + 1).toInt()
    val dot = mantissa.indexOf('.').let { if (it < 0) mantissa.length else it }
    val digits = mantissa.replace(".", "")
    val point = dot + exponent
    // All the digits, padded with zeros so that the point falls after intLength of them.
    val padded = when {
        point <= 0 -> "0".repeat(-point + 1) + digits
        point >= digits.length -> digits + "0".repeat(point - digits.length)
        else -> digits
    }
    val intLength = if (point <= 0) 1 else point
    val wanted = intLength + decimals
    val kept = StringBuilder(padded.padEnd(wanted, '0').substring(0, wanted))
    if (padded.length > wanted && padded[wanted] >= '5') {
        var i = kept.length - 1
        while (i >= 0 && kept[i] == '9') kept[i--] = '0'
        if (i >= 0) kept[i] = kept[i] + 1 else kept.insert(0, '1')
    }
    val carry = kept.length - wanted
    var whole = kept.substring(0, intLength + carry).trimStart('0').ifEmpty { "0" }
    val fraction = kept.substring(intLength + carry)
    if (negative) whole = "-$whole"
    return if (decimals == 0) whole else "$whole.$fraction"
}

/** [v] in lower-case hexadecimal, at least [digits] long, as `"%0Nx"` writes it. */
fun hex(v: Int, digits: Int = 1): String = v.toUInt().toString(16).padStart(digits, '0')

/** [v] in lower-case hexadecimal, as `"%0Nx"` writes it. */
fun hex(v: Long, digits: Int = 1): String = v.toULong().toString(16).padStart(digits, '0')

/** [radians] in degrees, computed as `Math.toDegrees` does. */
fun degrees(radians: Double): Double = radians * RADIANS_TO_DEGREES

/** [degrees] in radians, computed as `Math.toRadians` does. */
fun radians(degrees: Double): Double = degrees * DEGREES_TO_RADIANS

/** [v] with a comma between each group of three digits, as `"%,d"` writes it in English. */
fun grouped(v: Long): String {
    val digits = v.toString().removePrefix("-")
    val text = digits.reversed().chunked(3).joinToString(",").reversed()
    return if (v < 0) "-$text" else text
}

/** [v] padded with zeros to [digits] long, as `"%0Nd"` writes it. */
fun zeroPadded(v: Long, digits: Int): String =
    if (v < 0) "-" + v.toString().removePrefix("-").padStart(digits - 1, '0') else v.toString().padStart(digits, '0')

private const val RADIANS_TO_DEGREES = 57.29577951308232
private const val DEGREES_TO_RADIANS = 0.017453292519943295
