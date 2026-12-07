package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kiwi.ashley.nicole.beatstudio.core.audio.WaveformBuilder
import kiwi.ashley.nicole.beatstudio.core.compose.BeatSnap
import kiwi.ashley.nicole.beatstudio.core.compose.ChartDraft
import kiwi.ashley.nicole.beatstudio.core.compose.ChartEditor
import kiwi.ashley.nicole.beatstudio.core.compose.ChartIssue
import kiwi.ashley.nicole.beatstudio.core.compose.EditView
import kiwi.ashley.nicole.beatstudio.core.compose.EditTool
import kiwi.ashley.nicole.beatstudio.core.compose.IssueKind
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.model.EffectEvent
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.NoteSize
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.play.Judgement
import kiwi.ashley.nicole.beatstudio.core.play.PlaySession
import kiwi.ashley.nicole.beatstudio.core.play.Playfield
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kiwi.ashley.nicole.beatstudio.core.play.TimingLevel
import kiwi.ashley.nicole.beatstudio.core.play.TimingNote
import kiwi.ashley.nicole.beatstudio.core.play.TimingPassage
import kiwi.ashley.nicole.beatstudio.testing.FakePlatform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The play field's touch handling, on a 300 x 500 px field (3 lanes of 100 px; the hit line at
 * 410 px, one track unit 410 px), and one pass over every kind of drawing.
 */
@OptIn(ExperimentalTestApi::class)
class PlayfieldCanvasTest {
    private val fake = FakePlatform()
    private val timing = SongTiming(120.0)

    private fun chartOf(vararg notes: Note) = ChartDraft.empty().copy(notes = notes.toList(), sections = listOf(8.0))

    /** The x of the middle of [lane]. */
    private fun x(lane: Int) = (lane - 0.5f) * 100f

    /** The y of track [position] (0 is the hit line, 1 the top). */
    private fun y(position: Double) = (410 - position * 410).toFloat()

    private fun ComposeUiTest.show(
        chart: BeatstarChart,
        songSeconds: Double = 0.0,
        now: () -> Double = { songSeconds },
        session: PlaySession? = null,
        content: @androidx.compose.runtime.Composable (Playfield, Modifier) -> Unit = { pf, m ->
            PlayfieldCanvas(pf, session, { songSeconds }, { 0 }, acceptInput = session != null, now = now, modifier = m)
        },
    ): Playfield {
        val playfield = Playfield(chart, timing, 2.4)
        setContent {
            CompositionLocalProvider(LocalPlatform provides fake.services, LocalDensity provides Density(1f)) {
                content(playfield, Modifier.size(300.dp, 500.dp).testTag(FIELD))
            }
        }
        waitForIdle()
        return playfield
    }

    @Test
    fun aTapInTestIsJudgedInItsLane() = runComposeUiTest {
        val chart = chartOf(Note.Tap(1.0, 1), Note.Tap(1.0, 3))
        val session = PlaySession(chart, timing)
        show(chart, songSeconds = 0.5, session = session)
        onNodeWithTag(FIELD).performTouchInput {
            down(Offset(x(3), 300f))
            up()
        }
        val hit = session.events.single()
        assertEquals(3, hit.lane)
        assertEquals(Judgement.PerfectPlus, hit.judgement)
    }

    @Test
    fun aDragInTestIsASwipe() = runComposeUiTest {
        val chart = chartOf(Note.Tap(1.0, 2, swipe = Swipe.Up))
        val session = PlaySession(chart, timing)
        show(chart, songSeconds = 0.5, session = session)
        onNodeWithTag(FIELD).performTouchInput {
            down(Offset(x(2), 300f))
            moveBy(Offset(0f, -40f))
            up()
        }
        assertEquals(Judgement.PerfectPlus, session.events.single().judgement)
    }

    private class RecordedInput : ComposeInput {
        val calls = mutableListOf<String>()
        override fun down(pointer: Long, laneX: Double, position: Double) { calls += "down ${laneX.r()} ${position.r()}" }
        override fun move(pointer: Long, laneX: Double) { calls += "move ${laneX.r()}" }
        override fun swipe(pointer: Long, direction: Swipe) { calls += "swipe $direction" }
        override fun up(pointer: Long) { calls += "up" }
    }

