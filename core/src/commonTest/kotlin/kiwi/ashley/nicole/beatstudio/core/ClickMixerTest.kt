package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.audio.ClickMixer
import kiwi.ashley.nicole.beatstudio.core.audio.ClickSound
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ClickMixerTest {
    private val mixer = ClickMixer()
    private val chunkNanos = mixer.chunkFrames * 1_000_000_000L / mixer.sampleRate

    /** The time of frame [n] of a chunk, rounded up so it falls on that frame. */
    private fun frame(n: Int) = (n * 1_000_000_000L + mixer.sampleRate - 1) / mixer.sampleRate

    /** Mixes [chunks] chunks from time 0 and returns the frames. */
    private fun render(chunks: Int): ShortArray {
        val out = ShortArray(chunks * mixer.chunkFrames)
        val chunk = ShortArray(mixer.chunkFrames)
        for (c in 0 until chunks) {
            mixer.mix(c * chunkNanos, chunk)
            chunk.copyInto(out, c * mixer.chunkFrames)
        }
        return out
    }

    private fun firstSound(frames: ShortArray) = frames.indexOfFirst { it.toInt() != 0 }

    @Test
    fun `a click starts on the frame it is scheduled for`() {
        mixer.schedule(3 * chunkNanos + frame(17), ClickSound.Tick)
        val frames = render(20)
        // The tone starts at sin(0) = 0, so its first non-zero sample is the one after.
        assertEquals(3 * mixer.chunkFrames + 18, firstSound(frames))
    }

    @Test
    fun `clicks overlap and the mix is clipped`() {
        repeat(3) { mixer.schedule(chunkNanos, ClickSound.Accent) }
        val frames = render(10)
        assertTrue(frames.any { it == Short.MAX_VALUE } && frames.any { it == Short.MIN_VALUE })
    }

    @Test
    fun `cancelled and already mixed clicks are not played`() {
        mixer.schedule(5 * chunkNanos, ClickSound.Hit)
        mixer.cancelScheduled()
        render(2)
        mixer.schedule(chunkNanos, ClickSound.Hit) // already mixed
        val chunk = ShortArray(mixer.chunkFrames)
        for (c in 2 until 20) {
            mixer.mix(c * chunkNanos, chunk)
            assertTrue(chunk.all { it.toInt() == 0 }, "chunk $c")
        }
    }

    @Test
    fun `play at once starts in the next chunk`() {
        render(2)
        mixer.schedule(0L, ClickSound.Hit)
        val chunk = ShortArray(mixer.chunkFrames)
        mixer.mix(2 * chunkNanos, chunk)
        assertTrue(chunk.any { it.toInt() != 0 })
    }
}
