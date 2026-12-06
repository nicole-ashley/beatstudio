# Beatstudio

An Android app to create, edit and test Beatstar custom charts, and export them as mod song folders
for the Beatstar replacement and Beatclone mods.

## Modules

| Module | What it is |
| --- | --- |
| `core` | Pure Kotlin (JVM), no Android: chart model and formats (ChartProto, UnityFS bundles, Moonscraper `.chart`), Wwise audio, editing, tempo, checks, play logic, projects and export. |
| `app` | Jetpack Compose app. |

## Build

Requirements: JDK 17 or newer, and the Android SDK for the app.

```sh
./gradlew :core:test          # core tests, no Android SDK needed
./gradlew :app:assembleDebug  # APKs in app/build/outputs/apk/debug/
```

`assembleDebug` builds one APK per ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) and a universal
one. Without the Android SDK, set `BEATSTUDIO_CORE_ONLY=1` to build only `core`.

The native Vorbis encoder (`app/src/main/cpp`) downloads libogg 1.3.5 and libvorbis 1.3.7 on the first
build, so that build needs internet.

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

`.github/workflows/build.yml` runs the core tests and `assembleRelease`:

| Event | Output | Version | App ID |
| --- | --- | --- | --- |
| Pull request | APK artifacts, linked from a PR comment | `<next>-pr<N>.<run>` | `kiwi.ashley.nicole.beatstudio.pr<N>` |
| Push to `main` | Beta pre-release `v<next>-beta.<commits>` (newest 5 kept) | `<next>-beta.<commits>` | `kiwi.ashley.nicole.beatstudio` |
| Tag `vX.Y.Z` | Release | `X.Y.Z` | `kiwi.ashley.nicole.beatstudio` |

`<next>` is the minor version after the latest `vX.Y.Z` tag (`0.1.0` before the first), `<commits>` the
commits since that tag. The versionCode is the workflow run number.

