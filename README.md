# Beat Composer

An Android app to play, test, edit and create Beatstar custom charts, and export them in the
format the Beatstar mods (Beatstar replacement and Beatclone) load.

Status: **step 2 of 4**. The chart format core and a chart player/tester work. The editor
(step 3) and direct export to a mod song folder (step 4) come next.

## Modules

| Module | What it is |
| --- | --- |
| `core` | Pure Kotlin (JVM), no Android. Chart model, ChartProto encoder/decoder, UnityFS bundle reader, Moonscraper `.chart` reader and converter, and the play logic (timing, layout, judging). |
| `app` | Jetpack Compose app: load a chart and your own music, then watch or play it. |

## Build

Requirements: JDK 17 or newer. The app also needs the Android SDK (Android Studio installs it).

```sh
./gradlew :core:test          # format tests, no Android SDK needed
./gradlew :app:assembleDebug  # debug APK in app/build/outputs/apk/debug/
```

On a machine without the Android SDK, set `BEAT_COMPOSER_CORE_ONLY=1` to build and test only `core`.
CI builds both and attaches the debug APK to each run.

### Test data

The repository holds only test data we made ourselves: `.chart` fixtures and synthetic bundles
built in the tests. **Never commit game or community bundles.** To check the codec against real
bundles you own, keep them outside the repository and run:

```sh
BEAT_COMPOSER_SAMPLES=/path/to/bundles ./gradlew :core:test
```

Every chart bundle there must decode and re-encode byte for byte, and every audio bundle must convert
to Ogg Vorbis (written to `core/build/sample-ogg/` so you can listen to them). Without the variable,
those tests are skipped.

## Using the player

1. **Chart**: open a Moonscraper `.chart`, a Beatstar `chart.bundle`, or a mod song folder
   (`info.json` + `chart.bundle`). For `.chart` files you can switch between the current and the
   legacy rail systems.
2. **Tempo**: `.chart` files and song folders give the BPM. For a lone `chart.bundle`, type it or load `info.json`.
3. **Music**: pick an audio file (MP3, OGG, FLAC...) or Beatstar audio: an `audio.bundle`, a game cache
   `__data` file or a `.wem`. Wwise Vorbis audio is converted to Ogg Vorbis on the phone (a port of
   ww2ogg, BSD licence, see `core/src/main/resources/app/beatcomposer/core/audio/WW2OGG-LICENSE.txt`).
   A song folder's `audio.bundle` is loaded automatically.
4. **Watch** plays the chart by itself. **Play** lets you tap, hold, follow rails and swipe, and judges each note.
   Settings: music speed (50 to 100%), metronome and hit sounds (useful without music), audio offset,
   and scroll time. The metronome is on by default when no music is loaded.

Hit windows and the scroll scale are approximations for testing, not the game's exact values.

## Tools

`tools/inspect_bundles.py` (Python 3, no dependencies) lists what is inside Unity bundles: the
game's cache files (all named `__data`, under `UnityCache/Shared/<bundle name>/<hash>/`) or
`.bundle` files. It prints size, bundle name, asset paths and a guess of the kind (chart, Wwise
bank, image...).

```sh
python3 tools/inspect_bundles.py /path/to/UnityCache
```

## Chart format in brief

- A chart is a ChartProto protobuf message stored as the `m_Script` of a TextAsset in `chart.bundle`.
  Lists use a non-standard layout: one length-delimited field holding length-prefixed items.
- Offsets are float32 beats at the song's only BPM (the BPM lives in `info.json`).
- Notes: tap (1), hold (2) and rail (5), with optional swipe (1 to 8; diagonals are Deluxe) and size.
- The game's own charts omit the note lane when it is 1. `ProtoLayout` reproduces both the game's
  and the community converter's field layouts, so both re-encode byte for byte (see `ChartProtoTest`).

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
no licence, so no code was copied: this is a new implementation of the documented behaviour.

The Wwise Vorbis converter is a Kotlin port of [ww2ogg](https://github.com/hcs64/ww2ogg) by Adam
Gashlin, with its packed codebooks, under its BSD licence (copyright Xiph.org Foundation and Adam Gashlin).
