# Beatstudio

An Android app to play, test, edit and create Beatstar custom charts, and export them in the
format the Beatstar mods (Beatstar replacement and Beatclone) load.

Status: **step 4 of 4**. The chart format core, a chart player/tester, a live composer (record notes
by tapping along the song) and direct export to a mod song folder work. Converted music is written as Wwise Vorbis (44.1 kHz,
like the community WAV to WEM converter; confirmed to play in the game), with 48 kHz PCM as the fallback.

## Modules

| Module | What it is |
| --- | --- |
| `core` | Kotlin Multiplatform common code, no Android or JVM APIs. Chart model, ChartProto encoder/decoder, UnityFS bundle reader, Moonscraper `.chart` reader and converter, and the play logic (timing, layout, judging). Targets: JVM, and iOS (compile check only, see below). |
| `androidApp` | Jetpack Compose app: load a chart and your own music, then watch or play it. |

The code is being restructured so that an iOS app can be added later without changing the shared code.
`core` already compiles for iOS: CI builds its common code as an iOS `.klib` on Linux, so a JVM-only call
in common code fails the build. The rules for new code are in [CLAUDE.md](CLAUDE.md).

## Build

Requirements: JDK 17 or newer. The app also needs the Android SDK (Android Studio installs it).

```sh
./gradlew :core:jvmTest                # format tests, no Android SDK needed
./gradlew :core:compileKotlinIosArm64   # check that core's common code compiles for iOS
./gradlew :androidApp:assembleDebug     # debug APKs in androidApp/build/outputs/apk/debug/
```

`assembleDebug` builds one APK per ABI (`androidApp-arm64-v8a-debug.apk`, `androidApp-armeabi-v7a-debug.apk`,
`androidApp-x86_64-debug.apk`, `androidApp-x86-debug.apk`) and `androidApp-universal-debug.apk`, which runs on all of them.
Most phones use `arm64-v8a`; `adb shell getprop ro.product.cpu.abi` shows a device's ABI.

On a machine without the Android SDK, set `BEATSTUDIO_CORE_ONLY=1` to build and test only `core`.

### Release signing

`assembleRelease` signs with the key given by these Gradle properties (for example in
`~/.gradle/gradle.properties`); without them the release APKs are unsigned. The store path is relative
to the repo root or absolute; `*.jks`, `*.keystore` and `*.p12` files are git-ignored.

```properties
beatstudioStoreFile=beatstudio-release.jks
beatstudioStorePassword=...
beatstudioKeyAlias=beatstudio
beatstudioKeyPassword=...   # defaults to the store password
```

`beatstudioVersionCode`, `beatstudioVersionName`, `beatstudioAppIdSuffix` and `beatstudioAppName`
override the version, app ID and app name (CI sets them).

### CI

`.github/workflows/build.yml` runs the core tests, the iOS compile check of `core` and `assembleRelease` on every build:

| Event | Output | Version | App ID |
| --- | --- | --- | --- |
| Pull request | APK artifacts, linked from one PR comment | `<next>-pr<N>.<run>` | `kiwi.ashley.nicole.beatstudio.pr<N>` |
| Push to `main` | Beta pre-release `v<next>-beta.<commits>` (newest 5 kept) | `<next>-beta.<commits>` | `kiwi.ashley.nicole.beatstudio` |
| Tag `vX.Y.Z` | Release named after the tag | `X.Y.Z` | `kiwi.ashley.nicole.beatstudio` |

`<next>` is the minor version after the latest `vX.Y.Z` tag (`0.1.0` before the first one), and
`<commits>` counts the commits since that tag. The versionCode is the workflow run number for every
build, so it always goes up.

The app updates itself from these GitHub releases (About page): the Stable channel sees only `vX.Y.Z`
releases, Beta sees the betas too. Installing a beta sets the channel to Beta; installing a stable release
sets Stable only when no channel was chosen yet. It checks at startup and offers a newer version in a dialog, unless a store
or app manager (Google Play, F-Droid, Obtainium, ...) installed it. PR and development builds have no channel and never update.

