package kiwi.ashley.nicole.beatstudio.player

import kiwi.ashley.nicole.beatstudio.core.audio.ClickSound
import kiwi.ashley.nicole.beatstudio.core.audio.ScrubAudio
import kiwi.ashley.nicole.beatstudio.testing.FakePcmOutFactory
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlayersTest {
    private val factory = FakePcmOutFactory()

    @Test
    fun clickPlayerPlaysAClickAtItsTime() {
        val player = ClickPlayer(factory) { 0L }
        val out = factory.opened.single()
        assertTrue(out.spec.timed)
        assertEquals(null, out.spec.keepRunningChunks)
        val chunkNanos = out.spec.chunkFrames * 1_000_000_000L / out.spec.sampleRate
        out.heardAtNanos = 1_000_000_000L
        player.schedule(1_000_000_000L + 3 * chunkNanos, ClickSound.Accent)
        val pcm = out.pump(6)
        // The click starts at the first frame of the fourth chunk (its first sample is 0).
        val start = 3 * out.spec.chunkFrames
        assertTrue(pcm.take(start).all { it.toInt() == 0 })
        assertTrue(pcm.drop(start).take(10).any { it.toInt() != 0 })
        player.release()
        assertTrue(out.released)
    }

    @Test
    fun clickPlayerDropsCancelledClicks() {
        val player = ClickPlayer(factory) { 0L }
        val out = factory.opened.single()
        player.schedule(50_000_000L, ClickSound.Tick)
        player.cancelScheduled()
        assertTrue(out.pump(20).all { it.toInt() == 0 })
    }

    @Test
    fun clickPlayerPlaysATouchAtOnce() {
        val player = ClickPlayer(factory) { 0L }
        val out = factory.opened.single()
        out.heardAtNanos = 1_000_000_000L
        player.play(ClickSound.Tick)
        assertTrue(out.pump(1).take(10).any { it.toInt() != 0 })
    }

    @Test
    fun scrubPlayerSleepsUntilTheTrackMoves() {
        val rate = 22050
        val audio = ScrubAudio(ShortArray(rate * 2) { (sin(2 * PI * 300 * it / rate) * 20000).toInt().toShort() }, rate)
        val player = ScrubPlayer(audio, factory)
        val out = factory.opened.single()
        assertTrue(out.spec.music)
        assertEquals(1000, out.spec.keepRunningChunks)
        assertTrue(out.pump(10).all { it.toInt() == 0 })
        assertEquals(0, out.wakes)

        player.snippet(0.5)
        assertEquals(1, out.wakes)
        assertTrue(out.pump(20).any { it.toInt() != 0 })

        // A drag sounds once the finger moves the track on from where the drag started.
        player.drag(1.0)
        assertEquals(2, out.wakes)
        out.pump(2)
        player.drag(1.1)
        assertTrue(out.pump(20).any { it.toInt() != 0 })

        player.stop()
        player.release()
        assertTrue(out.released)
    }

    @Test
    fun timingOffsetSaysWhichWayTheNotesAreOff() {
        assertEquals("12 ms early", timingOffsetText(0.012))
        assertEquals("5 ms late", timingOffsetText(-0.005))
        assertEquals("0 ms late", timingOffsetText(0.0))
    }
}
