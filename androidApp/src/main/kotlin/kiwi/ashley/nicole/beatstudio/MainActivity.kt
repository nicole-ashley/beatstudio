package kiwi.ashley.nicole.beatstudio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kiwi.ashley.nicole.beatstudio.platform.AndroidPlatform
import kiwi.ashley.nicole.beatstudio.ui.App

/** The Android shell: the app's [App] with the Android platform services. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { App(AndroidPlatform.get(applicationContext), AndroidPlatform.updater(applicationContext)) }
    }
}
