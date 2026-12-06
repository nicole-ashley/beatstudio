package kiwi.ashley.nicole.beatstudio.testing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import kiwi.ashley.nicole.beatstudio.platform.DateText
import kiwi.ashley.nicole.beatstudio.platform.DocRef
import kiwi.ashley.nicole.beatstudio.platform.Picker
import kiwi.ashley.nicole.beatstudio.platform.Pickers
import kiwi.ashley.nicole.beatstudio.platform.Screen

/**
 * [Pickers] that answer each launch with the next of [answers] (null, as cancelled, when there is
 * none left). [launched] lists what each launch asked for: "file", "folder" or "create", and its input.
 */
class FakePickers : Pickers {
    val answers = ArrayDeque<DocRef?>()
    val launched = mutableListOf<Pair<String, Any>>()

    @Composable
    private fun <I : Any> picker(kind: String, onPicked: (DocRef?) -> Unit): Picker<I> {
        val callback = rememberUpdatedState(onPicked)
        return Picker { input ->
            launched += kind to input
            callback.value(answers.removeFirstOrNull())
        }
    }

    @Composable
    override fun rememberOpenFile(onPicked: (DocRef?) -> Unit): Picker<List<String>> = picker("file", onPicked)

    @Composable
    override fun rememberOpenFolder(onPicked: (DocRef?) -> Unit): Picker<Unit> = picker("folder", onPicked)

    @Composable
    override fun rememberCreateFile(mimeType: String, onPicked: (DocRef?) -> Unit): Picker<String> = picker("create", onPicked)
}

/** [Screen] that counts how many screens keep it on. */
class FakeScreen : Screen {
    var keptOn = 0
        private set

    @Composable
    override fun KeepOn() {
        DisposableEffect(Unit) {
            keptOn++
            onDispose { keptOn-- }
        }
    }
}

/** [DateText] in a fixed, plain form: "date <millis>" and "<minutes> min ago" against [now]. */
class FakeDateText : DateText {
    var now = 0L

    override fun dateTime(millis: Long) = "date $millis"

    override fun ago(millis: Long) = "${(now - millis) / 60_000} min ago"
}
