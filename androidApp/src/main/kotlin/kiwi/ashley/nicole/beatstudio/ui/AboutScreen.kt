package kiwi.ashley.nicole.beatstudio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kiwi.ashley.nicole.beatstudio.R
import kiwi.ashley.nicole.beatstudio.core.reflowText
import kiwi.ashley.nicole.beatstudio.platform.AndroidPlatform

private const val SOURCE_URL = "https://github.com/nicole-ashley/beatstudio"

/** The app's own licence text, in assets/licenses (copied from the repository's LICENSE by the build). */
private const val APP_LICENCE = "GPL-3.0.txt"

/** A third-party component in the APK and its licence text in assets/licenses. */
private class Notice(val name: String, val licence: String, val file: String)

private val notices = listOf(
    Notice("NewPipe Extractor", "GPL-3.0", "GPL-3.0.txt"),
    Notice("nanojson", "Apache-2.0", "Apache-2.0.txt"),
    Notice("jsoup", "MIT", "jsoup.txt"),
    Notice("Rhino", "MPL-2.0", "rhino.txt"),
    Notice("Protocol Buffers", "BSD-3-Clause", "protobuf.txt"),
    Notice("JSR 305 annotations", "Apache-2.0", "Apache-2.0.txt"),
    Notice("libogg", "BSD-3-Clause", "libogg.txt"),
    Notice("libvorbis", "BSD-3-Clause", "libvorbis.txt"),
    Notice("ww2ogg", "BSD-3-Clause", "ww2ogg.txt"),
    Notice("AndroidX, Jetpack Compose, Media3", "Apache-2.0", "Apache-2.0.txt"),
    Notice("Kotlin, kotlinx.coroutines, kotlinx.atomicfu", "Apache-2.0", "Apache-2.0.txt"),
    Notice("desugar_jdk_libs (OpenJDK)", "GPL-2.0 with Classpath Exception", "desugar_jdk_libs.txt"),
)

/** About: version, copyright, the app's licence, updates and the third-party licences. */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    // A licence text open over the list: (title, file).
    var open by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
    val shown = open
    if (shown != null) {
        LicenceText(shown.first, shown.second, onBack = { open = null })
    } else {
        val context = LocalContext.current
        val updater = remember { AndroidPlatform.updater(context) }
        AboutPage(updater.installedVersion, updates = if (updater.updatable) ({ UpdateSection(updater) }) else null, onBack, onOpen = { title, file -> open = title to file })
    }
}

@Composable
internal fun AboutPage(
    version: String,
    /** The updates section; null for builds that never update. */
    updates: (@Composable () -> Unit)?,
    onBack: () -> Unit,
    onOpen: (title: String, file: String) -> Unit,
) {
    BackHandler { onBack() }
    val uriHandler = LocalUriHandler.current
    Column(Modifier.fillMaxSize().background(Palette.backdrop)) {
        PageHeader("About", onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("${stringResource(R.string.app_name)} $version", style = MaterialTheme.typography.titleMedium)
            Text("Copyright © 2026 Nicole Ashley", style = MaterialTheme.typography.bodyMedium)
            Text(
                "Free software under the GNU General Public License, version 3 or later. It comes with no warranty.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row {
                TextButton(onClick = { onOpen("GNU GPL v3", APP_LICENCE) }) { Text("Licence") }
                TextButton(onClick = { uriHandler.openUri(SOURCE_URL) }) { Text("Source code") }
            }
            if (updates != null) {
                Spacer(Modifier.height(8.dp))
                updates()
            }
            Spacer(Modifier.height(8.dp))
            Text("Third-party licences", style = MaterialTheme.typography.titleMedium)
            for (n in notices) {
                Column(Modifier.fillMaxWidth().clickable { onOpen(n.name, n.file) }.padding(vertical = 6.dp)) {
                    Text(n.name, style = MaterialTheme.typography.bodyMedium)
                    Text(n.licence, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun LicenceText(title: String, file: String, onBack: () -> Unit) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val blocks = remember(file) { reflowText(context.assets.open("licenses/$file").bufferedReader().use { it.readText() }) }
    Column(Modifier.fillMaxSize().background(Palette.backdrop)) {
        PageHeader(title, onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            for (block in blocks) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (line in block) {
                        Text(
                            line.text,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = if (line.centred) TextAlign.Center else TextAlign.Start,
                            modifier = Modifier.fillMaxWidth().padding(start = (line.level * 12).dp),
                        )
                    }
                }
            }
        }
    }
}
