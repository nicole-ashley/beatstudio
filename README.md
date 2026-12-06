# Beatstudio

An Android app to create, edit and test Beatstar custom charts, and export them as mod song folders
for Beatstar mods.

<p>
  <img src="docs/screenshots/editor.png" width="24%" alt="Editor">
  <img src="docs/screenshots/test.png" width="24%" alt="Test mode">
  <img src="docs/screenshots/colours.png" width="24%" alt="Song colours">
  <img src="docs/screenshots/tempo.png" width="24%" alt="Tempo page">
</p>

## Modules

| Module | What it is |
| --- | --- |
| `core` | Kotlin Multiplatform common code, no Android or JVM APIs: chart model and formats (ChartProto, UnityFS bundles, Moonscraper `.chart`), Wwise audio, editing, tempo, checks, play logic, projects and export. Targets: JVM, and iOS (compile check only). |
| `shared` | Kotlin Multiplatform code that uses the platform: the interfaces each platform implements (`platform/`: files, settings, pictures, audio decoding, playback and output, Vorbis, HTTP, app install, video import, file pickers, keeping the screen on, dates as text, licence texts) and the code built on them: the ViewModels, projects, song loading and all the screens (Compose Multiplatform, `ui/`). Targets: Android, JVM (tests), and iOS (compile check only). |
| `shared-testing` | Fakes of the `shared` platform interfaces, and the contract suites every implementation must pass (`testing/contract/`). |
| `androidApp` | The Android app shell (`MainActivity` shows `App` from `shared`), and the Android implementations of the `shared` interfaces (`platform/`, with the larger ones in `storage/`, `player/`, `online/` and `update/`). |

CI compiles `core` and `shared` for iOS on Linux, so a JVM-only call in common code fails the build, and
`tools/ci/check_imports.sh` rejects `android.*` imports outside `androidApp`. The rules for
new code are in [CLAUDE.md](CLAUDE.md).

## Build

Requirements: JDK 17 or newer, and the Android SDK for the app.

```sh
./gradlew :core:jvmTest :shared:jvmTest                            # tests, no Android SDK needed
./gradlew koverXmlReport                # the same tests with coverage, in build/reports/kover/report.xml
./gradlew :core:compileKotlinIosArm64 :shared:compileKotlinIosArm64   # iOS compile check
./gradlew :androidApp:assembleDebug     # APKs in androidApp/build/outputs/apk/debug/
```

`assembleDebug` builds one APK per ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) and a universal
one. Without the Android SDK, set `BEATSTUDIO_CORE_ONLY=1` to build only `core` and `shared`.

The native Vorbis encoder (`androidApp/src/main/cpp`) downloads libogg 1.3.5 and libvorbis 1.3.7 on the first
build, so that build needs internet.

### Contract tests

Each platform interface has a contract suite in `shared-testing/.../testing/contract`: the behaviour every
implementation must have. The fakes run them in `:shared:jvmTest`. The Android adapters run them on Robolectric
(files, settings, cache) and on a device or emulator (audio decoding, Vorbis, playback, haptics):

```sh
./gradlew :androidApp:testDebugUnitTest --tests '*ContractTest*'   # Robolectric
./gradlew :androidApp:connectedDebugAndroidTest                    # needs a device or emulator
```

`.github/workflows/device-tests.yml` runs both, on demand and on pull requests that change the adapters or the
contracts.

### Screenshots

The images above come from `androidApp/src/test/.../ReadmeScreenshots.kt` (Roborazzi, a made-up chart).
To update them:

```sh
./gradlew :androidApp:recordRoborazziDebug   # writes docs/screenshots/
```

### Release signing

`assembleRelease` signs with these Gradle properties (for example in `~/.gradle/gradle.properties`);
without them the release APKs are unsigned. The store path is relative to the repo root or absolute.

```properties
beatstudioStoreFile=beatstudio-release.jks
beatstudioStorePassword=...
beatstudioKeyAlias=beatstudio
beatstudioKeyPassword=...   # defaults to the store password
```

`beatstudioVersionCode`, `beatstudioVersionName`, `beatstudioAppIdSuffix` and `beatstudioAppName`
override the version, app ID and app name.

### CI

`.github/workflows/build.yml` runs the import check, the `core` and `shared` tests, their iOS compile check and
`assembleRelease`:

| Event | Output | Version | App ID |
| --- | --- | --- | --- |
| Pull request | APK artifacts, linked from a PR comment | `<next>-pr<N>.<run>` | `kiwi.ashley.nicole.beatstudio.pr<N>` |
| Push to `main` | Beta pre-release `v<next>-beta.<commits>` (newest 5 kept) | `<next>-beta.<commits>` | `kiwi.ashley.nicole.beatstudio` |
| Tag `vX.Y.Z` | Release | `X.Y.Z` | `kiwi.ashley.nicole.beatstudio` |

`<next>` is the minor version after the latest `vX.Y.Z` tag (`0.1.0` before the first), `<commits>` the
commits since that tag. The versionCode is the workflow run number.

The `core` and `shared` tests run with coverage (Kover). Each build of `main` keeps the report as the `coverage`
artifact. On a pull request, a second comment lists the uncovered lines, instructions, branches and functions and
their change against `main`, and the build fails if the uncovered lines go up.

Repository secrets:

