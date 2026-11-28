package app.beatcomposer.core.audio

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min

/**
 * What a play head over [audio] sounds like while the paused track is moved by hand, rendered
 * at [outputRate] for an audio output. Two ways to move it:
 *
 * - [drag] (dragging the track): like a tape under a finger. The head follows the dragged
 *   position with a little inertia, so the music plays at the speed the finger moves, forwards
 *   or backwards, higher and faster or lower and slower, and winds down when the finger stops.
 * - [snippet] (moving the scrub bar): short bits of music at normal speed from where the bar
 *   is, one after another, like a CD player searching. Requests that come while a bit plays wait
 *   for it to finish, and only the latest is kept.
 *
 * Control calls may come from any thread; [render] runs on the audio thread.
 */
class ScrubHead(private val audio: ScrubAudio, private val outputRate: Int) {
    private enum class Mode { Idle, Tape, Snippet }

    private val lock = Any()

    // Requests, guarded by [lock].
    private var dragTarget = Double.NaN
    private var dragStarted = false
    private var snippetRequest = Double.NaN
    private var stopRequested = false

    // Audio thread state.
    @Volatile
    private var mode = Mode.Idle
    /** Fading out after [stop]: falls to 0, then the head goes idle. */
    private var stopGain = 1f
    private var stopping = false
    private var head = 0.0
    /** Song seconds per second of output: 1 is normal speed, negative runs backwards. */
    private var speed = 0.0
    private var target = 0.0
    private var gain = 0f
    /** Output samples since the tape last moved audibly (it stops after a while). */
    private var stillFor = 0
    private var snippetDone = 0
    private val snippetLength = (SNIPPET_SECONDS * outputRate).toInt()
    private val fadeLength = (FADE_SECONDS * outputRate).toInt().coerceAtLeast(1)
    private var queuedSnippet = Double.NaN

    private val follow = 1.0 - exp(-1.0 / (SPEED_SMOOTHING_SECONDS * outputRate))
    private val gainStep = 1f / fadeLength

    /** True when nothing is sounding or waiting to sound: the output can stop. */
    val isIdle: Boolean
        get() = synchronized(lock) { mode == Mode.Idle && !dragStarted && snippetRequest.isNaN() }

    /** The track was dragged to [seconds]. The first call of a drag puts the head there. */
    fun drag(seconds: Double) = synchronized(lock) {
        dragTarget = seconds
        dragStarted = true
        stopRequested = false
    }

    /** The scrub bar moved to [seconds]: play a short bit from there. */
    fun snippet(seconds: Double) = synchronized(lock) {
        snippetRequest = seconds
        stopRequested = false
    }

    /** Silence at once (with a short fade), e.g. when the music starts playing. */
    fun stop() = synchronized(lock) {
        dragStarted = false
        dragTarget = Double.NaN
        snippetRequest = Double.NaN
        stopRequested = true
    }

    /** Fills [out] with [count] mono samples (-1..1). */
    fun render(out: FloatArray, count: Int) {
        takeRequests()
        for (i in 0 until count) {
            var v = when (mode) {
                Mode.Idle -> 0f
                Mode.Tape -> tapeSample()
                Mode.Snippet -> snippetSample()
            }
            if (stopping) {
                v *= stopGain
                stopGain -= gainStep
                if (stopGain <= 0f) {
                    stopping = false
                    mode = Mode.Idle
                }
            }
            out[i] = v
        }
    }

    private fun takeRequests() = synchronized(lock) {
        if (stopRequested) {
            stopRequested = false
            queuedSnippet = Double.NaN
            if (mode != Mode.Idle && !stopping) {
                stopping = true
                stopGain = 1f
            }
        }
        val wasStopping = stopping
        if (dragStarted || !snippetRequest.isNaN()) stopping = false
        if (dragStarted) {
            if (mode != Mode.Tape || wasStopping || abs(dragTarget - head) > JUMP_SECONDS) {
                // A new drag (or the track jumped): the tape starts still, where the track is.
                mode = Mode.Tape
                head = dragTarget
                speed = 0.0
                gain = 0f
                queuedSnippet = Double.NaN
            }
            target = dragTarget
            stillFor = 0
            dragStarted = false
        }
        if (!snippetRequest.isNaN()) {
            if (mode == Mode.Snippet && !wasStopping) {
                queuedSnippet = snippetRequest
            } else {
                startSnippet(snippetRequest)
            }
            snippetRequest = Double.NaN
        }
    }

    private fun tapeSample(): Float {
        val wanted = ((target - head) / FOLLOW_SECONDS).coerceIn(-MAX_SPEED, MAX_SPEED)
        speed += (wanted - speed) * follow
        head += speed / outputRate
        if (abs(speed) < STILL_SPEED && abs(target - head) < STILL_DISTANCE) stillFor++ else stillFor = 0
        // Quieter as the tape slows, so a stopping tape fades instead of rumbling; silent once still.
        val level = if (stillFor > 0) 0f else min(1.0, abs(speed) / FULL_LEVEL_SPEED).toFloat()
        gain += (level - gain).coerceIn(-gainStep, gainStep)
        if (stillFor > outputRate / 10 && gain <= 0f) mode = Mode.Idle
        return audio.sampleAt(head) * gain
    }

    private fun startSnippet(seconds: Double) {
        mode = Mode.Snippet
        head = seconds
        snippetDone = 0
    }

    private fun snippetSample(): Float {
        if (snippetDone >= snippetLength) {
            val next = queuedSnippet
            queuedSnippet = Double.NaN
            if (next.isNaN()) {
                mode = Mode.Idle
                return 0f
            }
            startSnippet(next)
        }
        val fade = min(snippetDone, snippetLength - 1 - snippetDone).coerceAtLeast(0)
        val g = min(1f, fade.toFloat() / fadeLength)
        val s = audio.sampleAt(head) * g
        head += 1.0 / outputRate
        snippetDone++
        return s
    }

    companion object {
        /** How long each scrub bar bit plays. */
        const val SNIPPET_SECONDS = 0.12
        /** Fade in and out of each bit, so they do not click. */
        const val FADE_SECONDS = 0.006
        /** The tape catches up with the finger in about this long. */
        const val FOLLOW_SECONDS = 0.06
        /** How fast the tape's speed changes: its inertia. */
        const val SPEED_SMOOTHING_SECONDS = 0.025
        /** Fastest the tape runs, either way. */
        const val MAX_SPEED = 6.0
        /** Below this speed the tape gets quieter. */
        const val FULL_LEVEL_SPEED = 0.25
        /** A dragged position this far from the head is a jump, not a drag. */
        const val JUMP_SECONDS = 2.0
        private const val STILL_SPEED = 0.01
        private const val STILL_DISTANCE = 0.001
    }
}
