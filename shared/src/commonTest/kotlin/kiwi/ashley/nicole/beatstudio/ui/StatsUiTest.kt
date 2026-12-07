package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.dp
import kiwi.ashley.nicole.beatstudio.core.compose.ChartStats
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperConverter
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kiwi.ashley.nicole.beatstudio.core.play.TimingLevel
import kiwi.ashley.nicole.beatstudio.core.play.TimingNote
import kiwi.ashley.nicole.beatstudio.core.play.TimingPassage
import kiwi.ashley.nicole.beatstudio.core.play.TimingReport
import kiwi.ashley.nicole.beatstudio.player.TestCharts
import kiwi.ashley.nicole.beatstudio.testing.screenTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class StatsUiTest {
    @Test
    fun theTimingHereNamesTheNoteOrThePassage() {
        assertEquals("This note: 30 ms late (1 tap)", timingHere(TimingNote(2.0, 1, TimingLevel.Worst, -0.03, 1)))
        assertEquals("This passage: timing OK (5 taps)", timingHere(TimingPassage(0.0, 4.0, TimingLevel.Ok, 0.0, 5)))
        assertEquals("This passage: notes 40 ms early (3 taps)", timingHere(TimingPassage(0.0, 4.0, TimingLevel.Attention, 0.04, 3)))
    }

    /** The test chart, with a double note on beat 1 and a note long after the last stage. */
    private val stats = run {
        val text = TestCharts.BASIC.replace("192 = N 0 0", "192 = N 0 0\n  192 = N 1 0\n  9600 = N 2 0")
        ChartStats.of(MoonscraperConverter.convert(text).chart, SongTiming(120.0, 0.0))
    }

    @Test
    fun theStatisticsSayWhatStandsOut() = screenTest {
        var closed = 0
        show { ChartStatsDialog(stats, Difficulty.Normal, limit = 3.0, onDismiss = { closed++ }) }
        assertTrue(shows("1 double note (two notes at once)"))
        assertTrue(shows("1 note after the last stage end is never played."))
        click("Close")
        assertEquals(1, closed)
    }

    @Test
    fun aPlainChartHasNothingToFlag() = screenTest {
        val plain = ChartStats.of(MoonscraperConverter.convert(TestCharts.BASIC).chart, SongTiming(120.0, 0.0))
        show { ChartStatsDialog(plain, Difficulty.Hard, limit = 3.0, onDismiss = {}) }
        assertFalse(shows("double note", substring = true))
        assertFalse(shows("never played", substring = true))
    }

    @Test
    fun theTimingIsDrawnOverTheBar() = screenTest {
        val report = TimingReport(
            passages = listOf(TimingPassage(0.0, 4.0, TimingLevel.Ok, 0.0, 4), TimingPassage(4.0, 8.0, TimingLevel.Worst, -0.06, 4)),
            notes = listOf(TimingNote(5.0, 1, TimingLevel.Attention, 0.03, 2)),
            overall = 0.0, spread = 0.01, taps = 8,
        )
        show {
            Column {
                TimingBackdrop(report, SongTiming(120.0, 0.0), lengthSeconds = 10.0, Modifier.fillMaxWidth().height(20.dp))
                // An empty song draws nothing.
                TimingBackdrop(report, SongTiming(120.0, 0.0), lengthSeconds = 0.0, Modifier.fillMaxWidth().height(20.dp))
            }
        }
        frame()
    }
}
