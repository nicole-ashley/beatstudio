package kiwi.ashley.nicole.beatstudio.player

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Short, light vibrations for feeling the rhythm: a metronome beat, a stronger one on the first
 * beat of a bar, and a note. They are scheduled for an exact time ([System.nanoTime]), like the
 * clicks of [ClickPlayer], on a thread of their own so a busy frame does not make them late.
 */
class Buzzer(context: Context) {
    enum class Kind { Beat, Accent, Note }

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }?.takeIf { it.hasVibrator() }

    private val effects: Map<Kind, VibrationEffect> = vibrator?.let { v -> Kind.entries.associateWith { effect(v, it) } } ?: emptyMap()

    private val thread = HandlerThread("buzzer").apply { start() }
    private val handler = Handler(thread.looper)

    /**
     * Vibrates so that it is felt at [atNanos] ([System.nanoTime]). Times already past are dropped.
     * Rescheduling after [cancelScheduled] starts from the current time, so nothing is doubled.
     * [tag] lets [cancel] drop this one vibration.
     */
    fun schedule(atNanos: Long, kind: Kind, tag: Any = UNTAGGED) {
        val v = vibrator ?: return
        val effect = effects[kind] ?: return
        val now = System.nanoTime()
        if (atNanos < now - LATE_NANOS) return
        val uptime = SystemClock.uptimeMillis() + (atNanos - now) / 1_000_000L
        handler.postAtTime({ v.vibrate(effect) }, tag, uptime)
    }

    /** Vibrates now. */
    fun now(kind: Kind) = schedule(System.nanoTime(), kind)

    /** Drops the vibration scheduled with [tag], if it has not been felt yet. */
    fun cancel(tag: Any) {
        handler.removeCallbacksAndMessages(tag)
    }

    /** Drops the vibrations scheduled ahead (on pause, seek, or a change of what to play). */
    fun cancelScheduled() {
        handler.removeCallbacksAndMessages(null)
    }

    fun release() {
        cancelScheduled()
        thread.quitSafely()
    }

    private companion object {
        /** A vibration up to this late still plays (the frame that scheduled it ran a little behind). */
        const val LATE_NANOS = 15_000_000L

        /** The tag of vibrations scheduled without one. */
        val UNTAGGED = Any()

        fun effect(v: Vibrator, kind: Kind): VibrationEffect {
            // The lightest effect the phone has: a crisp "tick" primitive, scaled down.
            if (Build.VERSION.SDK_INT >= 30) {
                val primitive = if (kind == Kind.Note) VibrationEffect.Composition.PRIMITIVE_CLICK else VibrationEffect.Composition.PRIMITIVE_TICK
                if (v.areAllPrimitivesSupported(primitive)) {
                    val scale = when (kind) {
                        Kind.Beat -> 0.55f
                        Kind.Accent -> 1f
                        Kind.Note -> 0.4f
                    }
                    return VibrationEffect.startComposition().addPrimitive(primitive, scale).compose()
                }
            }
            if (Build.VERSION.SDK_INT >= 29) {
                return VibrationEffect.createPredefined(
                    if (kind == Kind.Accent) VibrationEffect.EFFECT_CLICK else VibrationEffect.EFFECT_TICK,
                )
            }
            val ms = if (kind == Kind.Accent) 18L else 12L
            val amplitude = if (!v.hasAmplitudeControl()) VibrationEffect.DEFAULT_AMPLITUDE else if (kind == Kind.Accent) 140 else 80
            return VibrationEffect.createOneShot(ms, amplitude)
        }
    }
}
