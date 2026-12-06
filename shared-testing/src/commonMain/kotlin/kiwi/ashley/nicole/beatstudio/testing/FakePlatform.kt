package kiwi.ashley.nicole.beatstudio.testing

import kiwi.ashley.nicole.beatstudio.platform.AppInfo
import kiwi.ashley.nicole.beatstudio.platform.PlatformServices

/** [PlatformServices] made of fakes; each part can be replaced. [nanos] is the clock. */
class FakePlatform(
    val files: FakeFiles = FakeFiles(),
    val decoder: FakeAudioDecoder = FakeAudioDecoder(),
    val vorbis: FakeVorbisEncoder = FakeVorbisEncoder(),
    val pcmOut: FakePcmOutFactory = FakePcmOutFactory(),
    val http: FakeHttp = FakeHttp(),
    val installer: FakeAppInstaller? = FakeAppInstaller(),
    val video: FakeVideoSource? = FakeVideoSource(),
    val app: AppInfo = AppInfo("0.1.0", 1, listOf("arm64-v8a"), installer = null),
) {
    val stores = mutableMapOf<String, FakeKeyValueStore>()
    val haptics = mutableListOf<FakeHaptics>()
    val routes = mutableListOf<FakeAudioRoute>()
    var nanos = 0L

    val services = PlatformServices(
        files = files,
        settings = { name -> stores.getOrPut(name) { FakeKeyValueStore() } },
        audioDecoder = decoder,
        vorbis = vorbis,
        pcmOut = pcmOut,
        audioRoute = { onChange -> FakeAudioRoute(onChange).also { routes += it } },
        haptics = { FakeHaptics().also { haptics += it } },
        http = http,
        app = app,
        installer = installer,
        video = video,
        nanoTime = { nanos },
    )
}