Builds reuse the previous build's state (Gradle task history, Kotlin incremental data, the native build)
through the Actions cache; each PR starts from `main`'s and its entries are deleted when it closes. Tagged
releases are built without it.

Repository secrets:

| Secret | Use |
| --- | --- |
| `RELEASE_KEYSTORE_BASE64` | Release keystore, base64 (`base64 -w0 beatstudio-release.jks`) |
| `RELEASE_KEYSTORE_PASSWORD` | Keystore password |
| `RELEASE_KEY_ALIAS` | Key alias; optional when the keystore holds one key |
| `RELEASE_KEY_PASSWORD` | Key password, if different from the keystore password |
| `PR_KEY_SEED` | Random secret (`openssl rand -base64 32`). Each PR's signing key is derived from it and the PR number (`tools/ci/pr_keystore.py`), so all builds of a PR share a key and no two PRs do. |

Without `PR_KEY_SEED`, PR APKs are unsigned. Beta and release builds fail without the release key.

### Test data

The repository holds only test data we made ourselves: `.chart` fixtures and synthetic bundles
built in the tests. **Never commit game or community bundles.** To check the codec against real
bundles you own, keep them outside the repository and run:

```sh
BEATSTUDIO_SAMPLES=/path/to/bundles ./gradlew :core:jvmTest
```

Every chart bundle there must decode and re-encode byte for byte, community-built chart and audio bundles
must be rebuilt byte for byte by the bundle writer, artwork bundles must be rebuilt from their picture, rename and repaint, and every audio bundle must convert
to Ogg Vorbis (written to `core/build/sample-ogg/` so you can listen to them). Without the variable,
those tests are skipped.

## Using the player

The first page lists your projects (**Continue a project**), with **Open a project folder** and
**Change projects folder**. **Start a new project** opens a popup with four ways to start:
**From YouTube Music**, **From a local audio file** (its title, artist and embedded cover come from its
tags, or the file name), **From an existing chart**, and **From a mod song folder**.

**From YouTube Music** starts a project from a song online: type a song or artist, and tap a
result to hear a preview (from 0:30, fading in; tap again or pick another song to fade it out).
**Use this song** downloads its audio as the music and its album cover as the cover (black bars cut
off, cut to a square), in a window that shows the progress. The title and artist come from the song
and can be changed in Project settings. The tempo page comes next, as for a new chart. This uses
[NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) and can stop working when
YouTube changes; downloading from YouTube is against its terms, so the app is for sideloading only.

1. **Chart**: a Moonscraper `.chart` or a Beatstar `chart.bundle`; a mod song folder (`info.json` +
   `chart.bundle` + `audio.bundle`); or a song (from YouTube Music or an audio file) with an empty chart. For `.chart` files you can switch between the
   current and the legacy rail systems on the next page.
2. **Music** (after a chart file): pick an audio file (MP3, OGG, FLAC...) or Beatstar
   audio: an `audio.bundle`, a game cache `__data` file or a `.wem`, or continue without music. Wwise
   Vorbis audio is converted to Ogg Vorbis on the phone (a port of ww2ogg, BSD licence, see
   `core/codebooks/WW2OGG-LICENSE.txt`). A song folder's
   `audio.bundle` is loaded automatically.
   A `chart.bundle` stores no audio offset: exports move every note by it instead, so the notes
   match the music but the grid and metronome would not. Once the waveform is read, the app finds
   the offset again (roughly from the music's hits, then to the millisecond as the offset that puts
   the notes back on a 1/4, 1/3 or 1/6 beat grid) and moves the grid; notes keep their time, and
   the export moves them back the same way. A folder exported by this app with an `offset` in its
   `info.json` (see Exporting) is moved back by exactly that offset instead.
3. **Tempo**, only when the chart has no tempo or no offset (a new chart, a lone `chart.bundle`, a
   `.chart` without a BPM marker or `Offset`): a guided page, see Tempo below. `.chart` files and song
   folders (BPM from `info.json`, offset 0 as in the game) go straight to the editor.
