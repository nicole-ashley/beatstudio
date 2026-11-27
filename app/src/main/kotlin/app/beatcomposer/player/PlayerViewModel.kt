package app.beatcomposer.player

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import app.beatcomposer.core.compose.BeatSnap
import app.beatcomposer.core.compose.ChartDraft
import app.beatcomposer.core.compose.ChartEditor
import app.beatcomposer.core.compose.EditTool
import app.beatcomposer.core.compose.EditView
import app.beatcomposer.core.compose.MarkerKind
import app.beatcomposer.core.compose.TapRecorder
import app.beatcomposer.core.compose.TapTempo
import app.beatcomposer.core.compose.TempoEstimate
import app.beatcomposer.core.model.Note
import app.beatcomposer.core.model.NotePoint
import app.beatcomposer.core.model.NoteSize
import app.beatcomposer.core.model.Swipe
import app.beatcomposer.core.moonscraper.MoonscraperWriter
import app.beatcomposer.core.moonscraper.RailMode
import app.beatcomposer.core.moonscraper.SongMeta
import app.beatcomposer.core.play.Cues
import app.beatcomposer.core.audio.Waveform
import app.beatcomposer.core.play.Judgement
import app.beatcomposer.core.play.PlaySession
import app.beatcomposer.core.play.Playfield
import app.beatcomposer.core.play.SongTiming
import app.beatcomposer.export.ExportInput

/** Edit: the manual editor, and playing there only listens. Test: judged play, as in the game. Record: live recording. */
enum class PlayMode { Edit, Test, Record }

class PlayerViewModel(app: Application) : AndroidViewModel(app) {
    private val loader = SongLoader(app)

    var loaded by mutableStateOf<LoadedChart?>(null); private set
    var audioUri by mutableStateOf<Uri?>(null); private set

    /** The music's loudness outline for the scrub bar, or null while it is read (or without music). */
    var waveform by mutableStateOf<Waveform?>(null); private set
    private var waveformJob: Job? = null
    var audioName by mutableStateOf<String?>(null); private set
    /** The music file as picked, before any conversion for playback (used by the export). */
    var audioSourceUri by mutableStateOf<Uri?>(null); private set
    /** True while Beatstar audio is being converted. */
    var audioConverting by mutableStateOf(false); private set
    var bpmText by mutableStateOf("")
    var railMode by mutableStateOf(RailMode.StartLane)
    var error by mutableStateOf<String?>(null)

    // Player state
    var playfield by mutableStateOf<Playfield?>(null); private set
    var session by mutableStateOf<PlaySession?>(null); private set
    var mode by mutableStateOf(PlayMode.Edit); private set
    var isPlaying by mutableStateOf(false); private set
    var songSeconds by mutableDoubleStateOf(0.0); private set
    var audioOffsetMs by mutableIntStateOf(0)
    var scrollScale by mutableDoubleStateOf(2.4)
    var rate by mutableDoubleStateOf(1.0); private set
    var metronome by mutableStateOf(true)
    var hitSounds by mutableStateOf(false)

    // Composer state
    /** The chart being edited. Every change rebuilds [playfield]. */
    var draft by mutableStateOf<ChartDraft?>(null); private set
    var snap by mutableStateOf(BeatSnap.Quarter); private set
    /** Subtracted from recorded touches; raise it if recorded notes land late. */
    var tapLatencyMs by mutableIntStateOf(0); private set
    /** Bumped on every chart edit, so undo buttons and counts refresh. */
    var editVersion by mutableIntStateOf(0); private set
    var message by mutableStateOf<String?>(null)
    private var recorder: TapRecorder? = null
    /** Manual editing while paused in record mode. Not Compose state: read [editVersion] to refresh. */
    var editor: ChartEditor? = null; private set
    var editTool by mutableStateOf(EditTool.Select); private set
    /** Seconds on screen at speed 1.0 in the editor; pinch to change it. Separate from [scrollScale]. */
    var editScale by mutableDoubleStateOf(2.4); private set
    /** While edit mode plays: where it started, to go back there on pause. */
    var previewStart by mutableStateOf<Double?>(null); private set
    /** The editor scrolled without moving the audio; the audio seeks before it plays. */
    private var pendingSeek = false
    private var audioDurationSeconds: Double? = null
    private val tapTempo = TapTempo()
    /** The tempo found by tap tempo so far, or null below 4 taps. */
    var tempoEstimate by mutableStateOf<TempoEstimate?>(null); private set
    var tempoTapCount by mutableIntStateOf(0); private set
    /** How late recent recording touches were against the beat, in ms (null until enough touches). */
    var measuredLatenessMs by mutableStateOf<Int?>(null); private set

