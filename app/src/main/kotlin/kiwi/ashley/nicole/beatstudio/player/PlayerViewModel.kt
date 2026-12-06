package kiwi.ashley.nicole.beatstudio.player

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kiwi.ashley.nicole.beatstudio.core.plainNumber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import kiwi.ashley.nicole.beatstudio.core.compose.BeatSnap
import kiwi.ashley.nicole.beatstudio.core.compose.ChartDraft
import kiwi.ashley.nicole.beatstudio.core.compose.ChartEditor
import kiwi.ashley.nicole.beatstudio.core.compose.ChartOffset
import kiwi.ashley.nicole.beatstudio.core.compose.EditTool
import kiwi.ashley.nicole.beatstudio.core.compose.EditView
import kiwi.ashley.nicole.beatstudio.core.compose.MarkerKind
import kiwi.ashley.nicole.beatstudio.core.compose.TapRecorder
import kiwi.ashley.nicole.beatstudio.core.compose.TapTempo
import kiwi.ashley.nicole.beatstudio.core.compose.TempoEdits
import kiwi.ashley.nicole.beatstudio.core.compose.TempoEstimate
import kiwi.ashley.nicole.beatstudio.core.model.Note
import kiwi.ashley.nicole.beatstudio.core.online.VideoTitles
import kiwi.ashley.nicole.beatstudio.core.model.NotePoint
import kiwi.ashley.nicole.beatstudio.core.model.NoteSize
import kiwi.ashley.nicole.beatstudio.core.model.Swipe
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperCompatibility
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperIssue
import kiwi.ashley.nicole.beatstudio.core.moonscraper.MoonscraperWriter
import kiwi.ashley.nicole.beatstudio.core.moonscraper.RailMode
import kiwi.ashley.nicole.beatstudio.core.moonscraper.SongMeta
import kiwi.ashley.nicole.beatstudio.core.play.Cues
import kiwi.ashley.nicole.beatstudio.core.audio.BeatAlign
import kiwi.ashley.nicole.beatstudio.core.audio.ClockDrift
import kiwi.ashley.nicole.beatstudio.core.audio.PlaybackClock
import kiwi.ashley.nicole.beatstudio.core.audio.ScrubAudio
import kiwi.ashley.nicole.beatstudio.core.audio.TempoDetection
import kiwi.ashley.nicole.beatstudio.core.audio.Waveform
import kiwi.ashley.nicole.beatstudio.core.compose.ChartCheck
import kiwi.ashley.nicole.beatstudio.core.compose.ChartStats
import kiwi.ashley.nicole.beatstudio.core.compose.CheckLimits
import kiwi.ashley.nicole.beatstudio.core.compose.ChartIssue
import kiwi.ashley.nicole.beatstudio.core.play.Judgement
import kiwi.ashley.nicole.beatstudio.core.model.Difficulty
import kiwi.ashley.nicole.beatstudio.core.model.BeatstarChart
import kiwi.ashley.nicole.beatstudio.core.export.SongDetails
import kiwi.ashley.nicole.beatstudio.core.export.SongColours
import kiwi.ashley.nicole.beatstudio.core.export.SongExport
import kiwi.ashley.nicole.beatstudio.core.export.SongSettings
import kiwi.ashley.nicole.beatstudio.core.play.GameScore
import kiwi.ashley.nicole.beatstudio.core.play.PlaySession
import kiwi.ashley.nicole.beatstudio.core.play.Playfield
import kiwi.ashley.nicole.beatstudio.core.play.SongTiming
import kiwi.ashley.nicole.beatstudio.core.play.TempoChange
import kiwi.ashley.nicole.beatstudio.core.play.TapTimings
import kiwi.ashley.nicole.beatstudio.core.play.TimingLevel
import kiwi.ashley.nicole.beatstudio.core.play.TimingFinding
import kiwi.ashley.nicole.beatstudio.ui.timingOffsetText
import kiwi.ashley.nicole.beatstudio.core.play.TimingNote
import kiwi.ashley.nicole.beatstudio.core.play.TimingPassage
import kiwi.ashley.nicole.beatstudio.core.play.TimingReport
import kotlin.math.roundToInt
import kiwi.ashley.nicole.beatstudio.core.project.EditorState
import kiwi.ashley.nicole.beatstudio.core.project.ProjectFile
import kiwi.ashley.nicole.beatstudio.core.project.ProjectHistory
import kiwi.ashley.nicole.beatstudio.core.project.ProjectSettings
import kiwi.ashley.nicole.beatstudio.core.project.ProjectVersion
import kiwi.ashley.nicole.beatstudio.core.project.VersionKind
import kiwi.ashley.nicole.beatstudio.export.ExportInput
import kiwi.ashley.nicole.beatstudio.project.OpenedProject
import kiwi.ashley.nicole.beatstudio.project.ProjectEntry
import kiwi.ashley.nicole.beatstudio.project.ProjectStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Edit: the manual editor, and playing there only listens. Test: judged play, as in the game. Record: live recording. */
enum class PlayMode { Edit, Test, Record }

/** Where an unconfirmed tempo ([PlayerViewModel.needsTempo]) came from, for the tempo page's notice. */
enum class TempoSource { Placeholder, Detected, Tapped, Typed }

class PlayerViewModel(app: Application) : AndroidViewModel(app) {
    private val loader = SongLoader(app)

    var loaded by mutableStateOf<LoadedChart?>(null); private set
    var audioUri by mutableStateOf<Uri?>(null); private set

    /** The music's loudness outline for the scrub bar, or null while it is read (or without music). */
    var waveform by mutableStateOf<Waveform?>(null); private set
    private var waveformJob: Job? = null
    /** True while the music is converted or its waveform is read: the bars show a loading indicator. */
    var waveformLoading by mutableStateOf(false); private set
    var audioName by mutableStateOf<String?>(null); private set
    /** The music file as picked, before any conversion for playback (used by the export). */
    var audioSourceUri by mutableStateOf<Uri?>(null); private set
    /** True while Beatstar audio is being converted. */
    var audioConverting by mutableStateOf(false); private set
    /** The first BPM, as text. */
    var bpmText by mutableStateOf("")
        private set
    /** Tempo changes after beat 0; chart beats follow them (they are flattened for the game). */
    var tempoChanges by mutableStateOf<List<TempoChange>>(emptyList()); private set
    /** The whole beat (0 to 3) the bars start on: the metronome's accent and the bar lines. */
    var barStartBeat by mutableIntStateOf(0); private set
    /**
     * True when the chart came without a tempo or an offset (a new chart, a chart.bundle alone):
     * the tempo page opens first, and [bpmText] is only a placeholder until it is set.
     */
    var needsTempo by mutableStateOf(false); private set
    /** Where the first tempo came from while [needsTempo]: the placeholder until it is detected, tapped or typed (or read from info.json). */
    var tempoSource by mutableStateOf(TempoSource.Placeholder); private set
    /** On the tempo page: tempo edits move notes with their song time instead of their beat. */
    var notesKeepTime by mutableStateOf(false)
    /** The tempo page is open: tap tempo starts the music, and it plays on past the chart's end. */
    private var onTempoPage = false
    /** The editor's position while the tempo page is open: the tempo page has its own. */
    private var editorSeconds: Double? = null
    /** Where the tempo page was left, for the next time it opens (the song's start at first). */
    private var tempoPageSeconds = 0.0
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
    /** The metronome clicks (see [vibrateMetronome] for its vibration; both can be on). */
    var metronome by mutableStateOf(false)
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    /** Notes play a hit sound (see [vibrateNotes] for their vibration; both can be on). */
    var hitSounds by mutableStateOf(false)
    /** The metronome vibrates on each beat, stronger on the first of a bar (see [Buzzer]). */
    var vibrateMetronome by mutableStateOf(prefs.getBoolean(PREF_VIBRATE_METRONOME, false)); private set
    /**
     * A short vibration as each note reaches the hit line: when its lane flashes, or when it is due
     * in Test. In Test each hit also vibrates, and a Perfect+ hit drops its note's own vibration.
     */
    var vibrateNotes by mutableStateOf(prefs.getBoolean(PREF_VIBRATE_NOTES, true)); private set
    /** Moving the paused track or the scrub bar plays the music under it (see [ScrubPlayer]). */
    var scrubSound by mutableStateOf(prefs.getBoolean(PREF_SCRUB_SOUND, true)); private set
    /** Shows what the phone reports about audio sync over the track (see [syncDiagnostics]). */
    var showSyncDiagnostics by mutableStateOf(prefs.getBoolean(PREF_SYNC_DIAGNOSTICS, false)); private set
    /** The music position against the system clock while it plays (see [syncDiagnostics]). */
    private val musicDrift = ClockDrift()
    private var scrubber: ScrubPlayer? = null
    private var scrubAudio: ScrubAudio? = null

