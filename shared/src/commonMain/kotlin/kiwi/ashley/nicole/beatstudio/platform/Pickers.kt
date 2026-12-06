package kiwi.ashley.nicole.beatstudio.platform

import androidx.compose.runtime.Composable

/** A system picker made by [Pickers]; [launch] opens it with [I] (file types, or a suggested name). */
fun interface Picker<I> {
    fun launch(input: I)
}

fun Picker<Unit>.launch() = launch(Unit)

/** The system's file and folder pickers. Each result arrives on the main thread, null when cancelled. */
interface Pickers {
    /** Picks a file to read, of the MIME types given to [Picker.launch] (first preferred). */
    @Composable
    fun rememberOpenFile(onPicked: (DocRef?) -> Unit): Picker<List<String>>

    /** Picks a folder the app may read and write, with what is in it. */
    @Composable
    fun rememberOpenFolder(onPicked: (DocRef?) -> Unit): Picker<Unit>

    /** Picks where to write a new file of [mimeType], with the name given to [Picker.launch] suggested. */
    @Composable
    fun rememberCreateFile(mimeType: String, onPicked: (DocRef?) -> Unit): Picker<String>
}
