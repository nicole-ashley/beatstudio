package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.audio.PlaybackClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlaybackClockTest {
    /** A music player on a fake system clock: it starts moving [startupMs] after [play]. */
    private class FakeMusic(private val delayMs: Long, private val startupMs: Long = 0) {
        var nanos = 0L
        private var playerMs = 0L
        private var playingSinceNanos = Long.MIN_VALUE

        fun seek(ms: Long) {
            playerMs = ms
            if (playingSinceNanos != Long.MIN_VALUE) playingSinceNanos = nanos
        }
        fun play() { playingSinceNanos = nanos }
        fun advance(ms: Long) { nanos += ms * 1_000_000 }

        /** The player's own position. */
        fun playerPosition(): Long {
            if (playingSinceNanos == Long.MIN_VALUE) return playerMs
            val ran = (nanos - playingSinceNanos) / 1_000_000 - startupMs
            return playerMs + maxOf(0, ran)
        }

        /** The song time heard now, as the app gives it to the clock. */
        fun heard(): Long = playerPosition() - delayMs

        fun clock() = PlaybackClock(::heard) { nanos }
    }

    /** Song times the clock shows every frame for [ms]. */
    private fun frames(music: FakeMusic, clock: PlaybackClock, ms: Int): List<Double> =
        (0 until ms / 16).map { music.advance(16); clock.now() }

    private fun assertNeverGoesBack(times: List<Double>, from: Double) {
        var last = from
        for (t in times) {
            assertTrue(t >= last - 1e-9, "time went back from $last to $t")
            last = t
        }
    }

    @Test
    fun bluetoothStartWaitsForTheMusicInsteadOfJumpingBack() {
        val music = FakeMusic(delayMs = 250, startupMs = 120)
        val clock = music.clock()
        music.seek(10_000)
        clock.seek(10.0)
        music.play()
        clock.start()
        val times = frames(music, clock, 2_000)
        assertNeverGoesBack(times, 10.0)
        // Until the music at 10 s is heard (startup + delay), the track stays there.
        assertEquals(10.0, times[(300 / 16) - 1], 1e-9)
        // Then it follows what is heard.
        assertEquals(music.heard() / 1000.0, times.last(), 0.020)
    }

    @Test
    fun seekWhilePlayingWaitsForTheMusicToo() {
        val music = FakeMusic(delayMs = 300)
        val clock = music.clock()
        music.play()
        clock.start()
        frames(music, clock, 1_000)
        music.seek(30_000)
        clock.seek(30.0)
        val times = frames(music, clock, 1_500)
        assertNeverGoesBack(times, 30.0)
        assertEquals(music.heard() / 1000.0, times.last(), 0.020)
    }

    @Test
    fun noDelayStartsWithTheMusic() {
        val music = FakeMusic(delayMs = 0)
        val clock = music.clock()
        music.play()
        clock.start()
        val times = frames(music, clock, 500)
        assertNeverGoesBack(times, 0.0)
        assertEquals(music.heard() / 1000.0, times.last(), 0.005)
    }

    @Test
    fun settlesOnTheMusicWhenSlightlyAhead() {
        val music = FakeMusic(delayMs = 0)
        val clock = music.clock()
        music.play()
        clock.start()
        frames(music, clock, 500)
        // The player corrects its position back a little (as when its timestamps start): the clock
        // must not stay ahead of the music.
        music.seek(music.playerPosition() - 20)
        val times = frames(music, clock, 1_000)
        assertNeverGoesBack(times, times.first())
        assertEquals(music.heard() / 1000.0, times.last(), 0.002)
    }

    @Test
    fun onceSettledIgnoresThePlayerWandering() {
        val music = FakeMusic(delayMs = 200)
        val clock = music.clock()
        music.play()
        clock.start()
        frames(music, clock, 3_000)
        val start = clock.now()
        val startNanos = music.nanos
        // The player's position falls 250 ms behind the sound over 10 s, then catches up (as seen
        // over Bluetooth); the sound itself keeps time, so the clock must too.
        var shift = 0L
        val times = (0 until 10_000 / 16).map {
            music.advance(16)
            if (shift < 250) { shift += 1; music.seek(music.playerPosition() - 1) }
            clock.now()
        }
        music.seek(music.playerPosition() + shift)
        val after = frames(music, clock, 1_000)
        assertNeverGoesBack(times + after, start)
        assertEquals(start + (music.nanos - startNanos) / 1e9, after.last(), 0.002)
    }

    @Test
    fun onceSettledStillFollowsABigJump() {
        val music = FakeMusic(delayMs = 0)
        val clock = music.clock()
        music.play()
        clock.start()
        frames(music, clock, 3_000)
        // The music stalls for two seconds (a glitch): the clock must come back to it.
        music.seek(music.playerPosition() - 2_000)
        val times = frames(music, clock, 500)
        assertEquals(music.heard() / 1000.0, times.last(), 0.005)
    }

    @Test
    fun aNewAudioDelayIsFollowedAtOnce() {
        var delayMs = 100L
        val music = FakeMusic(delayMs = 0)
        val clock = PlaybackClock({ music.heard() - delayMs }) { music.nanos }
        music.play()
        clock.start()
        frames(music, clock, 3_000)
        delayMs = 150
        clock.resettle()
        val times = frames(music, clock, 1_000)
        assertEquals((music.heard() - delayMs) / 1000.0, times.last(), 0.005)
    }

    @Test
    fun stuckMusicStopsHoldingAfterAWhile() {
        val music = FakeMusic(delayMs = 0)
        val clock = music.clock()
        clock.start() // The music never plays.
        val times = frames(music, clock, 3_000)
        assertTrue(times.last() > 1.0)
    }

    @Test
    fun withoutMusicRunsOnTheSystemClock() {
        var nanos = 0L
        val clock = PlaybackClock(null) { nanos }
        clock.seek(2.0)
        clock.start()
        nanos += 500_000_000
        assertEquals(2.5, clock.now(), 1e-9)
        clock.pause()
        nanos += 500_000_000
        assertEquals(2.5, clock.now(), 1e-9)
    }
}