4. The **editor**. **Edit** shows the chart and plays it by itself (see Editing below); **Test** plays it
   as in the game; **Record** records notes along the song.
   In every mode, while the music is paused, drag one finger on the track to scroll.
   The music follows the finger like a tape: faster or slower, forwards or backwards, keeping
   its pitch at every speed. Moving the position bar while paused plays short bits of
   the music from where the bar is. Both can be turned off with **Scrub sound** in Editor settings (the gear in the editor).
   The position bar under the track shows the music's waveform, so loud and quiet parts are easy to find.
   Pause stays where the music is. The back button next to Play returns to where you last pressed
   play (to hear a section again); press it again to go to the start of the song.
   **Project** (Project settings): the song title, artist and cover, the tempo (**Edit** opens the Tempo page), music speed (50 to 100%), metronome and hit sounds (useful without
   music), scrub sound, and scroll time. The metronome is on by default when no music is loaded.

## Song projects

Every song is a project: a folder that holds everything about it, so it can be worked on over many
sessions. The first time, the app asks for a **projects folder** (any folder on the phone; each project
is a folder inside it). The first page lists the projects (the last one first) under **Continue a
project**; tap one to open it where you left it. **Open a project folder** opens a project kept
somewhere else. **Start a new project** opens a chart, a song folder or an empty chart as before; the
project is made as soon as the tempo page or the editor opens, with a copy of the music.