The app updates itself from these releases (About page). The Stable channel sees `vX.Y.Z` releases,
Beta sees betas too. Installs from a store or app manager (Google Play, F-Droid, Obtainium...) are not
offered updates. PR and development builds never update.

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
BEATSTUDIO_SAMPLES=/path/to/bundles ./gradlew :core:test
```

Chart bundles must re-encode byte for byte, community chart and audio bundles must be rebuilt byte for
byte, and audio bundles are converted to Ogg in `core/build/sample-ogg/`.

## Using the app

### Projects

Each song is a project: a folder inside the **projects folder** you pick on first use. The first page
lists projects under **Continue a project**; **Hide** takes one off the list. Projects save
automatically.

**Start a new project** offers:

- **From YouTube Music**: search, preview, then **Use this song** to download its audio and cover.
  Uses NewPipe Extractor and may break when YouTube changes; for sideloading only.
- **From a local audio file**: title, artist and cover come from its tags.
- **From an existing chart**: a Moonscraper `.chart` or a `chart.bundle`, then pick the music (an audio
  file, an `audio.bundle`, a game cache `__data` file or a `.wem`).
- **From a mod song folder**: `info.json`, `chart.bundle` and `audio.bundle`.

The tempo page opens when the chart has no tempo or offset. For a lone `chart.bundle`, the app
estimates the offset from the music.

A project folder holds:

| File | What it is |
| --- | --- |
| `project.json` | Song details, tempo, difficulty, Deluxe, song id, export options and editor state |
| `chart.json` | The chart with exact beats |
| `music.*` | A copy of the music |
| `artwork.*` | A copy of the cover |
| `history/` | Earlier versions |

Audio and tap delays are app settings, not project settings; the audio delay is kept per output device.

**History** (**Project settings > Versions**): a version is kept when the project opens, every 10
minutes while it changes, and on **Keep version**. **Restore** brings back the chart, tempo and song
details, and keeps the current state as a version first. Automatic versions are thinned: newest 10,
then one per day for 30 days, then one per week.

### Editor

Modes: **Edit**, **Test** and **Record**. While paused, drag the track or the position bar to scrub.
The back button next to Play returns to where you last pressed play.

- **Project** (Project settings): title, artist, song id, cover, music, colours, difficulty, Deluxe,
  default speed and perfect tables for export, tempo and history.
- The gear (Editor settings): music speed, recording snap, audio and tap delays, metronome and note
  sounds and vibration, scrub sound and scroll time.
- **Export**: **Beatstar (mod song folder)** or **Moonscraper .chart**. Before writing a `.chart`, the
  app warns about notes it cannot store exactly.

### Tempo

1. **Find the tempo in the music**: detects the BPM, offset and tempo changes.
2. **Or tap the tempo**: tap along; it shows the expected drift over 3 minutes.
3. **Check and fine-tune**: metronome, BPM, audio offset, **Put the grid on the music's hits**,
   **First beat of the bar**, and **Read the BPM from an info.json**.
4. **Tempo changes**: **Add a tempo change** at the paused position.

Beatstar has one BPM per song, so the export flattens tempo changes; notes keep their time. When the
tempo changes, notes can **Stay on their beats** or **Stay at their time**.

### Record

The red record button plays and records. A short touch makes a tap, a longer one a hold, a flick a
swipe, and moving to another lane a rail. Notes snap to the grid. Recording makes no effects.

The audio delay (per output device) and the tap delay correct timing. **Calibrate** plays a clicking,
vibrating metronome: use **Vibrate sooner** or **Vibrate later** until they match. While recording,
**Correct** adjusts the tap delay when your touches are consistently off the beat.

### Test

Touches are judged (Perfect+, Perfect, Great, Miss) and scored like the game (`GameScore` in `core`):

- A song is worth 50,000 (Normal), 75,000 (Hard) or 100,000 (Extreme); each stage end adds 2,000.
- A note scores Perfect+ 100%, Perfect 80%, Great 40%, times the multiplier.
- The multiplier steps up at streaks of 10, 25, 50 and 100 (x5 at 100 is a guess). A Great drops it
  back one step, a Miss to x1.

**Tap timing** (`TapTimings` in `core`) uses your taps to flag passages and notes that seem off the
music: orange from 15 ms (30 ms for a single note), red from 30 ms (50 ms). **Next** jumps to the next one.

Hit windows and scroll speed are approximations.

### Edit

Tools: **Select**, **Tap**, **Hold**, **Rail**, **Mark** (stage ends, speed, perfect size and effects)
and **Erase**. Pinch to zoom. With Select, long press for multi-selection, or use **Stage** or
**From here** to select a section, then copy and paste. Without **Deluxe**, rails and diagonal swipes
are unavailable.

**Chart checks** mark problems in red; **⚠ issues** jumps to the next one. Limits (`CheckLimits` in
`core`) are our own, not the game's:

| Difficulty | Same-lane gap | Swipe after a hold | Notes per second (over 4 s) |
|---|---|---|---|
| Normal | 200 ms | 300 ms | 4.0 |
| Hard | 150 ms | 250 ms | 5.5 |
| Extreme | 100 ms | 200 ms | 7.5 |

**N notes · stats** under the scrub bar shows chart statistics (`ChartStats` in `core`).

## Exporting to Beatstar

**Export > Beatstar (mod song folder)** writes a folder into `beatstar/songs`:

- `info.json`: song details, BPM, stage count, max score and type (`Promode` for Deluxe charts; the game
  fails with error 948377998 on a `Regular` chart with a rail). Re-export with the same id to update.
- `chart.bundle`: byte for byte what the community converter makes. The audio offset is applied by
  moving the notes, or by adding silence when the app encodes the audio.
- `audio.bundle`: Wwise audio is reused as is. Other audio is encoded with libvorbis at 44.1 kHz and
  rewritten as Wwise Vorbis (`WwiseVorbisWriter` in `core`). Without the native library, the app
  writes 48 kHz PCM instead.
- `config.json`: the song's colours (**Project settings > Colours**), or only title and artist.
- `artwork.bundle`: the cover as a 512 x 512 ETC1 texture.

**Export & play** exports, then opens the game (the Beatstar replacement mod, or the app picked with
**Choose game**). If the game was already running, tap **Support** in its menu to reload songs.

A new chart gets five equal stages with the Normal default speeds and perfect sizes.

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

### Moonscraper conventions

| Moonscraper | Beatstar |
| --- | --- |
| Green, red, yellow notes (frets 0, 1, 2) | Lanes 1, 2, 3; length > 0 makes a hold |
| Global event `section ...` | Stage end (1 to 5) |
| Other global events (`LargeDrop`, `Clap`...) | Effects |
| Local event `u1`, `dl2`... | Swipe on the note (or the end of a hold) in that lane |
| `/1`, `/2`, `/s1` ... `/e` | Note size |
| `s050`, `p075` | Speed 0.50, perfect size 0.75 |
| `h1>2` | Rail point: current system uses the lane the hold started in; legacy uses the lane it is in now |
| `n2+192` | Extra note in lane 2, 192 ticks long (can overlap rails) |

Tokens can be combined with commas in one event. BPM changes are flattened to the first BPM.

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

Third-party licence texts are in `app/src/main/assets/licenses/` and on the About page:

| Component | Licence |
| --- | --- |
| NewPipe Extractor | GPL-3.0 |
| nanojson, JSR 305 annotations, AndroidX, Jetpack Compose, Media3, Kotlin, kotlinx.coroutines | Apache-2.0 |
| jsoup | MIT |
| Rhino | MPL-2.0 |
| Protocol Buffers, libogg, libvorbis, ww2ogg | BSD-3-Clause |
| desugar_jdk_libs (OpenJDK) | GPL-2.0 with Classpath Exception |

When a dependency is added or updated, update this table and the list in `ui/AboutScreen.kt`.

The `finecomb` review skill in `.agents/skills/` is a third-party contributor tool (Apache-2.0); it is
not part of the app.

Beatstudio is an unofficial fan tool, not affiliated with or endorsed by the makers of Beatstar or Beatclone.