    private fun ComposeUiTest.showRecording(input: ComposeInput, allowDiagonals: Boolean = true) {
        show(chartOf()) { pf, m ->
            PlayfieldCanvas(pf, null, { 0.0 }, { 0 }, acceptInput = true, now = { 0.0 }, modifier = m, composeInput = input, allowDiagonals = allowDiagonals)
        }
    }

    @Test
    fun recordingGetsTouchesInLaneAndTrackUnits() = runComposeUiTest {
        val input = RecordedInput()
        showRecording(input)
        onNodeWithTag(FIELD).performTouchInput {
            down(Offset(x(2), y(0.5)))
            // Slowly across a lane: a move, no swipe.
            moveBy(Offset(100f, 0f), delayMillis = 300)
            up()
        }
        assertEquals(listOf("down 2.0 0.5", "move 3.0", "up"), input.calls)
    }

    @Test
    fun aQuickFlickWhileRecordingIsASwipe() = runComposeUiTest {
        val input = RecordedInput()
        showRecording(input, allowDiagonals = false)
        onNodeWithTag(FIELD).performTouchInput {
            down(Offset(x(2), y(0.5)))
            // Up and a little right: without diagonals it is straight up.
            moveBy(Offset(30f, -60f), delayMillis = 16)
            up()
        }
        assertEquals(listOf("down 2.0 0.5", "move 2.3", "swipe Up", "up"), input.calls)
    }

    private class EditCalls(private val takes: Boolean) : EditInput {
        val calls = mutableListOf<String>()
        override fun press(laneX: Double, position: Double): Boolean { calls += "press ${laneX.r()} ${position.r()}"; return takes }
        override fun drag(laneX: Double, position: Double) { calls += "drag ${laneX.r()} ${position.r()}" }
        override fun release() { calls += "release" }
        override fun tap(laneX: Double, position: Double) { calls += "tap ${laneX.r()} ${position.r()}" }
        override fun longPress(laneX: Double, position: Double) { calls += "longPress ${laneX.r()} ${position.r()}" }
        override fun cancel() { calls += "cancel" }
        override fun scroll(units: Double) { calls += "scroll" }
        override fun zoom(factor: Double) { calls += "zoom" }
    }

    private fun ComposeUiTest.showEditor(input: EditInput) {
        show(chartOf()) { pf, m ->
            PlayfieldCanvas(pf, null, { 0.0 }, { 0 }, acceptInput = false, now = { 0.0 }, modifier = m, editInput = input)
        }
    }

    @Test
    fun aTouchThatLiftsAtOnceIsATap() = runComposeUiTest {
        val input = EditCalls(takes = false)
        showEditor(input)
        onNodeWithTag(FIELD).performTouchInput {
            down(Offset(x(1), y(0.25)))
            up()
        }
        assertEquals(listOf("press 1.0 0.25", "tap 1.0 0.25"), input.calls)
    }

    @Test
    fun aTakenTouchDragsThenReleases() = runComposeUiTest {
        val input = EditCalls(takes = true)
        showEditor(input)
        onNodeWithTag(FIELD).performTouchInput {
            down(Offset(x(1), y(0.25)))
            moveTo(Offset(x(3), y(0.5)))
            up()
        }
        assertEquals(listOf("press 1.0 0.25", "drag 3.0 0.5", "release"), input.calls)
    }

    @Test
    fun aDragThatIsNotTakenScrolls() = runComposeUiTest {
        val input = EditCalls(takes = false)
        showEditor(input)
        onNodeWithTag(FIELD).performTouchInput {
            down(Offset(x(2), y(0.25)))
            moveBy(Offset(0f, 50f))
            moveBy(Offset(0f, 50f))
            up()
        }
        assertEquals("press 2.0 0.25", input.calls.first())
        assertTrue(input.calls.drop(1).all { it == "scroll" } && input.calls.size > 1, "${input.calls}")
    }