    /** Song length for the timeline: the chart or the audio, whichever is longer. */
    val lengthSeconds: Double
        get() = maxOf(playfield?.lengthSeconds ?: 0.0, audioDurationSeconds ?: 0.0)

    /** Bumped every frame so the play field redraws. */
    var frame by mutableIntStateOf(0); private set

    private var player: ExoPlayer? = null
    private var clicks: ClickPlayer? = null
    private var cues: Cues? = null
    private var lastFrameSeconds = 0.0
    private var lastEventCount = 0
    private var clock = PlaybackClock(null)
    private var lastChartUri: Uri? = null

    /** Seconds on screen at speed 1.0 right now: the editor has its own zoom. */
    private val viewScale: Double get() = if (isEditing) editScale else scrollScale

    /** Paused in edit mode: the manual editor takes the touches. */
    val isEditing: Boolean get() = mode == PlayMode.Edit && !isPlaying

    /** Playing in record mode: touches record notes. */
    /** In record mode, Play only listens; the Record button plays and records. */
    var recordArmed by mutableStateOf(false); private set
    val isLiveRecording: Boolean get() = mode == PlayMode.Record && isPlaying && recordArmed

    val bpm: Double? get() = bpmText.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    val canStart: Boolean get() = loaded != null && bpm != null && !audioConverting

    fun openChart(uri: Uri) = guard {
        lastChartUri = uri
        applyLoaded(loader.loadChart(uri, railMode))
    }

    fun openSongFolder(uri: Uri) = guard {
        val song = loader.loadSongFolder(uri)
        applyLoaded(song)
        song.audioBundle?.let { openAudio(it, name = "audio.bundle") }
    }

    fun openInfo(uri: Uri) = guard {
        val info = loader.loadInfo(uri)
        info.bpm?.let { bpmText = formatBpm(it) }
        loaded = loaded?.copy(title = info.title ?: loaded?.title, artist = info.artist ?: loaded?.artist)
    }

    /** Starts a new, empty chart. Set the BPM and the music, then record. */
    fun newChart() {
        lastChartUri = null
        applyLoaded(LoadedChart(ChartDraft.empty(), "New chart", bpm = null, title = "New chart"))
        // A placeholder so the player opens; find the real tempo with tap tempo.
        if (bpm == null) bpmText = "120"
    }

    fun openAudio(uri: Uri, name: String = loader.displayName(uri)) {
        audioUri = null
        waveformJob?.cancel()
        waveform = null
        audioName = name
        audioSourceUri = uri
        audioConverting = true
        viewModelScope.launch {
            try {
                val prepared = withContext(Dispatchers.IO) { loader.prepareAudio(uri) }
                audioUri = prepared
                readWaveform(prepared)
            } catch (e: Exception) {
                audioName = null
                audioSourceUri = null
                error = "Could not read the audio: ${e.message ?: e}"
            } finally {
                audioConverting = false
            }
        }
    }

