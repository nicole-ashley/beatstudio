package kiwi.ashley.nicole.beatstudio.core.audio

import kotlinx.atomicfu.locks.synchronized
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlin.concurrent.Volatile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What a play head over [audio] sounds like while the paused track is moved by hand, rendered
 * at [outputRate] for an audio output. Two ways to move it:
 *
 * - [drag] (dragging the track): like a tape under a finger. The head follows the dragged
 *   position with a little inertia, so the music plays at the speed the finger moves, forwards
 *   or backwards, and fades when the finger stops. The pitch stays the same at every speed: the
 *   sound is made of short overlapping grains played at normal speed from where the head is,
 *   each placed where it best continues the one before (WSOLA), so slow drags do not sink
 *   below hearing.
 * - [snippet] (moving the scrub bar): short bits of music at normal speed from where the bar
 *   is, one after another, like a CD player searching. Requests that come while a bit plays wait
 *   for it to finish, and only the latest is kept.
 *
 * Control calls may come from any thread; [render] runs on the audio thread.
 */
class ScrubHead(private val audio: ScrubAudio, private val outputRate: Int) {
    private enum class Mode { Idle, Tape, Snippet }

    private val lock = SynchronizedObject()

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

    // Grains: each lasts [grainLength] output samples, a new one starts every [hop], so two
    // always overlap. Periodic Hann windows at half overlap add up to exactly 1.
    private val grainLength = ((GRAIN_SECONDS * outputRate).roundToInt() / 2 * 2).coerceAtLeast(2)
    private val hop = grainLength / 2
    private val window = FloatArray(grainLength) { (0.5 - 0.5 * cos(2 * PI * it / grainLength)).toFloat() }
    /** Where (song seconds) the newer and the older grain start; NaN: none. */
    private var grainNew = Double.NaN
    private var grainOld = Double.NaN
    /** Output samples into the current hop. */
    private var hopIndex = 0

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
                grainNew = Double.NaN
                grainOld = Double.NaN
                hopIndex = 0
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
        // Full level as soon as the tape moves; fades as it stops, silent once still.
        val level = if (stillFor > 0) 0f else min(1.0, abs(speed) / FULL_LEVEL_SPEED).toFloat()
        gain += (level - gain).coerceIn(-gainStep, gainStep)
        if (stillFor > outputRate / 10 && gain <= 0f) {
            mode = Mode.Idle
            return 0f
        }
        if (hopIndex == 0) startGrain()
        val t = hopIndex.toDouble() / outputRate
        var v = 0f
        if (!grainNew.isNaN()) v += window[hopIndex] * audio.sampleAt(grainNew + t)
        if (!grainOld.isNaN()) v += window[hopIndex + hop] * audio.sampleAt(grainOld + t + hop.toDouble() / outputRate)
        if (++hopIndex == hop) hopIndex = 0
        return v * gain
    }

    /**
     * Starts a grain near the head. The older grain is now in its second half, playing on from
     * [continuation]; the new grain starts where the music looks most like that, within
     * [SEARCH_SECONDS] of the head, so the two blend without a beat or a gap.
     */
    private fun startGrain() {
        val previous = grainNew
        grainOld = previous
        grainNew = if (previous.isNaN()) head else bestMatch(head, previous + hop.toDouble() / outputRate)
    }

    private fun bestMatch(around: Double, continuation: Double): Double {
        // Size before samples: the array then holds at least that many (see [ScrubAudio]).
        val size = audio.size
        val samples = audio.samples
        val rate = audio.sampleRate
        val length = (hop.toDouble() / outputRate * rate).toInt()
        val reference = (continuation * rate).roundToInt()
        val centre = (around * rate).roundToInt()
        val reach = (SEARCH_SECONDS * rate).toInt()
        if (reference < 0 || reference + length >= size) return around
        var best = around
        var bestScore = Double.NEGATIVE_INFINITY
        var offset = -reach
        while (offset <= reach) {
            val start = centre + offset
            if (start >= 0 && start + length < size) {
                var dot = 0.0
                var energy = 1.0
                var k = 0
                while (k < length) {
                    val c = samples[start + k].toDouble()
                    dot += c * samples[reference + k]
                    energy += c * c
                    k += MATCH_STRIDE
                }
                val score = dot / sqrt(energy)
                if (score > bestScore) {
                    bestScore = score
                    best = start.toDouble() / rate
                }
            }
            offset++
        }
        return best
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
        const val FOLLOW_SECONDS = 0.03
        /** How fast the tape's speed changes: its inertia. */
        const val SPEED_SMOOTHING_SECONDS = 0.012
        /** Length of each grain of the dragged sound; a new one starts every half of it. */
        const val GRAIN_SECONDS = 0.04
        /** How far from the head a grain may start to continue the one before smoothly. */
        const val SEARCH_SECONDS = 0.008
        /** Every how many samples the grain matching compares (faster, still accurate enough). */
        private const val MATCH_STRIDE = 2
        /** Fastest the tape runs, either way. */
        const val MAX_SPEED = 6.0
        /** Below this speed the tape gets quieter (the pitch stays: only the level falls). */
        const val FULL_LEVEL_SPEED = 0.1
        /** A dragged position this far from the head is a jump, not a drag. */
        const val JUMP_SECONDS = 2.0
        private const val STILL_SPEED = 0.01
        private const val STILL_DISTANCE = 0.001
    }
}