    @Test
    fun aFingerThatStaysDownIsALongPress() = runComposeUiTest {
        val input = EditCalls(takes = true)
        showEditor(input)
        onNodeWithTag(FIELD).performTouchInput { down(Offset(x(2), y(0.5))) }
        mainClock.advanceTimeBy(2_000)
        onNodeWithTag(FIELD).performTouchInput { up() }
        assertEquals(listOf("press 2.0 0.5", "cancel", "longPress 2.0 0.5"), input.calls)
    }

    @Test
    fun twoFingersCancelTheDragThenScrollAndZoom() = runComposeUiTest {
        val input = EditCalls(takes = true)
        showEditor(input)
        onNodeWithTag(FIELD).performTouchInput {
            down(0, Offset(x(1), 200f))
            down(1, Offset(x(3), 200f))
            moveTo(1, Offset(x(3), 260f))
            moveTo(1, Offset(x(3), 300f))
            up(1)
            moveTo(0, Offset(x(1), 220f))
            up(0)
        }
        assertEquals(listOf("press", "cancel"), input.calls.take(2).map { it.substringBefore(' ') })
        assertTrue("scroll" in input.calls)
        assertTrue("zoom" in input.calls)
        assertTrue("release" !in input.calls)
    }

    private val drawnRail = Note.Rail(listOf(NotePoint(5.0, 1), NotePoint(5.5, 2), NotePoint(6.0, 2), NotePoint(6.5, 3)), swipe = Swipe.UpRight)
    private val drawnHold = Note.Hold(NotePoint(2.0, 1), NotePoint(3.0, 1), swipe = Swipe.Down)
    private val drawnTap = Note.Tap(1.5, 2)
    private val drawnChart = chartOf(
        Note.Tap(0.5, 1),
        Note.Tap(1.0, 2, swipe = Swipe.Left),
        Note.Tap(1.0, 3, swipe = Swipe.DownRight, size = NoteSize.entries.last()),
        drawnTap,
        drawnHold,
        Note.Hold(NotePoint(2.0, 3), NotePoint(4.0, 3)),
        Note.Tap(3.0, 2, swipe = Swipe.Right),
        drawnRail,
        Note.Tap(7.0, 1),
        Note.Tap(7.0, 4),
    ).copy(sections = listOf(4.0, 8.0), effects = listOf(EffectEvent(2.0, listOf(1)), EffectEvent(3.0, listOf(999))))

    /**
     * Draws [drawnChart] with judged notes (Perfect+, Perfect, early Great, misses), a held hold
     * whose finger slid off, markers, issues and timing marks; [editor] set up by [setUp] when given.
     */
    private fun ComposeUiTest.drawEverything(setUp: ((ChartEditor) -> Unit)? = null) {
        val chart = drawnChart
        val session = PlaySession(chart, timing)
        session.pointerDown(1, 1.0, 0.25)
        session.pointerUp(1, 0.25)
        session.pointerDown(2, 2.0, 0.5 + 0.07)
        session.pointerUp(2, 0.57)
        session.pointerDown(3, 2.0, 0.75 - 0.12)
        session.pointerUp(3, 0.63)
        session.pointerDown(4, 1.0, 1.0)
        session.pointerMove(4, 2.6, 1.05)
        session.update(1.1)
        val editor = setUp?.let { ChartEditor(ChartDraft(chart), 4).also(it) }
        val waveform = WaveformBuilder().apply { addPcm16(ByteArray(8000) { (it % 7).toByte() }, 0, 8000, 1, 4000) }.build()
        val issues = listOf(
            ChartIssue(IssueKind.Overlap, 2.0, 3.0, drawnHold, "Overlap"),
            ChartIssue(IssueKind.AfterLastStage, 2.0, 2.5, null, "Here"),
        )
        var drawn = false
        show(chart, songSeconds = 1.1) { pf, m ->
            PlayfieldCanvas(
                pf, session, { 1.1 }, { drawn = true; 0 }, acceptInput = false, now = { 1.1 }, modifier = m,
                grid = BeatSnap.Half, barStart = 1, pressedLanes = { setOf(2) }, showPassed = true,
                waveform = waveform, previewNotes = { listOf(Note.Hold(NotePoint(1.0, 1), NotePoint(2.5, 1))) },
                editor = editor, issues = issues, topInset = 20f, bottomInset = 30f,
                showMarkers = true,
                timing = listOf(TimingPassage(0.0, 4.0, TimingLevel.Worst, 0.04, 6), TimingPassage(4.0, 8.0, TimingLevel.Attention, -0.02, 5)),
                timingNotes = listOf(TimingNote(1.0, 2, TimingLevel.Worst, 0.05, 2)),
            )
        }
        assertTrue(drawn)
    }

