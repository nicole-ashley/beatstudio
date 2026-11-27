package app.beatcomposer.player

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import app.beatcomposer.core.moonscraper.RailMode
import app.beatcomposer.core.play.PlaySession
import app.beatcomposer.core.play.Playfield
import app.beatcomposer.core.play.SongTiming

enum class PlayMode { Watch, Play }

class PlayerViewModel(app: Application) : AndroidViewModel(app) {
    private val loader = SongLoader(app)

    var loaded by mutableStateOf<LoadedChart?>(null); private set
    var audioUri by mutableStateOf<Uri?>(null); private set
    var audioName by mutableStateOf<String?>(null); private set
    var bpmText by mutableStateOf("")
    var railMode by mutableStateOf(RailMode.StartLane)
    var error by mutableStateOf<String?>(null)

    // Player state
    var playfield by mutableStateOf<Playfield?>(null); private set
    var session by mutableStateOf<PlaySession?>(null); private set
    var mode by mutableStateOf(PlayMode.Watch)
    var isPlaying by mutableStateOf(false); private set
    var songSeconds by mutableDoubleStateOf(0.0); private set
    var audioOffsetMs by mutableIntStateOf(0)
    var scrollScale by mutableDoubleStateOf(2.4)
    var rate by mutableDoubleStateOf(1.0); private set
    /** Bumped every frame so the play field redraws. */
    var frame by mutableIntStateOf(0); private set

    private var player: ExoPlayer? = null
    private var clock = PlaybackClock(null)
    private var lastChartUri: Uri? = null

    val bpm: Double? get() = bpmText.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    val canStart: Boolean get() = loaded != null && bpm != null

    fun openChart(uri: Uri) = guard {
        lastChartUri = uri
        setLoaded(loader.loadChart(uri, railMode))
    }

    fun openSongFolder(uri: Uri) = guard { setLoaded(loader.loadSongFolder(uri)) }

    fun openInfo(uri: Uri) = guard {
        val info = loader.loadInfo(uri)
        info.bpm?.let { bpmText = formatBpm(it) }
        loaded = loaded?.copy(title = info.title ?: loaded?.title, artist = info.artist ?: loaded?.artist)
    }

    fun openAudio(uri: Uri) {
        audioUri = uri
        audioName = loader.displayName(uri)
    }

    fun changeRailMode(newMode: RailMode) {
        railMode = newMode
        lastChartUri?.let { uri -> if (loaded?.sourceName?.endsWith(".chart") == true) openChart(uri) }
    }

    private fun setLoaded(chart: LoadedChart) {
        loaded = chart
        chart.bpm?.let { bpmText = formatBpm(it) }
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
        playfield = Playfield(chart, timing, scrollScale)
        session = PlaySession(chart, timing)
        val uri = audioUri
        player = uri?.let {
            ExoPlayer.Builder(getApplication<Application>()).build().apply {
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

    fun stopPlayer() {
        player?.release()
        player = null
        isPlaying = false
        playfield = null
        session = null
    }

    fun togglePlay() = if (isPlaying) pause() else play()

    fun play() {
        if (playfield == null) return
        player?.play()
        clock.start()
        isPlaying = true
    }

    fun pause() {
        player?.pause()
        clock.pause()
        isPlaying = false
    }

    fun seekTo(seconds: Double) {
        val s = seconds.coerceAtLeast(0.0)
        player?.seekTo((s * 1000).toLong())
        clock.seek(s)
        songSeconds = s
        // Judging restarts from the new position.
        val pf = playfield ?: return
        session = PlaySession(pf.chart, pf.timing)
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
        audioOffsetMs = ms
        val pf = playfield ?: return
        val timing = SongTiming(pf.timing.bpm, ms / 1000.0)
        playfield = Playfield(pf.chart, timing, scrollScale)
        session = PlaySession(pf.chart, timing)
    }

    /** Called once per frame while the player screen is shown. */
    fun onFrame() {
        val t = clock.now()
        songSeconds = t
        session?.update(t)
        val pf = playfield
        if (isPlaying && pf != null && player == null && t > pf.lengthSeconds + 2) pause()
        frame++
    }

    fun now(): Double = clock.now()

    override fun onCleared() {
        player?.release()
        player = null
    }
}