    /** Reads the waveform in the background. Without one, the scrub bar is a plain slider. */
    private fun readWaveform(uri: Uri) {
        waveformJob?.cancel()
        waveformJob = viewModelScope.launch {
            waveform = try {
                withContext(Dispatchers.Default) { WaveformReader.read(getApplication<Application>(), uri) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
    }

    fun changeRailMode(newMode: RailMode) {
        railMode = newMode
        lastChartUri?.let { uri -> if (loaded?.sourceName?.endsWith(".chart") == true) openChart(uri) }
    }

    private fun applyLoaded(chart: LoadedChart) {
        loaded = chart
        chart.bpm?.let { bpmText = formatBpm(it) }
        chart.offsetSeconds?.let { audioOffsetMs = (it * 1000).toInt() }
        error = null
    }

    private fun formatBpm(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()

    private inline fun guard(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        }
    }

    // --- playback ---

    fun startPlayer() {
        val chart = loaded?.chart ?: return
        val bpm = bpm ?: return
        stopPlayer()
        val timing = SongTiming(bpm, audioOffsetMs / 1000.0)
        draft = ChartDraft(chart)
        recorder = TapRecorder(timing, snap, tapLatencyMs / 1000.0)
        audioDurationSeconds = null
        playfield = Playfield(chart, timing, scrollScale)
        editor = ChartEditor(draft!!, playfield!!.laneCount).apply {
            snap = this@PlayerViewModel.snap
            tool = editTool
        }
        editScale = scrollScale
        previewStart = null
        pendingSeek = false
        session = PlaySession(chart, timing)
        cues = Cues(chart, timing)
        if (clicks == null) clicks = ClickPlayer()
        metronome = audioUri == null
        lastEventCount = 0
        val uri = audioUri
        player = uri?.let {
            buildPlayer().apply {
                setMediaItem(MediaItem.fromUri(it))
                prepare()
            }
        }
        val p = player
        clock = PlaybackClock(p?.let { exo -> { exo.currentPosition } })
        clock.rate = rate
        p?.playbackParameters = PlaybackParameters(rate.toFloat())
        clock.seek(0.0)
        songSeconds = 0.0
    }

    /**
     * MP3 files have no exact seek table, so by default ExoPlayer estimates seek positions from
     * the bitrate and can land a second or more away. Index seeking scans the file once and
     * seeks exactly.
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    private fun buildPlayer(): ExoPlayer {
        val context = getApplication<Application>()
        val extractors = DefaultExtractorsFactory().setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
        return ExoPlayer.Builder(context, DefaultMediaSourceFactory(context, extractors)).build()
    }

    /** Starts judging again from the current position, without moving the music. */
    fun restartJudging() {
        val pf = playfield ?: return
        session = PlaySession(pf.chart, pf.timing)
        lastEventCount = 0
    }

    fun stopPlayer() {
        // Keep the edits for the next time the player opens.
        val d = draft
        if (d != null && d.isDirty) loaded = loaded?.copy(chart = d.toChart(songBeats()))
        draft = null
        editor = null
        previewStart = null
        recorder?.cancelAll()
        player?.release()
        player = null
        isPlaying = false
        playfield = null
        session = null
    }

    fun togglePlay() = if (isPlaying) pause() else play()

    /** The Record button: starts recording from here (playing if needed), or stops it. */
    fun toggleRecording() {
        if (isLiveRecording) {
            pause()
            return
        }
        if (mode != PlayMode.Record) selectMode(PlayMode.Record)
        if (!isPlaying) play()
        recordArmed = true
    }

    fun selectMode(newMode: PlayMode) {
        if (newMode == mode) return
        if (isPlaying) pause()
        editor?.cancel()
        recordArmed = false
        mode = newMode
        if (newMode == PlayMode.Test) restartJudging()
    }

    fun play() {
        if (playfield == null) return
        recordArmed = false
        if (pendingSeek) seekTo(songSeconds)
        editor?.cancel()
        // In edit mode, playing is listening from here: pause comes back.
        if (mode == PlayMode.Edit) previewStart = songSeconds
        player?.play()
        clock.start()
        isPlaying = true
    }

    fun pause() {
        recordArmed = false
        recorder?.cancelAll()
        player?.pause()
        clock.pause()
        isPlaying = false
        // Playing in edit mode goes back to where it started.
        val start = previewStart
        previewStart = null
        if (start != null) seekTo(start)
    }

    /**
     * Scrolls the paused track (in every mode): [units] is how far the finger moved down, in track units
     * (dragging down brings later beats into view). The audio seeks only when it plays.
     */
    fun scrollBy(units: Double) {
        val pf = playfield ?: return
        if (isPlaying) return
        val max = maxOf(lengthSeconds + 10.0, 30.0)
        val t = pf.secondsAtPosition(units, songSeconds).coerceIn(0.0, max)
        clock.seek(t)
        songSeconds = t
        lastFrameSeconds = t
        pendingSeek = true
        // In Test, judging starts again from wherever the scroll stops.
        if (mode == PlayMode.Test) restartJudging()
    }

    /** Pinch zoom in the editor: [factor] above 1 shows more of the song. */
    fun zoomBy(factor: Double) {
        if (!isEditing || factor.isNaN() || factor <= 0) return
        editScale = (editScale * factor).coerceIn(0.4, 12.0)
    }

    fun seekTo(seconds: Double) {
        val s = seconds.coerceAtLeast(0.0)
        recorder?.cancelAll()
        player?.seekTo((s * 1000).toLong())
        pendingSeek = false
        clock.seek(s)
        songSeconds = s
        lastFrameSeconds = s
        // Judging restarts from the new position.
        val pf = playfield ?: return
        session = PlaySession(pf.chart, pf.timing)
        lastEventCount = 0
    }

    fun restart() {
        seekTo(0.0)
    }

    fun changeRate(newRate: Double) {
        rate = newRate
        clock.rate = newRate
        player?.playbackParameters = PlaybackParameters(newRate.toFloat())
    }

    fun changeScrollScale(value: Double) {
        scrollScale = value
        playfield?.approachSecondsPerUnit = value
    }

    fun changeAudioOffset(ms: Int) {
        val pf = playfield ?: run { audioOffsetMs = ms; return }
        retime(pf.timing.bpm, ms)
    }

    /** Changes the tempo and offset of the open chart. Notes keep their beats. */
    private fun retime(bpm: Double, offsetMs: Int) {
        audioOffsetMs = offsetMs
        bpmText = formatBpm(bpm)
        val pf = playfield ?: return
        val timing = SongTiming(bpm, offsetMs / 1000.0)
        recorder?.timing = timing
        playfield = Playfield(pf.chart, timing, scrollScale)
        session = PlaySession(pf.chart, timing)
        cues = Cues(pf.chart, timing)
        lastEventCount = 0
    }

    /** Called once per frame while the player screen is shown. */
    fun onFrame() {
        val t = clock.now()
        songSeconds = t
        if (audioDurationSeconds == null) {
            val d = player?.duration ?: C.TIME_UNSET
            if (d != C.TIME_UNSET && d > 0) {
                audioDurationSeconds = d / 1000.0
                rebuildChart() // a new chart gets its stages from the song length
            }
        }
        // Judge only while the music plays: scrolling a paused track must not count misses.
        if (isPlaying) session?.update(t)
        if (isPlaying) playCues(lastFrameSeconds, t)
        lastFrameSeconds = t
        val pf = playfield
        pf?.approachSecondsPerUnit = viewScale
        if (isPlaying && pf != null && player == null && mode != PlayMode.Record && t > pf.lengthSeconds + 2) pause()
        frame++
    }

    fun now(): Double = clock.now()

    private fun playCues(from: Double, to: Double) {
        val c = clicks ?: return
        val cueFinder = cues ?: return
        if (metronome && cueFinder.beatIn(from, to)) {
            c.play(if (cueFinder.barIn(from, to)) ClickPlayer.Sound.Accent else ClickPlayer.Sound.Tick)
        }
        if (!hitSounds || isLiveRecording) return // recording clicks on each touch instead
        if (mode != PlayMode.Test) {
            if (cueFinder.noteStartsIn(from, to) > 0) c.play(ClickPlayer.Sound.Hit)
        } else {
            // In play mode, sound only the notes the player actually hit.
            val events = session?.events ?: return
            val fresh = events.subList(lastEventCount.coerceAtMost(events.size), events.size)
            if (fresh.any { it.judgement != Judgement.Miss }) c.play(ClickPlayer.Sound.Hit)
            lastEventCount = events.size
        }
    }

    // --- composer ---

    private fun songBeats(): Double? {
        val pf = playfield ?: return null
        return audioDurationSeconds?.let { pf.timing.beatAt(it) }
    }

    /** Rebuilds the play field (and cues) from the draft after an edit. */
    private fun rebuildChart() {
        val d = draft ?: return
        val pf = playfield ?: return
        val chart = d.toChart(songBeats())
        editor?.songBeats = songBeats()
        playfield = Playfield(chart, pf.timing, viewScale)
        cues = Cues(chart, pf.timing)
        editVersion++
    }

    /** One tap tempo tap, on the beat of the music. Starts the music if it is paused. */
    fun tempoTap() {
        if (!isPlaying) {
            tapTempo.reset()
            play()
        }
        tempoEstimate = tapTempo.tap(now() - tapLatencyMs / 1000.0)
        tempoTapCount = tapTempo.tapCount
    }

    fun resetTempoTaps() {
        tapTempo.reset()
        tempoEstimate = null
        tempoTapCount = 0
    }

    /**
     * Uses the tap tempo result as the chart's BPM and audio offset. The offset is the tap phase
     * for the rounded BPM, so the grid lines up with the music where the taps were made.
     */
    fun applyTempoEstimate() {
        val e = tempoEstimate ?: return
        val bpm = TapTempo.roundBpm(e.bpm)
        val offsetMs = Math.round(tapTempo.offsetFor(bpm) * 1000).toInt()
        // Notes already recorded were placed against the music: keep their song time.
        val old = playfield?.timing
        val d = draft
        if (old != null && d != null) {
            val new = SongTiming(bpm, offsetMs / 1000.0)
            d.remapBeats { beat -> new.beatAt(old.secondsAt(beat)) }
            playfield = Playfield(d.toChart(songBeats()), old, scrollScale)
            editVersion++
        }
        editor?.clearSelection()
        retime(bpm, offsetMs)
        resetTempoTaps()
        message = "BPM set to $bpmText"
    }

    fun changeSnap(value: BeatSnap) {
        snap = value
        recorder?.snap = value
        editor?.snap = value
    }

    fun changeTapLatency(ms: Int) {
        tapLatencyMs = ms
        recorder?.latencySeconds = ms / 1000.0
        recorder?.resetCalibration()
        measuredLatenessMs = null
    }

    /** Adds the measured lateness to the tap delay, so later touches land on the beat. */
    fun applyMeasuredLateness() {
        val ms = measuredLatenessMs ?: return
        changeTapLatency((tapLatencyMs + ms).coerceIn(-200, 300))
        message = "Tap delay set to $tapLatencyMs ms"
    }

    fun undo() {
        draft?.undo()
        editor?.sync()
        rebuildChart()
    }

    fun redo() {
        draft?.redo()
        editor?.sync()
        rebuildChart()
    }

    // --- manual editor ---

    /** Touches in the editor, at the current scroll of the play field. */
    private val editView = object : EditView {
        override fun beatAt(position: Double): Double {
            val pf = playfield ?: return 0.0
            return pf.timing.beatAt(pf.secondsAtPosition(position, songSeconds))
        }

        override fun positionOfBeat(beat: Double): Double =
            playfield?.positionOfBeat(beat, songSeconds) ?: 0.0

        override fun noteAt(laneX: Double, position: Double): Note? =
            playfield?.noteNear(laneX, position, songSeconds)

        override fun pointAt(points: List<NotePoint>, laneX: Double, position: Double): Int? =
            playfield?.pointNear(points, laneX, position, songSeconds)
    }

    /** Runs an editor action: rebuilds the chart if it changed, else only refreshes the controls. */
    private inline fun edit(action: (ChartEditor) -> Boolean) {
        val e = editor ?: return
        if (action(e)) rebuildChart() else editVersion++
    }

    fun selectTool(tool: EditTool) {
        editTool = tool
        edit { it.tool = tool; false }
    }

    /** A finger came down in the editor: true if the editor takes the drag (else it scrolls). */
    fun editPress(laneX: Double, position: Double): Boolean {
        val e = editor ?: return false
        val taken = e.press(laneX, position, editView)
        editVersion++
        return taken
    }

    fun editTap(laneX: Double, position: Double) = edit { it.tap(laneX, position, editView) }
    fun editDrag(laneX: Double, position: Double) { editor?.drag(laneX, position, editView) }
    fun editRelease() = edit { it.release() }
    fun editCancel() = edit { it.cancel(); false }
    fun finishRail() = edit { it.finishRail() }
    fun cancelRail() = edit { it.cancelRail(); false }
    fun setSwipe(swipe: Swipe?) = edit { it.setSwipe(swipe) }
    fun setSize(size: NoteSize?) = edit { it.setSize(size) }
    fun deleteSelected() = edit { it.deleteSelected() }
    fun deleteSelectedPoint() = edit { it.deleteSelectedPoint() }
    fun addPointAfterSelected() = edit { it.addPointAfterSelected() }
    fun editLongPress(laneX: Double, position: Double) = edit { it.longPress(laneX, position, editView) }
    fun nudge(steps: Int, lanes: Int) = edit { it.nudge(steps, lanes) }
    fun mirror() = edit { it.mirror() }
    fun copySelection() = edit { it.copy() }
    fun paste() = edit { it.paste(editView) }
    fun createMarker(kind: MarkerKind) = edit { it.createMarker(kind) }
    fun cancelMarker() = edit { it.cancelMarker(); false }
    fun changeMultiplier(delta: Double) = edit { it.changeMultiplier(delta) }
    fun toggleEffect(id: Int) = edit { it.toggleEffect(id) }
    fun deleteMarker() = edit { it.deleteMarker() }

    /**
     * Touch input while recording (the song plays). Paused, the manual editor gets the touches.
     *
     * [laneX] is the lane position (lane n spans n - 0.5 .. n + 0.5).
     */
    fun recordDown(pointer: Long, laneX: Double) {
        if (!isLiveRecording) return
        recorder?.let { r ->
            r.down(pointer, laneX, now())
            measuredLatenessMs = r.measuredLateness?.let { Math.round(it * 1000).toInt() }
        }
        if (hitSounds) clicks?.play(ClickPlayer.Sound.Hit)
    }

    /** The finger moved; sliding into another lane while recording makes a rail. */
    fun recordMove(pointer: Long, laneX: Double) {
        if (isPlaying) recorder?.move(pointer, laneX, now())
    }

    fun recordSwipe(pointer: Long, direction: Swipe) {
        // While recording, the note is finished when the finger lifts (see TapRecorder.flick).
        recorder?.flick(pointer, direction, now())
    }

    fun recordUp(pointer: Long) {
        val note = recorder?.up(pointer, now()) ?: return
        draft?.add(note)
        rebuildChart()
    }

    /** Holds and rails being drawn by fingers still down, for live drawing. */
    fun previewNotes(): List<Note> = if (isPlaying) recorder?.preview(now()).orEmpty() else emptyList()

    /** Lanes with a finger down while recording. */
    val pressedLanes: Set<Int> get() = recorder?.pressedLanes.orEmpty()

    /** Suggested file name for [saveChart]. */
    val saveName: String
        get() = (loaded?.title ?: loaded?.sourceName?.substringBeforeLast('.') ?: "chart")
            .replace(Regex("[\\/:*?\"<>|]"), "_") + ".chart"

    /** Writes the current chart as a Moonscraper .chart file. */
    fun saveChart(uri: Uri) {
        val d = draft ?: return
        val bpm = playfield?.timing?.bpm ?: return
        val chart = d.toChart(songBeats())
        val text = MoonscraperWriter.write(
            chart,
            bpm,
            SongMeta(name = loaded?.title, artist = loaded?.artist, offsetSeconds = audioOffsetMs / 1000.0),
        )
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    requireNotNull(resolver.openOutputStream(uri, "wt")) { "Cannot write the file" }.use {
                        it.write(text.toByteArray())
                    }
                }
                d.markSaved()
                editVersion++
                message = "Saved ${chart.notes.size} notes"
            } catch (e: Exception) {
                message = "Could not save: ${e.message ?: e}"
            }
        }
    }

    /** What the Beatstar export needs, or null without a chart or BPM. Call after [stopPlayer]. */
    fun exportInput(): ExportInput? {
        val l = loaded ?: return null
        val b = bpm ?: return null
        return ExportInput(l.chart, b, audioOffsetMs / 1000.0, l.title, l.artist, audioSourceUri, audioName)
    }

    override fun onCleared() {
        clicks?.release()
        clicks = null
        player?.release()
        player = null
    }
}
