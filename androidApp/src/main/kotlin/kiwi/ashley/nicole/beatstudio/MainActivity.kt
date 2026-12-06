package kiwi.ashley.nicole.beatstudio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import android.net.Uri
import kiwi.ashley.nicole.beatstudio.export.ExportViewModel
import kiwi.ashley.nicole.beatstudio.online.YouTubeViewModel
import kiwi.ashley.nicole.beatstudio.player.PlayerViewModel
import kiwi.ashley.nicole.beatstudio.ui.AboutScreen
import kiwi.ashley.nicole.beatstudio.ui.BeatstudioTheme
import kiwi.ashley.nicole.beatstudio.ui.AudioDelayScreen
import kiwi.ashley.nicole.beatstudio.ui.BusyDialog
import kiwi.ashley.nicole.beatstudio.ui.ColourEditorScreen
import kiwi.ashley.nicole.beatstudio.ui.EditorSettingsScreen
import kiwi.ashley.nicole.beatstudio.ui.ExportScreen
import kiwi.ashley.nicole.beatstudio.ui.HistoryScreen
import kiwi.ashley.nicole.beatstudio.ui.LoadScreen
import kiwi.ashley.nicole.beatstudio.ui.LoadStep
import kiwi.ashley.nicole.beatstudio.ui.Palette
import kiwi.ashley.nicole.beatstudio.ui.PlayerScreen
import kiwi.ashley.nicole.beatstudio.ui.ProjectScreen
import kiwi.ashley.nicole.beatstudio.ui.TempoScreen
import kiwi.ashley.nicole.beatstudio.ui.UpdateNotice
import kiwi.ashley.nicole.beatstudio.update.AppUpdater
import kiwi.ashley.nicole.beatstudio.ui.YouTubeScreen

