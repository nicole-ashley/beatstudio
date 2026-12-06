package kiwi.ashley.nicole.beatstudio.testing.contract

import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.SongPlayer
import kiwi.ashley.nicole.beatstudio.platform.SongPlayerFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * What every [SongPlayer] must do, with a generated 3 s WAV. Players may need their own thread
 * (Android's main thread): every call goes through [onPlayerThread].
 */
abstract class SongPlayerContract {
    protected abstract val factory: SongPlayerFactory

    /** Saves [bytes] as a file named [name] the player can open. */
    protected abstract fun file(name: String, bytes: ByteArray): DocRef

    /** Runs [block] on the thread the player is used on, and returns its result. */
    protected abstract fun <T> onPlayerThread(block: () -> T): T

    /** Waits [ms] milliseconds in real time, off the player's thread. */
    protected abstract fun sleep(ms: Long)

    private fun <T> SongPlayer.read(block: SongPlayer.() -> T) = onPlayerThread { block() }

    /** Waits up to 5 s for [condition]. */
    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = TimeSource.Monotonic.markNow() + 5_000.milliseconds
        while (!condition()) {
            check(end.hasNotPassedNow()) { "Timed out waiting for $what" }
            sleep(10)
        }
    }

    private fun withPlayer(test: (SongPlayer) -> Unit) {
        val ref = file("song.wav", TestAudio.toneWav(3.0, 44_100, channels = 2))
        val player = onPlayerThread { factory.open(ref) {} }
        try {
            waitFor("the duration") { player.read { durationMs } != null }
            test(player)
        } finally {
            onPlayerThread { player.release() }
        }
    }

    @Test
    fun knowsTheDurationAndStartsAtZero() = withPlayer { player ->
        assertEquals(3_000.0, player.read { durationMs!! }.toDouble(), 50.0)
        assertEquals(0L, player.read { positionMs })
    }

    @Test
    fun thePositionGrowsWhilePlayingAndStopsWhenPaused() = withPlayer { player ->
        onPlayerThread { player.play() }
        var last = 0L
        val end = TimeSource.Monotonic.markNow() + 600.milliseconds
        while (end.hasNotPassedNow()) {
            val now = player.read { positionMs }
            assertTrue(now >= last, "The position went back from $last to $now")
            last = now
            sleep(20)
        }
        assertTrue(last > 100, "Only $last ms played")
        onPlayerThread { player.pause() }
        val paused = player.read { positionMs }
        sleep(200)
        assertEquals(paused.toDouble(), player.read { positionMs }.toDouble(), 20.0)
    }

    @Test
    fun seekingMovesThePosition() = withPlayer { player ->
        onPlayerThread { player.seekTo(1_500) }
        waitFor("the seek") { kotlin.math.abs(player.read { positionMs } - 1_500) <= 20 }
    }
}
