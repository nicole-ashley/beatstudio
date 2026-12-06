package kiwi.ashley.nicole.beatstudio.core.model

import kiwi.ashley.nicole.beatstudio.core.degrees

/**
 * Swipe directions with their ChartProto values. Diagonals are Deluxe-only.
 * Note the order: 7 is down-right, 8 is down-left.
 */
enum class Swipe(val protoValue: Int, val code: String, val dx: Int, val dy: Int) {
    Up(1, "u", 0, -1),
    Down(2, "d", 0, 1),
    Left(3, "l", -1, 0),
    Right(4, "r", 1, 0),
    UpLeft(5, "ul", -1, -1),
    UpRight(6, "ur", 1, -1),
    DownRight(7, "dr", 1, 1),
    DownLeft(8, "dl", -1, 1);

    val isDiagonal: Boolean get() = dx != 0 && dy != 0

    /** Angle in degrees (0..180) between this direction and a drag of [x], [y] (screen axes: y grows downwards). */
    fun angleTo(x: Float, y: Float): Double {
        val diff = degrees(kotlin.math.atan2(y.toDouble(), x.toDouble()) - kotlin.math.atan2(dy.toDouble(), dx.toDouble()))
        val a = ((diff % 360) + 360) % 360
        return if (a > 180) 360 - a else a
    }

    companion object {
        fun fromProto(value: Int): Swipe? = entries.firstOrNull { it.protoValue == value }
        fun fromCode(code: String): Swipe? = entries.firstOrNull { it.code == code }
    }
}
