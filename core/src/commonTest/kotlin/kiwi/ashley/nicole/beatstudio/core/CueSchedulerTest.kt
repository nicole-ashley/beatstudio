package kiwi.ashley.nicole.beatstudio.core

import kiwi.ashley.nicole.beatstudio.core.audio.ClickSound
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.play.ClickOutput
import kiwi.ashley.nicole.beatstudio.core.play.CueOptions
import kiwi.ashley.nicole.beatstudio.core.play.CueScheduler
import kiwi.ashley.nicole.beatstudio.core.play.Cues
import kiwi.ashley.nicole.beatstudio.core.play.HapticKind
import kiwi.ashley.nicole.beatstudio.core.play.HapticOutput
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CueSchedulerTest {
    private class Clicks : ClickOutput {
        val scheduled = mutableListOf<Pair<Long, ClickSound>>()
        var cancels = 0
        override fun schedule(atNanos: Long, sound: ClickSound) { scheduled += atNanos to sound }
        override fun cancelScheduled() { scheduled.clear(); cancels++ }
    }

    private class Haptics : HapticOutput {
        val scheduled = mutableListOf<Triple<Long, HapticKind, Any?>>()
        override fun schedule(atNanos: Long, kind: HapticKind, tag: Any?) { scheduled += Triple(atNanos, kind, tag) }
        override fun cancel(tag: Any) { scheduled.removeAll { it.third === tag } }
        override fun cancelScheduled() { scheduled.clear() }
    }

    // 120 BPM: a beat every 0.5 s, bars every 2 s; notes at 0.5 s (a chord) and 0.75 s.
    private val cues = Cues(
        BeatstarChart(1, "t", listOf(Note.Tap(1.0, 1), Note.Tap(1.0, 2), Note.Tap(1.5, 3)), listOf(4.0), emptyList(), emptyList(), emptyList()),
        SongTiming(120.0),
    )
    private val clicks = Clicks()
    private val haptics = Haptics()
    private var nanos = 1_000_000_000L
    private val scheduler = CueScheduler(clicks, haptics) { nanos }

    private fun options(soundLeadMs: Int = 0) = CueOptions(
        beatSound = true, beatVibration = true, noteSound = true, noteVibration = true, barStart = 0, soundLeadMs = soundLeadMs,
    )

    @Test
    fun `schedules beats and notes ahead at the time they are heard`() {
        scheduler.update(cues, playing = true, now = 0.3, exactNow = { 0.3 }, rate = 1.0, options = options())
        // 0.6 s ahead: the beat at 0.5 s and the notes at 0.5 s (once for the chord) and 0.75 s.
        assertEquals(
            listOf(1_200_000_000L to ClickSound.Tick, 1_200_000_000L to ClickSound.Hit, 1_450_000_000L to ClickSound.Hit),
            clicks.scheduled,
        )
        assertEquals(listOf(HapticKind.Beat, HapticKind.Note, HapticKind.Note), haptics.scheduled.map { it.second })
    }

    @Test
    fun `clicks are played early by the sound lead and slower music spreads them out`() {
        scheduler.update(cues, playing = true, now = 0.3, exactNow = { 0.3 }, rate = 0.5, options = options(soundLeadMs = 100))
        val firstBeat = clicks.scheduled.first { it.second == ClickSound.Tick }
        // The beat at 0.5 s is heard 0.4 s later at half speed; its click is played 100 ms before.
        assertEquals(nanos + 400_000_000L - 100_000_000L, firstBeat.first)
        assertEquals(nanos + 400_000_000L, haptics.scheduled.first { it.second == HapticKind.Beat }.first)
    }

    @Test
    fun `a later frame schedules only what is new and a seek starts again`() {
        scheduler.update(cues, playing = true, now = 0.0, exactNow = { 0.0 }, rate = 1.0, options = options())
        val first = clicks.scheduled.size
        scheduler.update(cues, playing = true, now = 0.1, exactNow = { 0.1 }, rate = 1.0, options = options())
        // 0.6 s to 0.7 s holds no cue.
        assertEquals(first, clicks.scheduled.size)
        scheduler.update(cues, playing = true, now = 1.9, exactNow = { 1.9 }, rate = 1.0, options = options())
        assertTrue(clicks.cancels > 0)
        assertEquals(ClickSound.Accent, clicks.scheduled.first().second)
    }

    @Test
    fun `pausing drops what was scheduled and a played note's vibration can be cancelled`() {
        scheduler.update(cues, playing = true, now = 0.3, exactNow = { 0.3 }, rate = 1.0, options = options())
        scheduler.cancelNoteVibration(0.75)
        assertEquals(listOf(HapticKind.Beat, HapticKind.Note), haptics.scheduled.map { it.second })
        scheduler.update(cues, playing = false, now = 0.3, exactNow = { 0.3 }, rate = 1.0, options = options())
        assertTrue(clicks.scheduled.isEmpty())
        assertTrue(haptics.scheduled.isEmpty())
    }
}