| Secret | Use |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | Release keystore, base64 |
| `RELEASE_KEYSTORE_PASSWORD` | Keystore password |
| `RELEASE_KEY_ALIAS` | Key alias (optional with one key) |
| `RELEASE_KEY_PASSWORD` | Key password, if different |
| `PR_KEY_SEED` | Random secret; each PR's signing key is derived from it and the PR number (`tools/ci/pr_keystore.py`) |

Without `PR_KEY_SEED`, PR APKs are unsigned. Beta and release builds fail without the release key.

### Test data

The repository holds only our own test data: `.chart` fixtures and synthetic bundles. **Never commit
game or community bundles.** To check against real bundles, keep them outside the repository and run:

```sh
BEATSTUDIO_SAMPLES=/path/to/bundles ./gradlew :core:jvmTest
```

Chart bundles must re-encode byte for byte, community chart and audio bundles must be rebuilt byte for
byte, and audio bundles are converted to Ogg in `core/build/sample-ogg/`.

## Export format

A mod song folder in `beatstar/songs`, read by both mods:

| File | Contents |
| --- | --- |
| `info.json` | Song details, BPM, stage count, max score, type (`Regular` or `Promode`) |
| `chart.bundle` | The chart (Unity 2019.4, uncompressed), byte for byte like the community converter's |
| `audio.bundle` | A Wwise bank with one Wwise Vorbis `.wem` |
| `config.json` | Song colours (`SongTemplate` format) |
| `artwork.bundle` | The cover, 512 x 512 ETC1 |

## Tools

`tools/inspect_bundles.py` (Python 3) lists the contents of Unity bundles or game cache files:

```sh
python3 tools/inspect_bundles.py /path/to/UnityCache
```

## Chart format in brief

- A chart is a ChartProto protobuf message in the `m_Script` of a TextAsset in `chart.bundle`. Lists
  are one length-delimited field holding length-prefixed items.
- Offsets are float32 beats at the song's single BPM (from `info.json`).
- Notes: tap (1), hold (2) and rail (5), with optional swipe (1 to 8; diagonals are Deluxe) and size.
- `ProtoLayout` reproduces both the game's and the community converter's layouts (see `ChartProtoTest`).

## Moonscraper

Beatstudio can open and write Moonscraper `.chart` files, so a chart can go back and forth between the
two. Moonscraper has no rails, swipes or Beatstar settings, so a `.chart` stores them as events (the
community's conventions). In Beatstudio they are ordinary notes and settings that you edit directly.

| Beatstar | In a `.chart` |
| --- | --- |
| Lanes 1, 2, 3 | Green, red, yellow notes (frets 0, 1, 2) |
| Hold | A sustain |
| Rail | A sustain, plus an `h1>2` event at each point |
| Swipe | Local event `u1`, `dl2`... in the note's lane (on a hold, at its end) |
| Note size | `/1`, `/2`, `/s1` ... `/e` |
| Speed, perfect size | `s050`, `p075` (0.50, 0.75) |
| Stage end | Global event `section ...` |
| Effects | Other global events (`LargeDrop`, `Clap`...) |
| BPM changes | BPM markers |

Several tokens can share one event, separated by commas.

Differences to keep in mind:

- When opening a `.chart`, rail events can be read two ways: Current (`h1>2` names the lane the
  rail started in) or Legacy (the lane it is in at that moment). Beatstudio writes Current.
- BPM changes are kept and can be edited. They are flattened to the first BPM only in the Beatstar
  export, because the game has one BPM per song.
- Writing a `.chart` warns about notes it would not keep, such as a note in the lane where a hold
  or rail started while it is still going (Moonscraper shortens the sustain).

## Credits

The format knowledge comes from the open projects of ExternalAddress4401 (Beatstar-Site,
Protobuf-Parser-V2, Beatstar-Script-Android) and the Beatstar mods help site. Those projects have
no licence, so no code was copied.

The Wwise Vorbis converter is a Kotlin port of [ww2ogg](https://github.com/hcs64/ww2ogg) by Adam
Gashlin, with its packed codebooks, under its BSD licence.

YouTube search and downloads use [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor)
by Team NewPipe (GPL v3).

## Licence

Copyright © 2026 Nicole Ashley.

Beatstudio is free software: you can redistribute it and/or modify it under the terms of the GNU
General Public License as published by the Free Software Foundation, either version 3 of the
License, or (at your option) any later version. It is distributed in the hope that it will be
useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
FOR A PARTICULAR PURPOSE. See [LICENSE](LICENSE) for the full text.

SPDX: `GPL-3.0-or-later`.

Third-party licence texts are in `androidApp/src/main/assets/licenses/` and on the About page:

| Component | Licence |
| --- | --- |
| NewPipe Extractor | GPL-3.0 |
| nanojson, JSR 305 annotations, AndroidX, Jetpack Compose, Media3, Kotlin, kotlinx.coroutines, kotlinx.atomicfu | Apache-2.0 |
| jsoup | MIT |
| Rhino | MPL-2.0 |
| Protocol Buffers, libogg, libvorbis, ww2ogg | BSD-3-Clause |
| desugar_jdk_libs (OpenJDK) | GPL-2.0 with Classpath Exception |

When a dependency is added or updated, update this table and the list in `ui/AboutScreen.kt`.

The `finecomb` review skill in `.agents/skills/` is a third-party contributor tool (Apache-2.0); it is
not part of the app.

Beatstudio is an unofficial fan tool, not affiliated with or endorsed by the makers of Beatstar or Beatclone.