    // Smoke tests: the drawing pass runs over each case without failing; its pixels are not checked.
    @Test
    fun theGameIsDrawn() = runComposeUiTest { drawEverything() }

    @Test
    fun aRailBeingDrawnIsDrawn() = runComposeUiTest {
        drawEverything { e ->
            e.tool = EditTool.Rail
            e.tap(1.0, 0.9, View())
            e.tap(2.0, 0.95, View())
        }
    }

    @Test
    fun aSelectedHoldIsDrawn() = runComposeUiTest {
        drawEverything { e -> e.tap(1.0, 0.2, View(note = drawnHold)) }
    }

    @Test
    fun aSelectedRailPointIsDrawn() = runComposeUiTest {
        drawEverything { e ->
            e.tap(1.0, 0.5, View(note = drawnRail))
            e.press(2.0, 0.55, View(note = drawnRail, point = 1))
            e.release()
        }
    }

    @Test
    fun aMultiSelectionIsDrawn() = runComposeUiTest {
        drawEverything { e ->
            e.longPress(2.0, 0.15, View(note = drawnTap))
            e.tap(1.0, 0.2, View(note = drawnHold))
        }
    }

    @Test
    fun aRangeBeingChosenIsDrawn() = runComposeUiTest {
        drawEverything { e -> e.startRange(View()) }
    }

    @Test
    fun aMarkerBeingPlacedIsDrawn() = runComposeUiTest {
        drawEverything { e ->
            e.tool = EditTool.Mark
            // Beat 6.5: away from the markers.
            e.tap(1.0, 0.65, View())
        }
    }

    @Test
    fun judgementsAreDrawn() = runComposeUiTest {
        val chart = chartOf(Note.Tap(2.0, 1), Note.Rail(listOf(NotePoint(2.0, 3), NotePoint(3.0, 3))))
        /** A session where the tap at 1 s was touched [error] seconds late (null: missed). */
        fun judged(error: Double?) = PlaySession(chart, timing).apply {
            if (error != null) {
                pointerDown(1, 1.0, 1.0 + error)
                pointerUp(1, 1.0 + error)
            }
            // The rail is held with the finger slid off it.
            pointerDown(2, 3.0, 1.0)
            pointerMove(2, 1.4, 1.05)
            update(1.3)
        }
        val sessions = listOf(0.0, 0.07, -0.12, 0.12, null).map(::judged)
        assertEquals(
            listOf(Judgement.PerfectPlus, Judgement.Perfect, Judgement.Great, Judgement.Great, Judgement.Miss),
            sessions.map { s -> s.events.first { it.noteIndex == 0 }.judgement },
        )
        var session by mutableStateOf(sessions.first())
        var draws = 0
        show(chart) { pf, m ->
            PlayfieldCanvas(pf, session, { 1.3 }, { draws++; 0 }, acceptInput = true, now = { 1.3 }, modifier = m)
        }
        for (s in sessions.drop(1)) {
            session = s
            waitForIdle()
        }
        assertTrue(draws >= sessions.size)
    }

    /** Editor touches in beats (position p is beat p * 10), finding [note] and its [point] anywhere. */
    private class View(private val note: Note? = null, private val point: Int? = null) : EditView {
        override fun beatAt(position: Double) = position * 10
        override fun positionOfBeat(beat: Double) = beat / 10
        override fun noteAt(laneX: Double, position: Double): Note? = note
        override fun pointAt(points: List<NotePoint>, laneX: Double, position: Double): Int? = point
    }

    private companion object {
        const val FIELD = "field"

        fun Double.r() = kotlin.math.round(this * 100) / 100
    }
}