Projects save by themselves every few seconds and when you leave the app (the bar under the
transport says "saved"). In the editor, **Project** opens the **Project settings** page: the song title (the
project's name; the folder is renamed after it when the page closes), the artist, the song's
**unique id** (made with the project; **New id** picks another), the cover picture and the music (**Change** swaps it
while the editor stays open), then the difficulty, whether the export uses its default speeds and perfect sizes,
the tempo and the other settings. The export uses the title, artist, cover and music. **Export** in the editor is a menu: **Chart** writes a Moonscraper `.chart` (with the
tempo) for other tools, and **Beatstar** opens the export page below. Before writing a `.chart`, the
app warns when some notes would not come back the same: a note on the lane where a hold or rail
started while it is still going (Moonscraper shortens the sustain), or a note the `.chart`
conventions cannot tell apart from another (checked by writing the file and reading it back). The
Beatstar export is not affected; **Export anyway** writes the file as it is.

A project folder holds:

| File | What it is |
| --- | --- |
| `project.json` | What the chart cannot store: title, artist, tempo (BPM, offset, tempo changes), first beat of the bar, whether the tempo page was finished, difficulty, Deluxe, the song's unique id, the cover and the export's default-tables choice, and where the editor was (position, mode, snap, tool, zoom, music speed, metronome, hit sounds). |
| `chart.json` | The chart with exact beats (the game's format stores beats as 32-bit floats, Moonscraper rounds them to ticks). |
| `music.*` | A copy of the music, with the picked file's extension (MP3, OGG, `audio.bundle`...). |
| `artwork.*` | A copy of the cover picked in Project settings. |
| `history/` | Earlier versions of the project (see **History** below), one `v-<time>-<kind>.json` file each. |

The audio delay and the tap delay are not in the project: they depend on the
phone and the headphones, so they stay app settings. The audio delay is kept for each output device
(the phone's speaker, wired headphones, each Bluetooth device).

### History

The project keeps earlier versions of itself, so you can go back after several sessions. A version
is kept when the project opens (the start of a session), every 10 minutes while it is open and
changing, and when you tap **Keep version** (with an optional name) on the **History** page
(**Project settings > Versions**). Each version is a copy of `project.json` and `chart.json`; the
music and the cover are not copied. **Restore** brings back a version's chart, tempo and song
details; the music, cover, song id and editor position stay as they are, and the project as it was
just before is kept as a "Before a restore" version, so a restore can be undone.

Named versions stay until you delete them. Automatic ones are thinned out: the newest 10 all stay,
then one per day for 30 days, then one per week.

## Tempo

The tempo page opens after loading when the tempo is missing, and from the editor's settings
(**Edit** next to the tempo). It shows the music's waveform with the position bar (tempo changes are orange
lines), a close-up **beat view** of 3 seconds around now with the beat grid over the waveform (bars
brighter: the lines should sit on the loud hits), play and pause, and the **metronome**.

1. **Find the tempo in the music** (with music): the app looks for the song's beat in the
   waveform (autocorrelation of the attacks, then the BPM whose grid fits all of them best, to 0.005
   BPM) and sets the BPM and the offset. The same is done on 12-second windows across the song: where
   the tempo moves and stays away (and the part's own tempo differs), a tempo change is added, on the
   beat where the two grids best fit the music's hits. Without changes, existing tempo changes are
   kept; with changes, the whole tempo map is replaced. It runs by itself when the page opens for a
   chart without tempo. Tap tempo is the fallback for songs without a clear beat.
2. **Or tap the tempo**: with an uncalibrated wireless audio device, a note links to the audio delay
   calibration first, since taps follow what is heard. Press the big button on every beat (the music starts on the first tap; at least
   4 taps; skipped beats are fine). It shows the BPM with its uncertainty and how far the grid would
   drift from the music over 3 minutes: a small BPM error adds up over a song (0.15 BPM at 128 BPM is
   about 200 ms after 3 minutes), and snapping then moves notes off the music. Keep tapping until the
   drift is under about 30 ms (roughly 60 taps). Every tap sets the BPM live (rounded to a whole number
   when close) and, for the first tempo, the audio offset so the grid lines up with your taps.
   **Undo taps** puts the tempo back as it was before tapping.
3. **Check and fine-tune**: with the metronome, each click should land on a beat. Nudge or type the BPM
   if the clicks drift away over time, and move the **audio offset** if they are always early or late.
   **Put the grid on the music's hits** finds the attacks in the waveform and moves the offset onto
   them (by less than half a beat); tapping does the same when the hits are close to the taps, since
   taps come a little late. The **audio delay** (see the
   editor settings) is here too, with **Calibrate**.
   **First beat of the bar** ◀ ▶ moves the metronome's loud click and the thick grid lines by one
   beat, for songs whose bars do not start on beat 0. It changes neither the tempo nor the notes, and
   is not saved with the chart (Beatstar has no bars).
   Clicks are mixed on one audio stream and scheduled ahead, each placed in the output so that it is
   heard exactly on its beat (using the track's timestamps, as the music player does); **metronome
   timing** is a fine correction, normally 0.
   The typed BPM applies by itself once you stop typing.
   **Read the BPM from an info.json** takes a game song's BPM (offset 0).
4. **Tempo changes**: pause on the first beat of a new tempo and **Add a tempo change** there; it sits
   on the nearest whole beat and starts with the same BPM. Then tap or type its BPM while it plays (the
   tap result and the BPM field always apply to the tempo playing now). Each change can move by a beat
   (◀ ▶) or be deleted. When an earlier tempo changes, later changes keep their place in the music.

In the app, beats follow the tempo changes, so the grid stays on the beat. Saved `.chart` files keep
them as BPM markers. Beatstar has one BPM per song, so the **export flattens** them to the first BPM:
every note keeps its time in the song.

When the chart has notes, choose what they do when the tempo changes: **stay on their beats** (a chart
made for this song: the notes follow the grid) or **stay at their time** (notes recorded before the
tempo was right keep their place in the music).

## Composing

Open a chart, or press **New empty chart**, pick the music and find its tempo, then choose
**Record** in the editor. In record mode, play only listens; the red **record** button next to
the Record chip plays and records (press it again, or pause, to stop).

- **While the song plays**, touch the lanes along the music: a short touch makes a tap, a touch held
  for half a beat or more makes a hold (it ends where you lift), and a quick flick followed by lifting the
  finger makes a swipe note (or an end swipe on a hold or rail). Move your finger into another lane to
  make a rail that follows your finger: the slide starts when the finger leaves where it rested and ends
  when it reaches the centre of the new lane (both snapped to the grid). A quick flick sideways without
  lifting is an instant step. Notes snap to
  the beat grid shown on the track.
- The track runs the same way in every mode, as in the game: notes come down to the hit line, and
  dragging the paused track down moves forward in the song. In record mode, notes you just recorded
  stay visible below the hit line for a moment.
- **Undo / Redo** under the transport (they also undo stage, speed, perfect and effect changes). **Edit** plays back what you recorded at any time.
- Editor settings (the gear): **snap** (1/1 to 1/8 of a beat, or off), **audio delay** and **tap delay**.
  The audio delay is how much later sound is heard than the phone reports (longer with Bluetooth), kept
  for each output device. The song clock runs that much behind the music player, so the track,
  vibrations and touches follow what is heard, and clicks are played that much earlier. **Calibrate**
  plays a 120 BPM metronome that clicks and vibrates: move the sound **Sooner** or **Later** until each
  click comes with its vibration. The tempo page offers it when a Bluetooth device has no audio delay
  yet. The tap delay (one for the app) is taken off every timed touch: tap tempo, recording and Test.
  While you record, the app measures how far your touches are from the nearest beat (median of the last
  touches near a beat); when they are 20 ms or more off, **Correct** adds that to the tap delay. Late touches matter: with a 1/4 snap, a touch 70 ms late at 120 BPM snaps one step late. Lower music speed makes fast parts easier to record.
- **Save** writes a Moonscraper `.chart` (the same conventions the converter reads, so it opens again in
  this app and in Moonscraper). The audio offset goes into `[Song] Offset`.

## Testing

Choose **Test** to try the chart as in the game: touches are judged (Perfect+, Perfect, Great, Miss)
and the combo, accuracy and counts show at the top right. Judging starts again when you seek or
restart, and when you come back to Test after editing.

With note **Vibration** on (editor settings), each hit vibrates, as in the game, and so does each
note when it is due, unless it was already hit Perfect+. Two vibrations close together mean the tap
was off: early when the tap came first, late when the note did. A late tap still within Perfect+
(45 ms) also gives two, but they feel like one.

**Tap timing** finds passages where the notes are likely off the music, assuming your taps are
mostly on time (`TapTimings` in `core`). Every press in Test is kept, over all runs until another
song is opened or a delay setting changes. A missed note counts too when you touched near it (up to
350 ms away in its lane, or a swipe made the wrong way or not at all): a note far off the music is
missed more than hit, and those touches show by how much. Only notes judged while playing count. Your offset over the whole song (left over from the
audio and tap delays) is taken out, then each bar is judged by the median of its taps against how
much your taps scatter: one bad tap does not count, a shared lean across several notes does. Each
passage is **worst** (red, 30 ms or more), **needs attention** (orange, 15 ms or more) or **OK**
(blue), shown under the scrub bar in Test and as a bar along the left edge of the track in Test
and Edit. Paused, the panel says what the taps show for the passage or note at the hit line (in
Edit, only for one to check).

Each note is also judged against the notes around it in its passage, so one misplaced note shows
even in a passage that is fine. A note needs attention from 30 ms off its neighbours (and well
beyond your scatter), and is the worst from 50 ms. One tap cannot tell a slip from a misplaced
note, so after one run a note is at most orange: play the passage again, and slips fade while
real problems turn red. These notes get an outline in their colour on the track, and a tick over
the scrub bar.

Paused in Test, the panel shows the counts and your overall offset, and **Next** jumps to the next
passage or note to check, saying how early or late it is. Moving or retiming a note drops its old
taps, so a fixed passage or note clears.

The score follows the game, as worked out from play-throughs (`GameScore` in `core`):

- A song is worth 50,000 (Normal), 75,000 (Hard) or 100,000 (Extreme). Each stage end adds 2,000; the
  notes share the rest in proportion to the chart's raw max score (info.json `maxScore`, or the same
  count the export uses: 250 per note × the multiplier, plus 50 per beat a hold or rail crosses).
  info.json's value does not always match that count, so a full run may not land exactly on the total.
- A note scores Perfect+ 100%, Perfect 80%, Great 40% of its value, times the multiplier.
- The multiplier rises with Perfect+ and Perfect notes in a row: x2 after 10, x3 after 25, x4 after 50,
  x5 after 100 (x4 seen on a Normal song; x5 at 100 is a guess). A Great drops it to the start of the previous step and
  is scored there; a Miss drops it to x1.
- The song difficulty comes from info.json, or from the chart's speed and perfect tables. Change it
  under Project settings; Export uses the same choice (it is no longer set on the export screen).

**Song difficulty and Deluxe** (Project settings) also change the editor: new speed and perfect-size markers
start with the difficulty's default for their stage, and when the chart still uses the old
difficulty's default tables, they switch to the new ones (one undo step). Without **Deluxe**, the Rail
tool and diagonal swipes are hidden, and recording makes no rails or diagonal swipes. In Edit, the
music's waveform runs along the track behind the notes.

## Editing

Choose **Edit**. The track runs as in the game, with the beat grid. Drag one finger on an empty spot
to scroll, and pinch with two fingers to zoom (the editor's zoom is separate from the scroll time
setting). Play listens from where you are without recording; pause stays where the music got to, and the
back button returns to where you pressed play.

The tools sit in one row: **Select**, **Tap**, **Hold**, **Rail**, **Mark**, **Erase**.

- **Select**: tap a note to select it, drag it to move it (on the grid and across lanes). On the
  selected hold, drag its end to change the length; on the selected rail, drag a point to move it.
- **Tap**: tap an empty spot for a tap.
- **Hold**: tap where the hold starts, then where it ends.
- **Rail**: tap each point of the rail (tap a point again to remove it), then **Done**. Points in one
  lane make a hold.
- **Mark**: stage ends, speed changes, perfect-size changes and effects are lines across the track,
  labelled on the left. Tap a line to select it and drag it to move it (a stage end takes the speed and
  perfect changes on the same beat along). Speed and perfect values change by 0.01 or 0.05; effects
  are picked from the game's list (one or more per line). Tap an empty spot, then choose what to add
  there. A chart has 1 to 5 stages; the speed and perfect size from the start cannot be moved or
  deleted. On a new chart, the default stages become real markers the first time you use this tool.
- **Erase**: tap a note to delete it.

**Chart checks**: in Edit, problems are marked in red as you work: a red outline on the note, and a red
line over the gap that is too short (or along the right edge for a part that is too dense). The
**⚠ issues** button next to the note count jumps to the next one and says what it is; a selected note
with a problem shows it in place of the hint. The checks are: notes overlapping a hold or rail in
their lane (or two on the same spot), notes too close in one lane, a swipe right after a hold in its
lane (or a hold's end swipe right before a note), more than two notes at once, too many notes per
second for the difficulty, rails or diagonal swipes in a chart that is not Deluxe, notes outside the
three lanes, and notes after the last stage end. Gaps are measured in time, so they follow the tempo.

| Difficulty | Same-lane gap | Swipe after a hold | Notes per second (over 4 s) |
|---|---|---|---|
| Normal | 200 ms | 300 ms | 4.0 |
| Hard | 150 ms | 250 ms | 5.5 |
| Extreme | 100 ms | 200 ms | 7.5 |

These limits are not from the game: they were set so that official charts raise almost no issues on
their own difficulty. They live in `CheckLimits` in core.

**Chart statistics**: the scrub bar draws the chart's density (notes per second over 4 s) over the
waveform: blue while it is comfortable for the song's difficulty, orange from three quarters of the
limit up, red over it; small white ticks mark the stage ends. Tap **N notes · stats** under the bar
for the numbers: notes by kind (taps, swipes, holds, rails) and double notes, the average and the
busiest 4 seconds, a larger density graph with the limit as a dashed line, and per stage its time,
notes, average and peak notes per second. They come from `ChartStats` in core and use the same
density measure as the "too dense" check.

**Several notes**: with Select, long press a note to start a multi-selection; then taps add and
remove notes, and a tap on an empty spot ends it. Drag a selected note to move them all, or use the
buttons: one grid step earlier or later, one lane left or right, mirror, copy, paste (the first note
lands on the hit line), size and delete.

**Sections** (to repeat a chorus, say): with Select and nothing selected, **Stage** selects every
note of the stage at the hit line, and **From here** starts a range at the hit line (on the grid):
scroll to where the section ends and press **Select** (the end beat is not included, so a range
from bar line to bar line takes whole bars). Copy it, scroll to where it should go, and **Paste**:
the section's start lands on the hit line, so a rest at its start and its place in the bar are
kept. Notes it lands on are replaced, and one Undo takes the whole paste back.

A new note is selected right away. Under the tools, the selected note gets its swipe (none or one of
8 directions, diagonals are Deluxe; on holds and rails it is the end swipe), its size (`/1`, `/2`),
rail point buttons (add a point after the selected one, delete it) and Delete. Every control fits the
screen width.

## Exporting to Beatstar

**Export to Beatstar** (**Export > Beatstar** in the editor) writes a mod song folder into
`beatstar/songs` (pick that folder once; the app remembers it). The Beatstar and Beatclone mod builds
read the same folder. The title, artist, song id, cover, difficulty and Deluxe come from the
project (set them in **Project settings**); the export page only shows them. The folder holds:

- `info.json`: title, artist, song id, difficulty, BPM, stage count, max score (the converter's rule),
  lane count, type (`Regular`, or `Promode` for a **Deluxe** chart; ticked by itself when the chart has
  diagonal swipes or rails: the game stops with error 948377998 when a `Regular` chart has a rail),
  version 2. Export the same song again with the same id to update it.
- `chart.bundle`: written from scratch (Unity 2019.4, Android, uncompressed). It is byte for byte what the
  community converter site makes for the same chart. The game starts the music at beat 0, so the
  audio offset is applied by moving every note, stage, speed and effect. When the app writes the
  audio itself (from MP3, OGG...), it puts silence in front of the music instead, so the notes only move by
  whole beats and stay on the grid. When Beatstar audio is reused as it is, the notes move by the
  offset and `info.json` gets an extra `"offset"` field (seconds), which the app reads back to load
  the folder with its real offset. Tempo changes are flattened to the first BPM without moving notes
  in time.
  Optionally (Project settings) the speeds and perfect sizes are replaced by the difficulty's default tables.
- `audio.bundle`: a Wwise bank holding one `.wem`, also written from scratch (byte for byte like the
  site's). The audio is the music loaded in the player: Wwise audio (an `audio.bundle`, or a `.wem` in
  Vorbis, ADPCM, Opus or 48 kHz PCM) is reused as it is; any other file (MP3, OGG, FLAC, WAV...) is
  decoded, resampled to 44.1 kHz stereo, encoded with libvorbis (quality 0.4) and rewritten as a Wwise
  Vorbis `.wem` (`WwiseVorbisWriter` in `core`): the same layout as the community WAV to WEM
  converter's files. libvorbis is built with the NDK from `androidApp/src/main/cpp`; CMake downloads the
  libogg 1.3.5 and libvorbis 1.3.7 sources on the first build, so that build needs internet. When the
  native library is missing, the app falls back to an uncompressed 48 kHz PCM `.wem`, which plays in
  the game on Android, sometimes with a little crackling, but is not yet confirmed on iOS. ADPCM and Opus `.wem` files we wrote ourselves did
  not play, so the app does not write them (it can still load them).
- `config.json`: with only the title and artist when the project has no colours (the game then uses its
  default colours), otherwise with the song's colours (Project settings > Colours) in the
  `SongTemplate` format of the community config editor. **Project settings > Colours > Edit** opens a
  colour editor with every field, grouped by where it shows in the game: the menu (`ColorGradient`, previewed with
  the same song card as the export page, squeezed so the whole gradient shows; the results screen after
  the song uses it too, top to bottom), while playing (a sketch of the play area with the colours of a
  chosen streak level, on the game's own dark background, or `ColorGradientInGame` at the top
  multiplier; the track never changes), the lights that move with the music
  (the ring around the score and the meters along the track: main `BaseColor`, second `DarkColor`), the streak levels (`StreakConfig`, one per multiplier level: 3 for Normal, 4 for
  Hard, 5 for Extreme; inside of notes, perfect bar, sparkles at the track sides, white perfect text) and details (stage marker edge
  `CheckpointOutlineColour`, lane glow `TrackIntensityGlow`, effects `VFXColor` and `VFXAlternativeColor`).
  Each group is a card; gradients also show as a strip with their colours side by side.
  It can also make the whole set from one colour or from the cover (choosing a cover for a project
  that has no colours of its own does this automatically),
  or import a `config.json`. Loading a song folder reads its `config.json`. The app itself takes the
  project's colours too (`ThemeColours.fromSong` in `ui/Theme.kt`): the backdrop comes from the menu
  gradient, darkened, and the surfaces and accents from the main colour; judgement colours stay the same.
- `artwork.bundle`: written from scratch (a Sprite and a 512 x 512 ETC1 Texture2D, byte for byte like the
  site's) from the project's cover, cropped to a square. Without a cover, the cover shows the title and artist.

**Export & play** does the same export, then opens the game so the song can be tried at once. The
Beatstar replacement mod (package `com.spaceapegames.beatstar`) is chosen by itself when it is installed;
otherwise choose the game app once (**Choose game**, beside Export & play): the app lists installed apps with
"beat" in their name or package (**Show all apps** lists every app). The game reads the songs folder
when it starts: if it was already running, tap **Support** in its menu to reload the songs without
restarting it. The mods have no known way to open a given song directly.

Wwise Vorbis cannot be encoded on the phone: Wwise's codebooks are fixed and no open encoder exists.

A new chart gets five equal stages over the song (on whole bars) with the Normal difficulty's default
speeds and perfect sizes. Effects are not recorded yet; edit them in Moonscraper for now.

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

YouTube search and downloads use [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor)
by Team NewPipe, under the GPL v3 (a library dependency, no code copied).

## Licence

Copyright © 2026 Nicole Ashley.

Beatstudio is free software: you can redistribute it and/or modify it under the terms of the GNU
General Public License as published by the Free Software Foundation, either version 3 of the
License, or (at your option) any later version. It is distributed in the hope that it will be
useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
FOR A PARTICULAR PURPOSE. See [LICENSE](LICENSE) for the full text.

SPDX: `GPL-3.0-or-later`. Anyone who gets an APK must also be able to get its source under the same licence.

Third-party code in the APK keeps its own licence; the texts are in `androidApp/src/main/assets/licenses/`
and on the app's About page (the build adds this repository's `LICENSE` and the ww2ogg licence there):

| Component | Licence |
| --- | --- |
| NewPipe Extractor | GPL-3.0 |
| nanojson, JSR 305 annotations, AndroidX, Jetpack Compose, Media3, Kotlin, kotlinx.coroutines | Apache-2.0 |
| jsoup | MIT |
| Rhino | MPL-2.0 |
| Protocol Buffers, libogg, libvorbis, ww2ogg | BSD-3-Clause |
| desugar_jdk_libs (OpenJDK) | GPL-2.0 with Classpath Exception |

When a dependency is added or updated, update this table and the list in `ui/AboutScreen.kt`.

The `finecomb` review skill in `.agents/skills/` is a third-party tool for contributors (Apache-2.0,
see its `LICENSE`); it is not part of the app.

Beatstudio is an unofficial fan tool. It is not affiliated with or endorsed by the makers of Beatstar or Beatclone.
