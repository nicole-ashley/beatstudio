package kiwi.ashley.nicole.beatstudio.platform

import android.content.Context
import android.media.MediaMetadataRetriever

/** [AudioTagReader] with MediaMetadataRetriever. */
class MediaTagReader(private val context: Context) : AudioTagReader {
    override fun readTags(ref: DocRef): AudioTags {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, ref.toUri())
            fun tag(key: Int) = retriever.extractMetadata(key)?.trim()?.takeIf { it.isNotEmpty() }
            AudioTags(
                tag(MediaMetadataRetriever.METADATA_KEY_TITLE),
                tag(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: tag(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                retriever.embeddedPicture,
            )
        } catch (e: Exception) {
            AudioTags.NONE
        } finally {
            retriever.release()
        }
    }
}