    // Composer state
    /** The chart being edited. Every change rebuilds [playfield]. */
    var draft by mutableStateOf<ChartDraft?>(null); private set
    var snap by mutableStateOf(BeatSnap.Quarter); private set
    /** The audio output in use; the audio delay is kept for each one. */
    private val audioOutput = AudioOutput(app) { onOutputChanged() }
    var outputDevice by mutableStateOf(audioOutput.current); private set
    /**
     * How long sound takes to be heard on [outputDevice] beyond what the phone reports, in ms
     * (longer with Bluetooth). The song clock runs this much behind the music player, so the
     * track, vibrations and touches follow what is heard, and clicks play this much earlier.
     * Set by ear on the calibration page. Kept per output device, for the whole app.
     */
    var audioDelayMs by mutableIntStateOf(prefs.getInt(audioDelayKey(outputDevice), 0)); private set
    /** [outputDevice] has an audio delay set (by calibration or by hand). */
    var audioDelaySet by mutableStateOf(prefs.contains(audioDelayKey(outputDevice))); private set
    /** How late touches arrive after the beat they were meant for, in ms (see [tapNow]). For the whole app. */
    var tapDelayMs by mutableIntStateOf(prefs.getInt(PREF_TAP_DELAY, 0)); private set
    /** Bumped on every chart edit, so undo buttons and counts refresh. */
    var editVersion by mutableIntStateOf(0); private set
    var message by mutableStateOf<String?>(null)
    private var recorder: TapRecorder? = null
    /** Manual editing while paused in record mode. Not Compose state: read [editVersion] to refresh. */
    var editor: ChartEditor? = null; private set
    var editTool by mutableStateOf(EditTool.Select); private set
    /** Problems in the chart (see [ChartCheck]), checked again after every change. */
    var issues by mutableStateOf<List<ChartIssue>>(emptyList()); private set
    /** Notes per stage and density (see [ChartStats]), counted again with [issues]. */
    var stats by mutableStateOf<ChartStats?>(null); private set
    /** How late each tap was in Test, over every run since the chart was opened (see [TapTimings]). */
    private val tapTimings = TapTimings()
    /** Passages where the notes look off the music, from the taps in Test; null until there are enough. */
    var timingReport by mutableStateOf<TimingReport?>(null); private set
    /** Seconds on screen at speed 1.0 in the editor; pinch to change it. Separate from [scrollScale]. */
    var editScale by mutableDoubleStateOf(2.4); private set
    /**
     * Where the music last started playing, for [back]. Pausing stays where the music is, so play
     * can be used to find a place; [back] returns here to listen to the same section again.
     */
    var listenStart by mutableStateOf<Double?>(null); private set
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

    /**
     * Bumped every frame while the track can change in ways Compose does not see (the music plays,
     * or a finger moved a note or a recording), so the play field redraws; still otherwise.
     */
    var frame by mutableIntStateOf(0); private set

    /** [frame] keeps going until this time ([System.nanoTime]): see [keepDrawing]. */
    private var drawUntilNanos = 0L

    private var player: ExoPlayer? = null
    private var clicks: ClickPlayer? = null
    private var buzzer: Buzzer? = null
    private var cues: Cues? = null
    private var lastFrameSeconds = 0.0
    private var lastEventCount = 0
    private var clock = PlaybackClock(null)
    private var lastChartUri: Uri? = null

    /** Seconds on screen at speed 1.0 right now: the editor has its own zoom. */
    private val viewScale: Double get() = if (mode == PlayMode.Edit) editScale else scrollScale

    /** Paused in edit mode: the manual editor takes the touches. */
    val isEditing: Boolean get() = mode == PlayMode.Edit && !isPlaying

    /** Playing in record mode: touches record notes. */
    /** In record mode, Play only listens; the Record button plays and records. */
    var recordArmed by mutableStateOf(false); private set
    val isLiveRecording: Boolean get() = mode == PlayMode.Record && isPlaying && recordArmed

    val bpm: Double? get() = bpmText.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    val canStart: Boolean get() = loaded != null && bpm != null && !audioConverting

    /** The tempo map: first BPM, offset and tempo changes (null without a BPM). */
    val timing: SongTiming? get() = bpm?.let { SongTiming(it, audioOffsetMs / 1000.0, tempoChanges) }

    /** True while [openOffMain] reads a chart, song folder or project. */
    var opening by mutableStateOf(false); private set

