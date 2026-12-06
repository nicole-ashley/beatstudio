package kiwi.ashley.nicole.beatstudio.platform

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable

/** [Pickers] with the Storage Access Framework's document pickers. */
object ActivityPickers : Pickers {
    @Composable
    override fun rememberOpenFile(onPicked: (DocRef?) -> Unit): Picker<List<String>> {
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { onPicked(it?.toDocRef()) }
        return Picker { types -> launcher.launch(types.toTypedArray()) }
    }

    @Composable
    override fun rememberOpenFolder(onPicked: (DocRef?) -> Unit): Picker<Unit> {
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { onPicked(it?.toDocRef()) }
        return Picker { launcher.launch(null) }
    }

    @Composable
    override fun rememberCreateFile(mimeType: String, onPicked: (DocRef?) -> Unit): Picker<String> {
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mimeType)) { onPicked(it?.toDocRef()) }
        return Picker { name -> launcher.launch(name) }
    }
}