/** The app's pages, in the order of the guided flow. */
private enum class Page { Choose, YouTube, Music, Preparing, Tempo, Editor, Project, History, Colours, EditorSettings, AudioDelay, Export, About }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: PlayerViewModel = viewModel()
            // The app's palette follows the open project's colours.
            BeatstudioTheme(vm.songColours) {
                Surface(Modifier.fillMaxSize().background(Palette.backdrop), color = Color.Transparent, contentColor = Palette.onSurface) {
                    Box(Modifier.safeDrawingPadding()) {
                        val exportVm: ExportViewModel = viewModel()
                        val youTubeVm: YouTubeViewModel = viewModel()
                        var page by rememberSaveable { mutableStateOf(Page.Choose) }
                        // The tempo page was opened from the editor's settings (not the load flow).
                        var tempoFromSettings by rememberSaveable { mutableStateOf(false) }
                        // Where Back on the tempo page goes in the load flow.
                        var tempoBackTo by rememberSaveable { mutableStateOf(Page.Choose) }
                        // Where the audio delay calibration returns to.
                        var calibrationBackTo by rememberSaveable { mutableStateOf(Page.EditorSettings) }
                        // The page left under the "Loading" popup while the music of a song folder or project is prepared.
                        var preparingOver by rememberSaveable { mutableStateOf(Page.Choose) }
                        val prepareFrom = { from: Page ->
                            preparingOver = from
                            page = Page.Preparing
                        }
                        val openCalibration = { from: Page ->
                            calibrationBackTo = from
                            page = Page.AudioDelay
                        }

                        /** After the load questions: the tempo page if the tempo is missing, else the editor. */
                        fun openChart(backTo: Page) {
                            vm.startPlayer()
                            if (vm.playfield == null) return
                            // Every song is a project, from the tempo page on.
                            vm.ensureProject()
                            if (vm.needsTempo) {
                                vm.enterTempoPage()
                                tempoFromSettings = false
                                tempoBackTo = backTo
                                page = Page.Tempo
                            } else {
                                page = Page.Editor
                            }
                        }

                        val openExport = {
                            vm.stopPlayer() // keeps the edits in the loaded chart
                            val input = vm.exportInput()
                            if (input != null) {
                                exportVm.start(input)
                                page = Page.Export
                            } else {
                                page = Page.Choose
                            }
                        }

                        // A newer version, found by the check at startup.
                        val updater = remember { AppUpdater.get(applicationContext) }
                        LaunchedEffect(Unit) { updater.checkAtStartup() }
                        UpdateNotice(updater, onInstall = { page = Page.About })

                        // Leaving the app (or the phone locking) writes the open project, editor position included.
                        LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.setStarted(true) }
                        LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
                            vm.setStarted(false)
                            vm.saveProject(force = true)
                        }

                        // A song folder or a project moves on by itself once its music is ready.
                        LaunchedEffect(page, vm.audioConverting) {
                            if (page == Page.Preparing && !vm.audioConverting && vm.error == null && vm.canStart) {
                                openChart(backTo = Page.Choose)
                            }
                        }

                        // After the app was killed, the view model is empty: start again.
                        val current = when {
                            page == Page.Export && exportVm.input == null -> Page.Choose
                            (page == Page.Editor || page == Page.Tempo || page == Page.Project || page == Page.History || page == Page.Colours || page == Page.EditorSettings) && vm.playfield == null -> Page.Choose
                            (page == Page.Music || page == Page.Preparing) && vm.loaded == null -> Page.Choose
                            else -> page
                        }

                        // Preparing the music, or about to move on by itself: the page stays as it was under the popup.
                        // The preparing page shows only when it does not move on (the music could not be read).
                        val waiting = current == Page.Preparing && (vm.audioConverting || (vm.error == null && vm.canStart))
                        val shown = if (waiting) preparingOver else current

                        // Reading a chart, song folder or project: a popup, so the page does not move.
                        if (vm.opening || waiting) BusyDialog("Loading")

                        when (shown) {
                            Page.Choose, Page.Music, Page.Preparing -> LoadScreen(
                                vm,
                                step = when (shown) {
                                    Page.Music -> LoadStep.Music
                                    Page.Preparing -> LoadStep.Preparing
                                    else -> LoadStep.Choose
                                },
                                onAskMusic = { page = Page.Music },
                                onFolderOpened = { prepareFrom(Page.Choose) },
                                onContinue = { openChart(backTo = if (shown == Page.Music) Page.Music else Page.Choose) },
                                onBack = { page = Page.Choose },
                                onSearchYouTube = { page = Page.YouTube },
                                onAbout = { page = Page.About },
                            )
                            Page.YouTube -> YouTubeScreen(
                                youTubeVm,
                                onDownloaded = { video ->
                                    vm.newChartFromSong(
                                        title = video.song.title,
                                        artist = video.song.artist,
                                        music = Uri.fromFile(video.audio),
                                        musicName = video.audio.name,
                                        cover = video.cover?.let(Uri::fromFile),
                                    )
                                    // Like a song folder: wait for the music, then the tempo page.
                                    prepareFrom(Page.YouTube)
                                },
                                onBack = { page = Page.Choose },
                            )
                            Page.Tempo -> TempoScreen(
                                vm,
                                fromSettings = tempoFromSettings,
                                onDone = {
                                    vm.leaveTempoPage(confirmed = true)
                                    page = Page.Editor
                                },
                                onBack = {
                                    if (tempoFromSettings) {
                                        vm.leaveTempoPage(confirmed = true)
                                        page = Page.Editor
                                    } else {
                                        vm.leaveTempoPage(confirmed = false)
                                        vm.stopPlayer()
                                        page = tempoBackTo
                                    }
                                },
                                onCalibrate = { openCalibration(Page.Tempo) },
                            )
                            Page.Editor -> PlayerScreen(
                                vm,
                                onBack = {
                                    vm.stopPlayer()
                                    page = Page.Choose
                                },
                                onExport = openExport,
                                onOpenProject = {
                                    if (vm.isPlaying) vm.pause()
                                    page = Page.Project
                                },
                                onOpenSettings = {
                                    if (vm.isPlaying) vm.pause()
                                    page = Page.EditorSettings
                                },
                            )
                            Page.Project -> ProjectScreen(
                                vm,
                                onBack = { page = Page.Editor },
                                onOpenTempo = {
                                    vm.enterTempoPage()
                                    tempoFromSettings = true
                                    page = Page.Tempo
                                },
                                onOpenHistory = { page = Page.History },
                                onOpenColours = { page = Page.Colours },
                            )
                            Page.About -> AboutScreen(onBack = { page = Page.Choose })
                            Page.Colours -> ColourEditorScreen(vm, onBack = { page = Page.Project })
                            Page.EditorSettings -> EditorSettingsScreen(
                                vm,
                                onBack = { page = Page.Editor },
                                onCalibrate = { openCalibration(Page.EditorSettings) },
                            )
                            Page.AudioDelay -> AudioDelayScreen(vm, onDone = { page = calibrationBackTo })
                            Page.History -> HistoryScreen(
                                vm,
                                onBack = { page = Page.Project },
                                onRestored = { page = Page.Editor },
                            )
                            Page.Export -> ExportScreen(
                                exportVm,
                                onBack = { openChart(backTo = Page.Choose) },
                                onEditProject = {
                                    openChart(backTo = Page.Choose)
                                    if (page == Page.Editor) page = Page.Project
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