    /**
     * Runs [read] (file access) on an IO thread, then [apply] with its result on the main thread,
     * then [onOpened]. A failure goes to [onError] instead. Ignored while another one runs.
     */
    private fun <T> openOffMain(
        read: () -> T,
        onOpened: () -> Unit = {},
        onError: (Exception) -> Unit = { error = it.message ?: it.toString() },
        apply: (T) -> Unit,
    ) {
        if (opening) return
        opening = true
        viewModelScope.launch {
            val done = try {
                apply(withContext(Dispatchers.IO) { read() })
                true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e)
                false
            } finally {
                opening = false
            }
            if (done) onOpened()
        }
    }

    /** Opens a chart file, then calls [onOpened] if it loaded. */
    fun openChart(uri: Uri, onOpened: () -> Unit = {}) {
        val rails = railMode
        openOffMain({ loader.loadChart(uri, rails) }, onOpened) { chart ->
            closeProject()
            lastChartUri = uri
            clearAudio()
            applyLoaded(chart)
        }
    }

    /** Opens a mod song folder and starts converting its audio.bundle, then calls [onOpened] if the chart loaded. */
    fun openSongFolder(uri: Uri, onOpened: () -> Unit = {}) {
        openOffMain({ loader.loadSongFolder(uri) }, onOpened) { song ->
            closeProject()
            clearAudio()
            applyLoaded(song)
            song.audioBundle?.let { openAudio(it, name = "audio.bundle") }
        }
    }

    /** Reads the BPM (and title, artist) from a song's info.json. Game audio starts on beat 0. */
    fun openInfo(uri: Uri) = openOffMain({ loader.loadInfo(uri) }) { info ->
        loaded = loaded?.copy(maxScore = info.maxScore ?: loaded?.maxScore)
        song = info.settings.or(song)
        info.bpm?.let {
            setTiming(SongTiming(it, 0.0), notesKeepTime = false)
            tempoSource = TempoSource.Typed
            bakedOffsetChecked = false
            recoverBakedOffset()
        }
    }

    /** Starts a new, empty chart. The tempo page comes next. */
    fun newChart() {
        closeProject()
        lastChartUri = null
        clearAudio()
        applyLoaded(LoadedChart(ChartDraft.empty(), "New chart", bpm = null, song = SongSettings(title = "New chart")))
    }

    /**
     * Starts a new, empty chart for a downloaded song: its title and artist, its music and its
     * cover (copied into the project when it is made). The tempo page comes next.
     */
    fun newChartFromSong(title: String, artist: String?, music: Uri, musicName: String, cover: Uri?) {
        closeProject()
        lastChartUri = null
        clearAudio()
        applyLoaded(LoadedChart(ChartDraft.empty(), title, bpm = null, song = SongSettings(title = title, artist = artist)))
        // The same path as picking a cover by hand: it also gives the song a palette from it.
        if (cover != null) changeCover(cover)
        openAudio(music, name = musicName)
    }

    /**
     * Starts a new, empty chart for a song file on the phone: the title, artist and cover come
     * from its tags (or the file name). The music is marked as converting until the tags are read,
     * so the next page waits for them.
     */
    fun newChartFromAudio(uri: Uri) {
        val fileName = loader.displayName(uri)
        newChart()
        audioConverting = true
        viewModelScope.launch {
            val tags = withContext(Dispatchers.IO) { readTags(uri) }
            val fromName = VideoTitles.parse(fileName.substringBeforeLast('.'), null)
            newChartFromSong(
                title = tags.title ?: fromName.title,
                artist = tags.artist ?: fromName.artist,
                music = uri,
                musicName = fileName,
                cover = tags.cover?.let(Uri::fromFile),
            )
        }
    }

    private class AudioTags(val title: String?, val artist: String?, val cover: java.io.File?)

    /** The song file's title and artist tags and its embedded picture (copied to the cache). */
    private fun readTags(uri: Uri): AudioTags {
        val retriever = android.media.MediaMetadataRetriever()
        return try {
            retriever.setDataSource(getApplication<Application>(), uri)
            fun tag(key: Int) = retriever.extractMetadata(key)?.trim()?.takeIf { it.isNotEmpty() }
            val picture = retriever.embeddedPicture
            val cover = picture?.let { bytes ->
                val png = bytes.size > 4 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte()
                val dir = java.io.File(getApplication<Application>().cacheDir, "covers").apply { mkdirs() }
                java.io.File(dir, "%08x.%s".format(bytes.contentHashCode(), if (png) "png" else "jpg")).apply { writeBytes(bytes) }
            }
            AudioTags(
                tag(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE),
                tag(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: tag(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                cover,
            )
        } catch (e: Exception) {
            AudioTags(null, null, null)
        } finally {
            retriever.release()
        }
    }

    private fun clearAudio() {
        waveformJob?.cancel()
        waveformLoading = false
        waveform = null
        audioUri = null
        audioName = null
        audioSourceUri = null
        setScrubAudio(null)
    }

    /** The music question was answered with "no music": the metronome is the guide. */
    fun skipAudio() {
        clearAudio()
        musicRemoved = true
    }

    fun openAudio(uri: Uri, name: String = loader.displayName(uri)) {
        audioUri = null
        waveformJob?.cancel()
        waveform = null
        setScrubAudio(null)
        audioName = name
        audioSourceUri = uri
        musicRemoved = false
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

    /**
     * Project settings: replaces the project's music while the editor is open. The old music keeps
     * playing until the new one is ready, and stays if the new file cannot be read.
     */
    fun changeMusic(uri: Uri) {
        val name = loader.displayName(uri)
        if (isPlaying) pause()
        audioConverting = true
        viewModelScope.launch {
            try {
                val prepared = withContext(Dispatchers.IO) { loader.prepareAudio(uri) }
                audioName = name
                audioSourceUri = uri
                musicRemoved = false
                audioUri = prepared
                waveform = null
                if (playfield != null) swapPlayerAudio(prepared)
                readWaveform(prepared)
                saveProject()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Could not read the audio: ${e.message ?: e}"
            } finally {
                audioConverting = false
            }
        }
    }

    /**
     * The song time being heard now, in ms: the music player's position less [audioDelayMs]. Every
     * use of the player's position goes through here, so the delay applies from the first frame.
     */
    private fun heardMs(p: ExoPlayer): Long = p.currentPosition - audioDelayMs

    /**
     * The song clock: the music as heard (see [heardMs]), or the system clock without music. On a
     * start or a seek it waits until the music is heard from there (see [PlaybackClock]).
     */
    private fun songClock(p: ExoPlayer?) = PlaybackClock(p?.let { exo -> { heardMs(exo) } })

    /** Gives the open player new music, keeping the position. */
    private fun swapPlayerAudio(uri: Uri) {
        val position = songSeconds
        player?.release()
        val p = buildPlayer().apply {
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
        }
        player = p
        clock = songClock(p)
        clock.rate = rate
        p.playbackParameters = PlaybackParameters(rate.toFloat())
        audioDurationSeconds = null
        metronome = false
        seekTo(position)
    }

    /** Reads the waveform in the background. Without one, the scrub bar is a plain slider. */
    private fun readWaveform(uri: Uri) {
        waveformJob?.cancel()
        waveformLoading = true
        val job = viewModelScope.launch {
            val self = coroutineContext[Job]
            try {
                val outline = withContext(Dispatchers.Default) {
                    WaveformReader.read(getApplication<Application>(), uri) { partial ->
                        // Scrubbing sounds from the first decoded second, while the rest is read.
                        viewModelScope.launch { if (waveformJob === self && self?.isActive == true) setScrubAudio(partial) }
                    }
                }
                waveform = outline.waveform
                setScrubAudio(outline.scrubAudio)
                if (loaded?.offsetBakedIn == true && !needsTempo) recoverBakedOffset()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                waveform = null
            } finally {
                if (waveformJob === coroutineContext[Job]) waveformLoading = false
            }
        }
        waveformJob = job
    }

    /** The music as heard while scrubbing; null without music. The old player is let go. */
    private fun setScrubAudio(audio: ScrubAudio?) {
        // The audio grows while it is read: the same object again keeps its player.
        if (audio != null && audio === scrubAudio) return
        scrubAudio = audio
        scrubber?.release()
        scrubber = audio?.let(::ScrubPlayer)
    }

    /** The metronome is heard or felt. */
    val metronomeOn: Boolean get() = metronome || vibrateMetronome

    /** One switch for the whole metronome (the tempo page): off turns both off, on turns the click on. */
    fun toggleMetronome() {
        if (metronomeOn) {
            metronome = false
            changeVibrateMetronome(false)
        } else {
            metronome = true
        }
    }

    fun changeVibrateMetronome(value: Boolean) {
        vibrateMetronome = value
        prefs.edit().putBoolean(PREF_VIBRATE_METRONOME, value).apply()
    }

    fun changeVibrateNotes(value: Boolean) {
        vibrateNotes = value
        prefs.edit().putBoolean(PREF_VIBRATE_NOTES, value).apply()
    }

    fun changeShowSyncDiagnostics(value: Boolean) {
        showSyncDiagnostics = value
        musicDrift.reset()
        prefs.edit().putBoolean(PREF_SYNC_DIAGNOSTICS, value).apply()
    }

    /**
     * What the phone reports about audio sync, one line each: the output delay of the click track,
     * and how far the output's clock and the music position stray from the system clock. If these
     * stay flat while the sound is heard drifting, the drift happens where the phone cannot see it.
     */
    fun syncDiagnostics(): List<String> {
        val c = clicks
        fun drift(ms: Double, seconds: Double) =
            if (ms.isNaN()) "–" else "%+.1f ms in %.0f s".format(ms, seconds)
        fun delay(ms: Double?) = if (ms == null || ms.isNaN()) "–" else "%.0f ms".format(ms)
        return listOf(
            "Reported output delay: ${delay(c?.reportedDelayMs)}",
            "Output clock: ${if (c == null) "–" else drift(c.outputDriftMs, c.outputDriftSeconds)}",
            "Music clock: ${drift(musicDrift.driftMs, musicDrift.seconds)}",
            "Audio delay setting: $audioDelayMs ms",
        )
    }

    /** Measures the music clock for [syncDiagnostics] while it plays; a pause starts again. */
    private fun measureMusicDrift() {
        val p = player
        if (!showSyncDiagnostics || !isPlaying || p == null) {
            musicDrift.reset()
            return
        }
        musicDrift.update(p.currentPosition / 1000.0 / rate, System.nanoTime())
    }

    fun changeScrubSound(value: Boolean) {
        scrubSound = value
        if (!value) scrubber?.stop()
        prefs.edit().putBoolean(PREF_SCRUB_SOUND, value).apply()
    }

    fun changeRailMode(newMode: RailMode) {
        railMode = newMode
        // Reload a .chart with the new rail reading; the music already picked stays.
        lastChartUri?.let { uri ->
            if (loaded?.sourceName?.endsWith(".chart") == true) openOffMain({ loader.loadChart(uri, newMode) }) { applyLoaded(it) }
        }
    }

    private fun applyLoaded(chart: LoadedChart) {
        loaded = chart
        clearTimings()
        // A song id stays with the song when the same chart is read again (another rail reading).
        song = chart.song.copy(
            difficulty = chart.song.difficulty ?: SongExport.defaultTimelinesOf(chart.chart) ?: Difficulty.Normal,
            deluxe = chart.song.deluxe ?: SongExport.needsDeluxe(chart.chart),
            songId = chart.song.songId ?: song.songId,
        )
        needsTempo = chart.needsTempo
        tempoSource = TempoSource.Placeholder
        // Without a tempo, a placeholder lets the player (and the tempo page) open.
        bpmText = formatBpm(chart.bpm ?: PLACEHOLDER_BPM)
        audioOffsetMs = Math.round((chart.offsetSeconds ?: 0.0) * 1000).toInt()
        tempoChanges = chart.tempoChanges
        barStartBeat = 0
        notesKeepTime = false
        resetTempoTaps()
        autoDetected = false
        detectedTempo = null
        tempoPageSeconds = 0.0
        bakedOffsetChecked = false
        error = null
    }

    private fun formatBpm(v: Double) = plainNumber(v)

    // --- playback ---

    fun startPlayer() {
        val chart = loaded?.chart ?: return
        val timing = timing ?: return
        stopPlayer()
        draft = ChartDraft(chart, songDifficulty)
        recorder = TapRecorder(timing, snap).also { it.deluxe = deluxe }
        audioDurationSeconds = null
        playfield = Playfield(chart, timing, scrollScale)
        editor = ChartEditor(draft!!, playfield!!.laneCount).apply {
            snap = this@PlayerViewModel.snap
            tool = editTool
        }
        editScale = scrollScale
        listenStart = null
        pendingSeek = false
        startJudging(chart, timing)
        cues = Cues(chart, timing)
        ensureCuePlayers()
        metronome = audioUri == null
        val uri = audioUri
        player = uri?.let {
            buildPlayer().apply {
                setMediaItem(MediaItem.fromUri(it))
                prepare()
            }
        }
        val p = player
        clock = songClock(p)
        clock.rate = rate
        p?.playbackParameters = PlaybackParameters(rate.toFloat())
        clock.seek(0.0)
        songSeconds = 0.0
        pendingEditorState?.let(::applyEditorState)
        pendingEditorState = null
        refreshChecks()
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
        val player = ExoPlayer.Builder(context, DefaultMediaSourceFactory(context, extractors)).build()
        player.addListener(object : Player.Listener {
            // The music stops while it buffers: the song clock waits for it to be heard again.
            override fun onPlaybackStateChanged(state: Int) {
                val vm = this@PlayerViewModel
                if (state == Player.STATE_BUFFERING && vm.isPlaying) vm.clock.seek(vm.clock.now())
            }
        })
        return player
    }

    /** Starts judging again from the current position, without moving the music. */
    /**
     * The open song's title, artist, difficulty, Deluxe, song id and colours: from the file or
     * project it was opened from, then as changed here. Saved with the project and exported.
     */
    var song by mutableStateOf(SongSettings()); private set

    /** The song's difficulty: from info.json, or guessed from the chart's tables. Test scores with it and Export starts from it. */
    val songDifficulty: Difficulty get() = song.difficulty ?: Difficulty.Normal

    fun changeSongDifficulty(d: Difficulty) {
        song = song.copy(difficulty = d)
        val e = editor
        // Default speed and perfect tables follow the difficulty (one undo step).
        if (draft?.changeDifficulty(d) == true && e != null) {
            e.cancel()
            rebuildChart()
        }
        refreshChecks()
        restartJudging()
    }

    /** Deluxe (Promode) charts can have rails and diagonal swipes; other charts cannot. */
    val deluxe: Boolean get() = song.deluxe == true

    fun changeDeluxe(value: Boolean) {
        song = song.copy(deluxe = value)
        recorder?.deluxe = value
        if (!value && editTool == EditTool.Rail) selectTool(EditTool.Select)
        refreshChecks()
    }

    /**
     * A judging session with the game's score. info.json's maxScore only fits the chart as it
     * was loaded; once edited, the raw max is counted again.
     */
    private fun newSession(chart: BeatstarChart, timing: SongTiming): PlaySession {
        val maxScore = loaded?.maxScore?.takeIf { draft?.isDirty != true }
        return PlaySession(chart, timing, score = GameScore(chart, songDifficulty, maxScore))
    }

    fun restartJudging() {
        val pf = playfield ?: return
        startJudging(pf.chart, pf.timing)
    }

    /** A new judging session. Every new session goes through here, so the last one's taps are kept first. */
    private fun startJudging(chart: BeatstarChart, timing: SongTiming) {
        collectTimings()
        session = newSession(chart, timing)
        lastEventCount = 0
    }

    /** Takes the newly judged taps of [session] into [tapTimings]. */
    private fun collectTimings() {
        val s = session ?: return
        if (tapTimings.collect(s)) refreshTiming()
    }

    /** Analyses the taps again against the chart as it is now (edits drop the taps of moved notes). */
    private fun refreshTiming() {
        val pf = playfield
        timingReport = if (pf == null || tapTimings.size == 0) null else tapTimings.analyse(pf.chart, pf.timing)
    }

    /** Forgets the taps: another song, or new delay settings (taps before and after would not match). */
    private fun clearTimings() {
        tapTimings.clear()
        timingReport = null
    }

    fun stopPlayer() {
        // Keep the edits for the next time the player opens.
        val d = draft
        if (d != null && (d.isDirty || d.canUndo)) loaded = loaded?.copy(chart = d.toChart())
        draft = null
        editor = null
        listenStart = null
        scrubber?.stop()
        recorder?.cancelAll()
        player?.release()
        player = null
        isPlaying = false
        playfield = null
        session = null
        saveProject()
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
        scrubber?.stop()
        if (pendingSeek) seekTo(songSeconds)
        editor?.cancel()
        listenStart = songSeconds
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
    }

    /**
     * The back button, like a CD player's: to where the music last started playing (playing or
     * paused), or to the start of the song when it is already there.
     */
    fun back() {
        val start = listenStart
        if (start != null && kotlin.math.abs(songSeconds - start) > BACK_TO_SONG_START) seekTo(start) else seekTo(0.0)
    }

    /** True when [back] goes to where the music last started, not to the start of the song. */
    val backGoesToListenStart: Boolean
        get() = listenStart?.let { kotlin.math.abs(songSeconds - it) > BACK_TO_SONG_START } == true

    /**
     * Scrolls the paused track (in every mode): [units] is how far the finger moved down, in track units
     * (dragging down brings later beats into view). The audio seeks only when it plays.
     */
    fun scrollBy(units: Double) {
        val pf = playfield ?: return
        if (isPlaying) return
        val max = maxOf(lengthSeconds + 10.0, 30.0)
        val t = pf.secondsAtPosition(units, songSeconds).coerceIn(0.0, max)
        movePaused(t)
        // The music runs under the finger, like a tape.
        if (scrubSound) scrubber?.drag(t)
    }

    /**
     * The scrub bar moved. Playing, the music jumps there; paused, it plays a short bit from
     * there (the audio player itself seeks only when it plays).
     */
    fun scrubTo(seconds: Double) {
        if (playfield == null) {
            seekTo(seconds)
            return
        }
        // Dragging the scrub bar while playing pauses until the finger lifts: seeking the player on
        // every move made it stutter, and left it lagging behind for a while.
        if (isPlaying) {
            resumeAfterScrub = true
            pause()
        }
        val t = seconds.coerceAtLeast(0.0)
        movePaused(t)
        if (scrubSound) scrubber?.snippet(t)
    }

    /** The finger left the scrub bar: play on if it was playing when the drag began. */
    fun endScrub() {
        if (resumeAfterScrub) {
            resumeAfterScrub = false
            play()
        }
    }

    private var resumeAfterScrub = false

    /** Moves the paused track to [t] without seeking the audio player. */
    private fun movePaused(t: Double) {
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
        restartJudging()
    }

    fun restart() {
        seekTo(0.0)
    }

    fun changeRate(newRate: Double) {
        rate = newRate
        clock.rate = newRate
        player?.playbackParameters = PlaybackParameters(newRate.toFloat())
        musicDrift.reset()
    }

    fun changeScrollScale(value: Double) {
        scrollScale = value
        playfield?.approachSecondsPerUnit = value
    }

    /** Moves beat 0 against the music. Notes move with the grid (they keep their beats). */
    fun changeAudioOffset(ms: Int) {
        val t = timing ?: run { audioOffsetMs = ms; return }
        setTiming(t.copy(offsetSeconds = ms / 1000.0), notesKeepTime = false)
    }

    /**
     * Sets the tempo map of the open chart. With [notesKeepTime], notes (and stages, markers)
     * keep their song time, for notes placed against the music before the tempo was right;
     * otherwise they keep their beats and move with the grid.
     */
    private fun setTiming(new: SongTiming, notesKeepTime: Boolean) {
        val old = playfield?.timing ?: timing
        bpmText = formatBpm(new.bpm)
        audioOffsetMs = Math.round(new.offsetSeconds * 1000).toInt()
        tempoChanges = new.changes
        if (notesKeepTime && old != null) {
            val map = { beat: Double -> new.beatAt(old.secondsAt(beat)) }
            val d = draft
            if (d != null) {
                d.remapBeats(map)
            } else {
                loaded = loaded?.let { it.copy(chart = it.chart.mapBeats(map)) }
            }
        }
        val pf = playfield ?: return
        recorder?.timing = new
        editor?.clearSelection()
        playfield = Playfield(pf.chart, new, viewScale)
        rebuildChart() // the chart from the draft, with stages from the song length at the new tempo
        val chart = playfield!!.chart
        startJudging(chart, new)
        cues = Cues(chart, new)
    }

    /** Called once per frame while the player screen is shown. */
    fun onFrame() {
        val t = clock.now()
        songSeconds = t
        if (audioDurationSeconds == null) {
            val d = player?.duration ?: C.TIME_UNSET
            if (d != C.TIME_UNSET && d > 0) audioDurationSeconds = d / 1000.0
        }
        // Judge only while the music plays: scrolling a paused track must not count misses.
        // On the touches' clock, so a late touch is not judged a miss before it can arrive.
        if (isPlaying) {
            session?.update(tapNow())
            collectTimings()
        }
        if (isPlaying) playCues(lastFrameSeconds, t)
        scheduleCues(t)
        measureMusicDrift()
        lastFrameSeconds = t
        val pf = playfield
        pf?.approachSecondsPerUnit = viewScale
        if (isPlaying && pf != null && player == null && mode != PlayMode.Record && !onTempoPage && t > pf.lengthSeconds + 2) pause()
        if (isPlaying) keepDrawing()
        if (System.nanoTime() < drawUntilNanos) frame++
    }

    /**
     * Keeps [frame] going a moment longer. Called while the music plays and on every touch: the
     * editor, the recorder and the session change without telling Compose, and the frames after the
     * music stops let the track settle.
     */
    fun keepDrawing() {
        drawUntilNanos = System.nanoTime() + KEEP_DRAWING_NANOS
    }

    fun now(): Double = clock.now()

    /**
     * The song time a touch made now was meant for: [now] less the [tapDelayMs]. Every timed
     * touch goes through here (tap tempo, recording, Test).
     */
    fun tapNow(): Double = now() - tapDelayMs / 1000.0

    /** How much earlier clicks are played than the beat: the [audioDelayMs]. */
    private val soundLeadMs: Int get() = audioDelayMs

    private var cueScheduler: CueScheduler? = null

    /** The click player and the buzzer, made once and shared by the song and the calibration. */
    private fun ensureCuePlayers(): CueScheduler {
        val c = clicks ?: ClickPlayer().also { clicks = it }
        val b = buzzer ?: Buzzer(getApplication()).also { buzzer = it }
        return cueScheduler ?: CueScheduler(c, b).also { cueScheduler = it }
    }

    /** Schedules the song's metronome and (outside Test) note hit sounds; see [CueScheduler]. */
    private fun scheduleCues(now: Double) {
        val scheduler = cueScheduler ?: return
        val cueFinder = cues ?: return
        val options = CueOptions(
            beatSound = metronome,
            beatVibration = vibrateMetronome,
            noteSound = hitSounds && !isLiveRecording && mode != PlayMode.Test,
            noteVibration = vibrateNotes,
            barStart = barStartBeat,
            soundLeadMs = soundLeadMs,
        )
        // The player's own position is exact to the millisecond; the smoothed clock can lag it a little.
        // The song clock, not the player's position: over Bluetooth that wanders (see PlaybackClock).
        val exact = { clock.now() }
        scheduler.update(cueFinder, isPlaying, now, exact, rate, options)
    }

    /** Cues that cannot be scheduled ahead: hits judged in Test. */
    private fun playCues(from: Double, to: Double) {
        if (mode != PlayMode.Test) return
        val s = session ?: return
        val events = s.events
        val fresh = events.subList(lastEventCount.coerceAtMost(events.size), events.size)
        lastEventCount = events.size
        // In play mode, sound and feel only the notes the player actually hit.
        val hits = fresh.filter { it.judgement != Judgement.Miss }
        if (hits.isEmpty()) return
        if (hitSounds) clicks?.play(ClickPlayer.Sound.Hit)
        if (vibrateNotes) {
            // As in the game: each hit vibrates, and the note's own vibration (when it is due) is
            // dropped after a Perfect+ hit, so feeling two vibrations means the timing was off.
            buzzer?.now(Buzzer.Kind.Note)
            for (h in hits) {
                if (h.judgement == Judgement.PerfectPlus && !h.end) {
                    cueScheduler?.cancelNoteVibration(s.timing.secondsAt(s.note(h.noteIndex).startBeat))
                }
            }
        }
    }

    // --- composer ---

    /** Rebuilds the play field (and cues) from the draft after an edit. */
    private fun rebuildChart() {
        val d = draft ?: return
        val pf = playfield ?: return
        val chart = d.toChart()
        playfield = Playfield(chart, pf.timing, viewScale)
        cues = Cues(chart, pf.timing)
        refreshChecks()
        editVersion++
    }

    /** Checks the chart again (see [issues]) and counts its [stats]. */
    private fun refreshChecks() {
        checksJob?.cancel()
        refreshTiming()
        val pf = playfield
        if (pf == null) {
            issues = emptyList()
            stats = null
            return
        }
        val difficulty = songDifficulty
        val deluxe = deluxe
        // Checking a whole chart takes a moment: in the background, so the page opens (and edits land) at once.
        checksJob = viewModelScope.launch {
            val (found, counted) = withContext(Dispatchers.Default) {
                ChartCheck.check(pf.chart, pf.timing, difficulty, deluxe) to
                    ChartStats.of(pf.chart, pf.timing, CheckLimits.of(difficulty).densityWindowSeconds)
            }
            issues = found
            stats = counted
        }
    }

    private var checksJob: Job? = null

    /** Moves to the next issue after the hit line (or the first one) and shows what it is. */
    fun nextIssue() = seekToNext(issues, { it.beat }, { it.message })

    /** Moves to the next passage or note with off timing after the hit line (or the first one) and says how far off it is. */
    fun nextTimingPassage() = seekToNext(timingReport?.flagged.orEmpty(), { it.focusBeat }, ::timingMessage)

    private fun timingMessage(f: TimingFinding): String {
        val level = if (f.level == TimingLevel.Worst) "Worst" else "Needs attention"
        val what = when (f) {
            is TimingPassage -> "notes about"
            is TimingNote -> "note about"
        }
        val taps = if (f.taps == 1) "1 tap" else "${f.taps} taps"
        return "$level: $what ${timingOffsetText(f.offset)} ($taps)"
    }

    /** Seeks to the first of [items] after the hit line (or the first one) and shows its message. */
    private fun <T> seekToNext(items: List<T>, beatOf: (T) -> Double, messageOf: (T) -> String) {
        val pf = playfield ?: return
        if (items.isEmpty()) return
        val next = items.firstOrNull { pf.timing.secondsAt(beatOf(it)) > songSeconds + 0.01 } ?: items.first()
        seekTo(pf.timing.secondsAt(beatOf(next)))
        message = messageOf(next)
    }

    /** The issues of [note], for the hint when it is selected. */
    fun issuesOf(note: Note): List<ChartIssue> = issues.filter { it.note == note }

    /** One tap tempo tap, on the beat of the music. Starts the music if it is paused. */
    fun tempoTap() {
        if (!isPlaying) {
            tapTempo.reset()
            play()
        }
        if (tapTempo.tapCount == 0 || tapsBeforeTiming == null) {
            tapsBeforeTiming = playfield?.timing
            tapsBeforeSource = tempoSource
        }
        tempoEstimate = tapTempo.tap(tapNow())
        tempoTapCount = tapTempo.tapCount
        // The grid follows the taps live.
        tempoEstimate?.let { applyTempoEstimate(it) }
    }

    /** The tempo before the taps, for [undoTempoTaps]. */
    private var tapsBeforeTiming: SongTiming? = null
    private var tapsBeforeSource = TempoSource.Placeholder

    /** Forgets the taps and puts the tempo back as it was before them. */
    fun undoTempoTaps() {
        tapsBeforeTiming?.let {
            setTiming(it, notesKeepTime)
            tempoSource = tapsBeforeSource
        }
        resetTempoTaps()
        message = "Taps undone"
    }

    fun resetTempoTaps() {
        tapTempo.reset()
        tempoEstimate = null
        tempoTapCount = 0
        tapsBeforeTiming = null
    }

    /** The tempo segment playing now (0 is the first tempo, from beat 0). */
    val tempoSegmentIndex: Int
        get() = (playfield?.timing ?: timing)?.segmentIndexAt(songSeconds) ?: 0

    /**
     * Uses the tap tempo result for the tempo playing now. For the first tempo it sets the BPM
     * and the audio offset (the tap phase for the rounded BPM, so the grid lines up where the
     * taps were made). After a tempo change it sets that part's BPM; it starts at the change.
     * Done on every tap, so the grid moves while tapping.
     */
    private fun applyTempoEstimate(e: TempoEstimate) {
        val t = playfield?.timing ?: return
        val bpm = TapTempo.roundBpm(e.bpm)
        val index = tempoSegmentIndex
        val new = if (index == 0) {
            // Taps come a little late (touch and audio delays): when the music's hits are close to
            // the taps, the grid goes on the hits instead.
            val tapped = tapTempo.offsetFor(bpm)
            val heard = waveform?.let { BeatAlign.offsetNear(it, bpm, tapped, toSeconds = firstChangeSeconds(t)) }
            val offset = if (heard != null && kotlin.math.abs(heard - tapped) <= 60.0 / bpm / 4) heard else tapped
            TempoEdits.setBpm(t, 0, bpm, offsetSeconds = Math.round(offset * 1000) / 1000.0)
        } else {
            TempoEdits.setBpm(t, index, bpm)
        }
        setTiming(new, notesKeepTime)
        tempoSource = TempoSource.Tapped
    }

    private fun firstChangeSeconds(t: SongTiming): Double =
        if (t.hasChanges) t.segmentStartSeconds(1) else Double.MAX_VALUE

    /** The baked-in offset of a chart.bundle was already looked for. */
    private var bakedOffsetChecked = false

    /**
     * A chart.bundle stores no offset: the export moved every note by it, so the notes match the
     * music but the grid and the metronome do not. This finds it again: roughly from the music's
     * hits, then exactly as the offset that puts the notes back on the grid. The notes keep their
     * time in the song (the export moves them back the same way). Runs once per chart.
     */
    private fun recoverBakedOffset() {
        if (bakedOffsetChecked || loaded?.offsetBakedIn != true || audioOffsetMs != 0) return
        val w = waveform ?: return
        val t = timing ?: return
        bakedOffsetChecked = true
        val rough = BeatAlign.offsetNear(w, t.bpm, 0.0, toSeconds = minOf(w.seconds, firstChangeSeconds(t))) ?: return
        val chart = draft?.toChart() ?: loaded?.chart ?: return
        val offset = ChartOffset.refine(chart, t.bpm, rough) ?: rough
        val ms = Math.round(offset * 1000).toInt()
        if (kotlin.math.abs(ms) < 3) return
        setTiming(t.copy(offsetSeconds = ms / 1000.0), notesKeepTime = true)
        message = "Offset found in the music and the notes: $ms ms"
    }

    /** True while [detectTempo] listens to the waveform. */
    var detectingTempo by mutableStateOf(false); private set
    /** What the last detection found, for the tempo page. */
    var detectedTempo by mutableStateOf<String?>(null); private set
    /** Detection already ran by itself for this chart. */
    private var autoDetected = false

    /** Finds the tempo by itself once, when the tempo page opens for a chart without tempo. */
    fun autoDetectTempo() {
        if (autoDetected || !needsTempo || !onTempoPage || waveform == null) return
        autoDetected = true
        detectTempo()
    }

    /**
     * Finds the tempo in the waveform ([TempoDetection]): the BPM rounded like tap tempo, the
     * offset on the music's hits and any tempo changes. When it finds changes, the whole tempo map
     * is replaced; otherwise only the first tempo is set.
     */
    fun detectTempo() {
        val w = waveform ?: return
        if (detectingTempo) return
        detectingTempo = true
        viewModelScope.launch {
            try {
                val found = withContext(Dispatchers.Default) { TempoDetection.detect(w) }
                val t = playfield?.timing
                if (found == null || t == null) {
                    detectedTempo = "No steady beat found: tap the tempo instead."
                    return@launch
                }
                val bpm = found.timing.bpm
                if (loaded?.offsetBakedIn == true && audioOffsetMs == 0) {
                    // A chart.bundle's notes are on the beats of its BPM from 0 (the game has one
                    // BPM per song): keep them there, then find the offset the export moved them by.
                    setTiming(SongTiming(bpm, 0.0, t.changes), notesKeepTime = false)
                    bakedOffsetChecked = false
                    recoverBakedOffset()
                    tempoSource = TempoSource.Detected
                    detectedTempo = "Found ${formatBpm(bpm)} BPM, offset $audioOffsetMs ms"
                    return@launch
                }
                val changes = found.timing.changes.size
                if (changes > 0) {
                    setTiming(found.timing, notesKeepTime)
                } else {
                    val offset = BeatAlign.offsetNear(w, bpm, found.timing.offsetSeconds, toSeconds = minOf(w.seconds, firstChangeSeconds(t)))
                        ?: found.timing.offsetSeconds
                    setTiming(TempoEdits.setBpm(t, 0, bpm, offsetSeconds = Math.round(offset * 1000) / 1000.0), notesKeepTime)
                }
                tempoSource = TempoSource.Detected
                detectedTempo = "Found ${formatBpm(bpm)} BPM, offset $audioOffsetMs ms" +
                    (if (changes > 0) ", $changes tempo change${if (changes > 1) "s" else ""}" else "") +
                    if (found.strength < 0.3) " (the beat is not very clear: check it)" else ""
            } finally {
                detectingTempo = false
            }
        }
    }

    /**
     * Moves beat 0 (the audio offset) so the grid sits on the music's hits, found in the waveform
     * (before the first tempo change). Moves less than half a beat; notes move with the grid.
     */
    fun alignGridToMusic() {
        val w = waveform ?: return
        val t = playfield?.timing ?: return
        val offset = BeatAlign.offsetNear(w, t.bpm, t.offsetSeconds, toSeconds = minOf(w.seconds, firstChangeSeconds(t)))
        if (offset == null) {
            message = "No steady beat found in the music"
            return
        }
        setTiming(TempoEdits.setBpm(t, 0, t.bpm, offsetSeconds = Math.round(offset * 1000) / 1000.0), notesKeepTime = false)
        message = "Grid on the music's hits (offset $audioOffsetMs ms)"
    }

    /** Moves the first beat of the bars by [beats] (the accented click and the bar lines). */
    fun shiftBarStart(beats: Int) {
        barStartBeat = Math.floorMod(barStartBeat + beats, BEATS_PER_BAR)
    }



    /** Sets the BPM of the tempo playing now, typed or nudged. */
    fun setSegmentBpm(index: Int, bpm: Double) {
        val t = playfield?.timing ?: return
        if (bpm !in 10.0..1000.0 || index !in t.segments.indices) return
        setTiming(TempoEdits.setBpm(t, index, Math.round(bpm * 1000) / 1000.0), notesKeepTime)
        if (index == 0) tempoSource = TempoSource.Typed
    }

    /** Adds a tempo change on the beat nearest to the current position. */
    fun addTempoChange() {
        val t = playfield?.timing ?: return
        val new = TempoEdits.addChange(t, songSeconds)
        if (new == t) {
            message = "There is already a tempo change on this beat"
            return
        }
        // The new part starts with the same tempo, so nothing moves yet.
        setTiming(new, notesKeepTime = false)
        message = "Tempo change added. Tap or type its BPM"
    }

    fun removeTempoChange(index: Int) {
        val t = playfield?.timing ?: return
        if (index !in 1 until t.segments.size) return
        setTiming(TempoEdits.removeChange(t, index), notesKeepTime)
    }

    fun moveTempoChange(index: Int, beats: Int) {
        val t = playfield?.timing ?: return
        if (index !in 1 until t.segments.size) return
        val new = TempoEdits.moveChange(t, index, beats)
        if (new != t) setTiming(new, notesKeepTime)
    }

    /** Called when the tempo page opens (from the load flow or the settings) and closes. */
    fun enterTempoPage() {
        if (isPlaying) pause()
        selectMode(PlayMode.Edit)
        editor?.cancel()
        onTempoPage = true
        editorSeconds = songSeconds
        seekTo(tempoPageSeconds)
        resetTempoTaps()
    }

    /** [confirmed]: the tempo page was finished (Continue / Done), not left with Back. */
    fun leaveTempoPage(confirmed: Boolean) {
        if (isPlaying) pause()
        onTempoPage = false
        tempoPageSeconds = songSeconds
        editorSeconds?.let(::seekTo)
        editorSeconds = null
        if (confirmed) needsTempo = false
        resetTempoTaps()
    }

    fun changeSnap(value: BeatSnap) {
        snap = value
        recorder?.snap = value
        editor?.snap = value
    }

    /** Sets the audio delay of [outputDevice] (see [audioDelayMs]), kept for the whole app. */
    fun changeAudioDelay(ms: Int) {
        setAudioDelay(ms.coerceIn(AUDIO_DELAY_RANGE))
        audioDelaySet = true
        prefs.edit().putInt(audioDelayKey(outputDevice), audioDelayMs).apply()
    }

    /** The song clock reads it from the music player's position, so it follows at once. */
    private fun setAudioDelay(ms: Int) {
        if (ms != audioDelayMs) clearTimings()
        audioDelayMs = ms
        clock.resettle()
    }

    /** Another output device: its own audio delay. */
    private fun onOutputChanged() {
        outputDevice = audioOutput.current
        setAudioDelay(prefs.getInt(audioDelayKey(outputDevice), 0))
        audioDelaySet = prefs.contains(audioDelayKey(outputDevice))
    }

    fun changeTapDelay(ms: Int) {
        val new = ms.coerceIn(TAP_DELAY_RANGE)
        if (new != tapDelayMs) clearTimings()
        tapDelayMs = new
        prefs.edit().putInt(PREF_TAP_DELAY, tapDelayMs).apply()
        recorder?.resetCalibration()
        measuredLatenessMs = null
    }

    /** Adds the measured lateness to the tap delay, so later touches land on the beat. */
    fun applyMeasuredLateness() {
        val ms = measuredLatenessMs ?: return
        changeTapDelay(tapDelayMs + ms)
        message = "Tap delay set to $tapDelayMs ms"
    }

    private fun audioDelayKey(device: AudioOutput.Device) = PREF_AUDIO_DELAY + device.key

    // --- audio delay calibration ---

    /** A steady metronome, clicking and vibrating: the audio delay is right when both come together. */
    private val calibrationCues = Cues(ChartDraft.empty(), SongTiming(CALIBRATION_BPM))
    private var calibrationClock = PlaybackClock(null)
    /** The calibration's beat now (whole beats from its start), for the beat lights. */
    var calibrationBeat by mutableIntStateOf(-1); private set

    /** The calibration page opened: the song pauses and the metronome starts at [CALIBRATION_BPM]. */
    fun enterCalibration() {
        if (isPlaying) pause()
        audioOutput.refresh()
        ensureCuePlayers().reset()
        // Starts a beat ahead, so the first click is scheduled in time.
        calibrationClock = PlaybackClock(null).apply {
            seek(-60.0 / CALIBRATION_BPM)
            start()
        }
    }

    fun leaveCalibration() {
        calibrationClock.pause()
        cueScheduler?.reset()
    }

    /** Called once per frame while the calibration page is shown. */
    fun onCalibrationFrame() {
        val t = calibrationClock.now()
        calibrationBeat = kotlin.math.floor(t * CALIBRATION_BPM / 60.0).toInt()
        val options = CueOptions(
            beatSound = true,
            beatVibration = true,
            noteSound = false,
            noteVibration = false,
            barStart = 0,
            soundLeadMs = soundLeadMs,
        )
        cueScheduler?.update(calibrationCues, playing = true, now = t, exactNow = { t }, rate = 1.0, options = options)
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
    fun copySelection() {
        val count = editor?.selection?.size ?: 0
        edit { it.copy() }
        if (count > 0) message = if (count == 1) "Copied 1 note" else "Copied $count notes"
    }

    fun paste() = edit { it.paste(editView) }
    fun selectStage() {
        edit { it.selectStage(editView) }
        if (editor?.selection.isNullOrEmpty()) message = "No notes in this stage"
    }

    fun startRange() = edit { it.startRange(editView); false }
    fun cancelRange() = edit { it.cancelRange(); false }

    fun selectRange() {
        edit { it.selectRange(editView) }
        if (editor?.selection.isNullOrEmpty()) message = "No notes in this range"
    }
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
            r.down(pointer, laneX, tapNow())
            measuredLatenessMs = r.measuredLateness?.let { Math.round(it * 1000).toInt() }
        }
        if (hitSounds) clicks?.play(ClickPlayer.Sound.Hit)
    }

    /** The finger moved; sliding into another lane while recording makes a rail. */
    fun recordMove(pointer: Long, laneX: Double) {
        if (isPlaying) recorder?.move(pointer, laneX, tapNow())
    }

    fun recordSwipe(pointer: Long, direction: Swipe) {
        // While recording, the note is finished when the finger lifts (see TapRecorder.flick).
        recorder?.flick(pointer, direction, tapNow())
    }

    fun recordUp(pointer: Long) {
        val note = recorder?.up(pointer, tapNow()) ?: return
        draft?.add(note)
        rebuildChart()
    }

    /** Holds and rails being drawn by fingers still down, for live drawing. */
    fun previewNotes(): List<Note> = if (isPlaying) recorder?.preview(tapNow()).orEmpty() else emptyList()

    /** Lanes with a finger down while recording. */
    val pressedLanes: Set<Int> get() = recorder?.pressedLanes.orEmpty()

    /** Suggested file name for [saveChart]. */
    val saveName: String
        get() = (song.title ?: loaded?.sourceName?.substringBeforeLast('.') ?: "chart")
            .replace(Regex("[\\/:*?\"<>|]"), "_") + ".chart"

    /** The chart [saveChart] writes: from the editor (the draft) or from the export page (the player is closed there). */
    private fun chartToSave(): BeatstarChart? = draft?.toChart() ?: loaded?.chart

    /**
     * Notes that a .chart file would not keep (see [MoonscraperCompatibility]), with their song time
     * in seconds, so the export can warn first. Empty when there is nothing to save.
     */
    fun moonscraperIssues(): List<Pair<Double, MoonscraperIssue>> {
        val timing = playfield?.timing ?: timing ?: return emptyList()
        val chart = chartToSave() ?: return emptyList()
        return MoonscraperCompatibility.check(chart, timing.bpm, timing.changes).map { timing.secondsAt(it.beat) to it }
    }

    /** Writes the current chart as a Moonscraper .chart file. */
    fun saveChart(uri: Uri) {
        val d = draft
        val timing = playfield?.timing ?: timing ?: return
        val chart = chartToSave() ?: return
        val text = MoonscraperWriter.write(
            chart,
            timing.bpm,
            SongMeta(name = song.title, artist = song.artist, offsetSeconds = timing.offsetSeconds),
            tempoChanges = timing.changes,
        )
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    requireNotNull(resolver.openOutputStream(uri, "wt")) { "Cannot write the file" }.use {
                        it.write(text.toByteArray())
                    }
                }
                d?.markSaved()
                editVersion++
                message = "Saved ${chart.notes.size} notes"
            } catch (e: Exception) {
                message = "Could not save: ${e.message ?: e}"
            }
        }
    }

    /**
     * What the Beatstar export needs, with the edits so far, or null without a chart or BPM.
     * The game has one BPM per song, so tempo changes are flattened to the first BPM here.
     */
    fun exportInput(): ExportInput? {
        val l = loaded ?: return null
        val t = timing ?: return null
        val chart = draft?.toChart() ?: l.chart
        return ExportInput(
            t.flatten(chart), t.bpm, t.offsetSeconds, song, audioSourceUri, audioName,
            artworkUri = artworkUri, useDefaultTimelines = useDefaultTimelines,
        )
    }

    // --- song projects ---

    private val projects = ProjectStore(app)

    /** The open project's folder, or null when the chart is not in a project. Changes are saved there by themselves. */
    var projectUri by mutableStateOf<Uri?>(null); private set
    var projectName by mutableStateOf<String?>(null); private set
    private var savesRunning by mutableIntStateOf(0)
    val projectSaving: Boolean get() = savesRunning > 0
    /** When the project was last written (System.currentTimeMillis), or null. */
    var projectSavedAt by mutableStateOf<Long?>(null); private set
    var projectError by mutableStateOf<String?>(null); private set

    var projectsFolderName by mutableStateOf(projects.projectsFolderName); private set
    val hasProjectsFolder: Boolean get() = projectsFolderName != null
    /** The projects in the projects folder, for the first page (see [refreshProjects]). */
    var projectList by mutableStateOf<List<ProjectEntry>>(emptyList()); private set
    var projectListLoading by mutableStateOf(false); private set

    /** The song id of the last export (see [song]). */
    val songId: Int? get() = song.songId
    /** The export's default-tables choice, and the cover: kept in the project. */
    var useDefaultTimelines by mutableStateOf<Boolean?>(null); private set
    /** The song's colours (written as config.json by the export), or null for the game's defaults. */
    val songColours: SongColours? get() = song.colours

    fun changeColours(colours: SongColours?) {
        song = song.copy(colours = colours)
        saveProject()
    }
    /** The cover picture: the project's copy, or a picture picked on the export page. */
    var artworkUri by mutableStateOf<Uri?>(null); private set

    /** The files in the project folder and the picks they were copied from. */
    private var projectMusic: ProjectFile? = null
    private var projectMusicSource: Uri? = null
    private var projectArtwork: ProjectFile? = null
    private var projectArtworkSource: Uri? = null

    /** "Continue without music" was chosen: the next save drops the project's music. */
    private var musicRemoved = false

    /** Editor state to restore when the player opens (after opening a project). */
    private var pendingEditorState: EditorState? = null

    /** What was written last, to save only when something changed. */
    private var savedSettings: ProjectSettings? = null
    private var savedChart: BeatstarChart? = null
    private val saveLock = Mutex()

    /** Whether the app is on screen: the autosave runs only then (leaving the app saves once). */
    private val started = MutableStateFlow(false)

    fun setStarted(value: Boolean) {
        started.value = value
    }

    init {
        // Autosave: every few seconds while the app is on screen, write the project if anything changed.
        viewModelScope.launch {
            started.collectLatest { on ->
                while (on) {
                    delay(AUTOSAVE_MS)
                    autosave()
                }
            }
        }
    }

    private fun autosave() {
        saveProject()
        // Every few minutes, a version for the history (only if the song changed).
        if (projectUri != null && System.currentTimeMillis() - lastVersionAt >= AUTO_VERSION_MS) {
            lastVersionAt = System.currentTimeMillis()
            keepVersion(VersionKind.Auto)
        }
    }

    fun chooseProjectsFolder(tree: Uri) {
        projects.chooseProjectsFolder(tree)
        projectsFolderName = projects.projectsFolderName
        refreshProjects()
    }

    /** Reads the list of projects again (in the background). */
    fun refreshProjects() {
        if (projects.projectsFolder == null) return
        projectListLoading = true
        viewModelScope.launch {
            try {
                projectList = withContext(Dispatchers.IO) { projects.list() }
            } catch (e: Exception) {
                projectList = emptyList()
                error = "Could not read the projects folder: ${e.message ?: e}"
            } finally {
                projectListLoading = false
            }
        }
    }

    /** Whether the first page lists the hidden projects too. */
    var showHiddenProjects by mutableStateOf(false); private set

    fun toggleHiddenProjects() {
        showHiddenProjects = !showHiddenProjects
    }

    /** Hides a project from the first page, or shows it again; nothing is deleted. */
    fun setProjectHidden(entry: ProjectEntry, hide: Boolean) {
        projects.setHidden(entry.uri, hide)
        projectList = projectList.map { if (it.uri == entry.uri) it.copy(hidden = hide) else it }
        if (projectList.none { it.hidden }) showHiddenProjects = false
    }

    /** The project opened last, if it is still in the list (to offer it first). */
    val lastProject: ProjectEntry?
        get() = projects.lastProject?.let { last -> projectList.firstOrNull { it.uri == last } }

    /**
     * Opens a project folder: its chart, tempo and settings, and starts preparing its music.
     * [direct]: the folder was picked by itself, not from the projects folder (keep access to it).
     */
    fun openProject(uri: Uri, direct: Boolean = false, onOpened: () -> Unit = {}) = openOffMain(
        read = {
            if (direct) projects.keepAccess(uri)
            val p = projects.open(uri)
            OpenedFiles(p, p.artworkUri?.let(projects::displayName), p.musicUri?.let(projects::displayName))
        },
        onOpened = onOpened,
    ) { opened ->
        val p = opened.project
        closeProject()
        clearAudio()
        lastChartUri = null
        val s = p.settings
        applyProject(p.chart, p.folderName, s)
        // Older projects may have none yet: every project has its own song id.
        if (song.songId == null) song = song.copy(songId = SongDetails.randomId())
        useDefaultTimelines = s.useDefaultTimelines
        projectArtwork = s.artwork?.takeIf { p.artworkUri != null }
        projectArtworkSource = p.artworkUri
        artworkUri = p.artworkUri
        artworkName = s.artwork?.originalName ?: opened.artworkName
        projectMusic = s.music?.takeIf { p.musicUri != null }
        projectMusicSource = p.musicUri
        pendingEditorState = s.editor
        songSeconds = s.editor.positionSeconds
        projectUri = uri
        projectName = p.folderName
        projectError = null
        projectSavedAt = null
        // What is on disk counts as saved.
        savedSettings = null
        savedChart = p.chart
        p.musicUri?.let { openAudio(it, name = s.music?.originalName ?: opened.musicName ?: "music") }
        if (s.music != null && p.musicUri == null) message = "The project's music file is missing: pick it again"
        // The start of a working session: keep the project as it was, to come back to it later.
        versions = emptyList()
        lastVersionAt = System.currentTimeMillis()
        keepVersion(VersionKind.Opened)
    }

    /** A project as read from disk, with the names of its files (read off the main thread too). */
    private class OpenedFiles(val project: OpenedProject, val artworkName: String?, val musicName: String?)

    /** Saves the open project now, then forgets it (another chart is opened). */
    private fun closeProject() {
        if (projectUri != null) saveProject(force = true)
        projectUri = null
        projectName = null
        projectSavedAt = null
        projectError = null
        projectMusic = null
        projectMusicSource = null
        projectArtwork = null
        projectArtworkSource = null
        artworkUri = null
        artworkName = null
        song = song.copy(songId = null)
        useDefaultTimelines = null
        pendingEditorState = null
        musicRemoved = false
        savedSettings = null
        savedChart = null
        versions = emptyList()
    }

    /**
     * Makes a project of the open chart in the projects folder (a new folder named after the song),
     * with a copy of the music and the cover. From then on it saves by itself.
     */
    fun saveAsProject() {
        if (loaded == null || timing == null) return
        if (projects.projectsFolder == null) {
            projectError = "Choose a projects folder first"
            return
        }
        val title = song.title?.takeUnless { it == "New chart" }
        openOffMain(
            read = { projects.create(title).let { it to projects.folderName(it) } },
            onError = { message = "Could not make the project: ${it.message ?: it}" },
        ) { (uri, name) ->
            // The song's unique id in the game, kept with the project (the export updates the same song).
            if (song.songId == null) song = song.copy(songId = SongDetails.randomId())
            projectUri = uri
            projectName = name
            projectMusic = null
            projectMusicSource = null
            projectArtwork = null
            projectArtworkSource = null
            savedSettings = null
            savedChart = null
            saveProject(force = true)
            message = "Project ${projectName ?: ""} made: it now saves by itself"
        }
    }

    /** Typed in Project settings; the autosave writes it. */
    fun changeSongDetails(title: String, artist: String) {
        song = song.copy(title = title.trim().ifBlank { song.title }, artist = artist.trim().ifBlank { null })
    }

    /** The song id typed in Project settings (ignored until it is a positive number). */
    fun changeSongId(text: String) {
        text.trim().toIntOrNull()?.takeIf { it > 0 }?.let { song = song.copy(songId = it) }
    }

    fun newSongId() {
        song = song.copy(songId = SongDetails.randomId())
    }

    /**
     * Sets the cover picture (copied into the project on the next save), or null for none. Every
     * new cover comes through here: picked by hand, from YouTube Music or from a file's tags.
     */
    fun changeCover(picture: Uri?) {
        artworkUri = picture
        artworkName = picture?.let(projects::displayName)
        saveProject()
        // A project without its own colours gets a palette from its new cover, as "The cover" in Song colours does.
        if (picture != null && songColours == null) {
            viewModelScope.launch {
                val base = withContext(Dispatchers.IO) { coverColour(getApplication(), picture) }
                if (base != null && songColours == null && artworkUri == picture) changeColours(SongColours.fromBase(base))
            }
        }
    }

    /**
     * Renames the project folder after the song title, when the project is in the projects folder
     * and the title changed (called when Project settings closes).
     */
    fun renameProjectFolder() {
        val uri = projectUri ?: return
        val title = song.title?.takeUnless { it == "New chart" } ?: return
        saveProject(force = true)
        viewModelScope.launch {
            try {
                val renamed = saveLock.withLock { withContext(Dispatchers.IO) { projects.rename(uri, title) } } ?: return@launch
                if (projectUri == uri) {
                    projectUri = renamed
                    projectName = projects.folderName(renamed)
                    // The files moved with the folder: find them again under the new folder.
                    val oldMusic = projectMusicSource
                    val newMusic = withContext(Dispatchers.IO) { projects.fileUri(renamed, projectMusic) }
                    if (audioSourceUri == oldMusic) audioSourceUri = newMusic
                    if (audioUri == oldMusic) audioUri = newMusic
                    projectMusicSource = newMusic
                    val oldArt = projectArtworkSource
                    val newArt = withContext(Dispatchers.IO) { projects.fileUri(renamed, projectArtwork) }
                    if (artworkUri == oldArt) artworkUri = newArt
                    projectArtworkSource = newArt
                    refreshProjects()
                }
            } catch (e: Exception) {
                message = "Could not rename the project folder: ${e.message ?: e}"
            }
        }
    }

    /** Every song is a project: makes one for the open chart if it has none and a projects folder is chosen. */
    fun ensureProject() {
        if (projectUri == null && hasProjectsFolder) saveAsProject()
    }

    /** The cover's file name, for Project settings. */
    var artworkName by mutableStateOf<String?>(null); private set

    /** Whether the export uses the default tables: the project's choice, else yes when the chart already has a difficulty's defaults. */
    val exportsDefaultTimelines: Boolean
        get() = useDefaultTimelines ?: (loaded?.chart?.let(SongExport::defaultTimelinesOf) != null)

    /** The difficulty whose default tables the chart has now, or null if its values are its own. */
    val chartDefaultTimelines: Difficulty?
        get() = (draft?.toChart() ?: loaded?.chart)?.let(SongExport::defaultTimelinesOf)

    /** Project settings: export with the difficulty's default speeds and perfect sizes. */
    fun changeUseDefaultTimelines(value: Boolean) {
        useDefaultTimelines = value
        saveProject()
    }

    /** The editor state now, for the project. */
    private fun editorState() = EditorState(
        positionSeconds = Math.round((editorSeconds ?: songSeconds) * 1000) / 1000.0,
        mode = mode.name,
        snap = snap.name,
        tool = editTool.name,
        editScale = editScale,
        scrollScale = scrollScale,
        rate = rate,
        metronome = metronome,
        hitSounds = hitSounds,
    )

    private fun applyEditorState(e: EditorState) {
        e.snap?.let { name -> BeatSnap.entries.firstOrNull { it.name == name } }?.let(::changeSnap)
        e.tool?.let { name -> EditTool.entries.firstOrNull { it.name == name } }
            ?.takeIf { it != EditTool.Rail || deluxe }?.let(::selectTool)
        e.scrollScale?.takeIf { it in 0.4..12.0 }?.let(::changeScrollScale)
        editScale = e.editScale?.takeIf { it in 0.4..12.0 } ?: scrollScale
        e.rate?.takeIf { it in 0.5..1.0 }?.let(::changeRate)
        e.metronome?.let { metronome = it }
        e.hitSounds?.let { hitSounds = it }
        e.mode?.let { name -> PlayMode.entries.firstOrNull { it.name == name } }?.let(::selectMode)
        if (e.positionSeconds > 0) seekTo(e.positionSeconds)
    }

    /** The project's settings now; [ProjectSettings.music] and [ProjectSettings.artwork] are the files as last copied. */
    private fun projectSettings(): ProjectSettings? {
        if (loaded == null) return null
        val t = playfield?.timing ?: timing ?: return null
        return ProjectSettings(
            song = song.copy(title = song.title?.takeUnless { it == "New chart" }),
            bpm = t.bpm,
            offsetSeconds = t.offsetSeconds,
            tempoChanges = t.changes,
            tempoConfirmed = !needsTempo,
            barStartBeat = barStartBeat,
            music = projectMusic,
            artwork = projectArtwork,
            useDefaultTimelines = useDefaultTimelines,
            editor = editorState(),
        )
    }

    /**
     * Writes the open project if anything changed (or always with [force]): the chart with the
     * edits, the settings, and the music or cover when they were picked again. Safe to call often.
     */
    fun saveProject(force: Boolean = false) {
        val uri = projectUri ?: return
        // An autosave waits for the one running (a big music file can take a while to copy).
        if (projectSaving && !force) return
        val chart = draft?.toChart() ?: loaded?.chart ?: return
        val settings = projectSettings() ?: return
        // Music that failed to load keeps the project's copy; only "no music" removes it.
        val musicSource = audioSourceUri ?: projectMusicSource.takeUnless { musicRemoved }
        val musicName = audioName
        val artSource = artworkUri
        val last = savedSettings
        // The position alone counts only once the music is paused, and only if it moved a little.
        val moved = last == null || !isPlaying && kotlin.math.abs(last.editor.positionSeconds - settings.editor.positionSeconds) > 0.5
        val same = last != null && last.copy(editor = last.editor.copy(positionSeconds = 0.0)) ==
            settings.copy(editor = settings.editor.copy(positionSeconds = 0.0))
        if (!force && musicSource == projectMusicSource && artSource == projectArtworkSource && same && !moved && chart == savedChart) return
        savesRunning++
        viewModelScope.launch {
            try {
                saveLock.withLock {
                    // Checked again here: a save that ran meanwhile may have copied the files already.
                    val musicChanged = musicSource != projectMusicSource
                    val artChanged = artSource != projectArtworkSource
                    val written = withContext(Dispatchers.IO) {
                        var s = settings
                        if (musicChanged) s = s.copy(music = projects.copyMusic(uri, musicSource, musicName))
                        if (artChanged) s = s.copy(artwork = projects.copyArtwork(uri, artSource))
                        projects.save(uri, s, chart)
                        s
                    }
                    // The project may have been closed or replaced meanwhile.
                    if (projectUri == uri) {
                        projectMusic = written.music
                        projectMusicSource = musicSource
                        projectArtwork = written.artwork
                        projectArtworkSource = artSource
                        savedSettings = written
                        savedChart = chart
                        projectSavedAt = System.currentTimeMillis()
                        projectError = null
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (projectUri == uri) projectError = "Could not save the project: ${e.message ?: e}"
            } finally {
                savesRunning--
            }
        }
    }

    // --- version history ---

    /** The open project's kept versions, newest first (see [refreshVersions]). */
    var versions by mutableStateOf<List<ProjectVersion>>(emptyList()); private set
    var versionsLoading by mutableStateOf(false); private set
    /** True while an older version is being restored. */
    var restoring by mutableStateOf(false); private set
    /** When the last automatic version was tried (System.currentTimeMillis). */
    private var lastVersionAt = 0L

    /**
     * Keeps the project as saved on disk as a version, after the saves already started (they hold
     * [saveLock] first). Automatic kinds are skipped when nothing changed since the newest version.
     */
    private fun keepVersion(kind: VersionKind, label: String? = null, announce: Boolean = false) {
        val uri = projectUri ?: return
        viewModelScope.launch {
            try {
                val kept = saveLock.withLock { withContext(Dispatchers.IO) { projects.keepVersion(uri, kind, label) } }
                if (projectUri != uri) return@launch
                if (announce) message = if (kept != null) "Version kept" else "Nothing to keep yet"
                if (kept != null) refreshVersions()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (announce && projectUri == uri) message = "Could not keep the version: ${e.message ?: e}"
            }
        }
    }

    /** Saves the project now and keeps it as a version, with an optional name. */
    fun saveVersion(label: String) {
        if (projectUri == null) return
        saveProject(force = true)
        keepVersion(VersionKind.Named, ProjectHistory.cleanLabel(label), announce = true)
    }

    /** Reads the list of versions again (in the background). */
    fun refreshVersions() {
        val uri = projectUri ?: return
        versionsLoading = true
        viewModelScope.launch {
            try {
                val list = saveLock.withLock { withContext(Dispatchers.IO) { projects.versions(uri) } }
                if (projectUri == uri) versions = list
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (projectUri == uri) message = "Could not read the history: ${e.message ?: e}"
            } finally {
                versionsLoading = false
            }
        }
    }

    fun deleteVersion(v: ProjectVersion) {
        val uri = projectUri ?: return
        versions = versions.filter { it.info != v.info }
        viewModelScope.launch {
            try {
                saveLock.withLock { withContext(Dispatchers.IO) { projects.deleteVersion(uri, v.info.fileName) } }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Could not delete the version: ${e.message ?: e}"
            }
            if (projectUri == uri) refreshVersions()
        }
    }

    /**
     * Goes back to [v]: the project as it is now is kept first (as a "before restore" version, so
     * this can be undone), then the version's chart and settings replace the open ones. The music,
     * the cover, the song id and where the editor is stay. [onRestored] runs once it is done.
     */
    fun restoreVersion(v: ProjectVersion, onRestored: () -> Unit) {
        val uri = projectUri ?: return
        if (restoring) return
        if (isPlaying) pause()
        restoring = true
        saveProject(force = true)
        viewModelScope.launch {
            try {
                saveLock.withLock { withContext(Dispatchers.IO) { projects.keepVersion(uri, VersionKind.BeforeRestore) } }
                if (projectUri != uri) return@launch
                applyVersion(v)
                message = "Version restored. The one before is in the history."
                refreshVersions()
                onRestored()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (projectUri == uri) message = "Could not restore the version: ${e.message ?: e}"
            } finally {
                restoring = false
            }
        }
    }

    /** Opens [chart] with a project's [settings]: its song, tempo and the tempo page's state. */
    private fun applyProject(chart: BeatstarChart, name: String, settings: ProjectSettings) {
        applyLoaded(LoadedChart(chart, name, settings.bpm, song = settings.song, offsetSeconds = settings.offsetSeconds, tempoChanges = settings.tempoChanges))
        needsTempo = !settings.tempoConfirmed
        barStartBeat = settings.barStartBeat
    }

    private fun applyVersion(v: ProjectVersion) {
        val current = projectSettings() ?: v.settings
        val s = ProjectHistory.restoredSettings(v.settings, current)
        // Close the player without its usual save: the old chart is already saved and kept.
        val uri = projectUri
        projectUri = null
        stopPlayer()
        projectUri = uri
        applyProject(v.chart, projectName ?: "", s)
        // Back where the editor was before the restore.
        pendingEditorState = s.editor
        startPlayer()
        // The restored song is written now (and the next autosaves compare with it).
        savedSettings = null
        savedChart = null
        saveProject(force = true)
    }

    companion object {
        const val BEATS_PER_BAR = 4

        /** How long the play field keeps redrawing after the music stops or the last touch. */
        private const val KEEP_DRAWING_NANOS = 500_000_000L

        /** Used until the tempo page sets the real tempo. */
        const val PLACEHOLDER_BPM = 120.0
        // A new key: the old setting compensated a delay that the click player now handles itself.
        private const val PREF_SCRUB_SOUND = "scrubSound"
        private const val PREF_VIBRATE_METRONOME = "vibrateMetronome"
        private const val PREF_VIBRATE_NOTES = "vibrateNotes"
        private const val PREF_SYNC_DIAGNOSTICS = "syncDiagnostics"
        /** Followed by the output device's key (see [AudioOutput.Device.key]). */
        private const val PREF_AUDIO_DELAY = "audioDelayMs:"
        val AUDIO_DELAY_RANGE = -100..500
        private const val PREF_TAP_DELAY = "tapDelayMs"
        val TAP_DELAY_RANGE = -200..300
        /** The calibration metronome's tempo. */
        const val CALIBRATION_BPM = 120.0
        /** Seconds from where the music last started within which [back] goes to the song's start. */
        private const val BACK_TO_SONG_START = 0.5
        private const val AUTOSAVE_MS = 3000L
        /** How often an automatic version is kept while a project is open (if the song changed). */
        private const val AUTO_VERSION_MS = 10 * 60 * 1000L
    }

    override fun onCleared() {
        scrubber?.release()
        scrubber = null
        clicks?.release()
        clicks = null
        buzzer?.release()
        buzzer = null
        cueScheduler = null
        audioOutput.release()
        player?.release()
        player = null
    }
}
