package kiwi.ashley.nicole.beatstudio.platform

/** How a [PcmOut] plays: mono 16-bit at [sampleRate], in chunks of [chunkFrames]. */
data class PcmSpec(
    val sampleRate: Int = 48000,
    val chunkFrames: Int = 240,
    /** Music (scrubbing) rather than sound effects (clicks). */
    val music: Boolean = false,
    /** Chunks queued ahead in the output, or null for the platform's choice. Fewer follow the input more closely. */
    val bufferedChunks: Int? = null,
    /** Whether [PcmSource.render] needs the time each chunk is heard. */
    val timed: Boolean = false,
    /**
     * Chunks the output keeps running (silent) after the source becomes idle, ready for the next
     * sound; then it stops until [PcmOut.wake]. Null: it never stops.
     */
    val keepRunningChunks: Int? = null,
)

/** Fills a [PcmOut]'s chunks, on the output's own thread. */
interface PcmSource {
    /** True when there is nothing to play. */
    val idle: Boolean

    /**
     * Fills [out] ([PcmSpec.chunkFrames] samples). With [PcmSpec.timed], [heardAtNanos] is when
     * its first frame will be heard, on [PlatformServices.nanoTime]; else 0.
     */
    fun render(out: ShortArray, heardAtNanos: Long)
}

/**
 * A low-latency audio output fed chunk by chunk by a [PcmSource] on a thread of its own. No common
 * code runs on the platform's real-time audio thread: chunks are pushed to the platform's buffer.
 */
interface PcmOut {
    /** The source has something to play again (after it was idle). */
    fun wake()

    fun release()
}

/** Opens a [PcmOut] that starts pulling from [source] at once. */
fun interface PcmOutFactory {
    fun open(spec: PcmSpec, source: PcmSource): PcmOut
}
