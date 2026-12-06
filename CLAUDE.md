# Beatstudio notes for contributors

- Never commit game or community bundles. Tests use our own `.chart` fixtures and synthetic bundles (`TestBundles`). Real bundles stay outside the repo and are checked with `BEATSTUDIO_SAMPLES` (must re-encode byte for byte).
- Do not copy code from ExternalAddress4401's repositories (no licence); reimplement from behaviour.
- All code, docs and commit messages in English.

## Multiplatform (iOS-ready) rules

Beatstudio is Android-only today, but all new work must keep iOS a matter of adding code, not refactoring.
See the refactor plan for the target layout (`core`, `shared`, `shared-testing`, `androidApp`, later `iosApp`).

- New logic goes in common code: `core/src/commonMain` (no platform use, no UI) or `shared/src/commonMain`
  (code that uses a platform interface, the ViewModels and the Compose Multiplatform screens). Android code is allowed
  only in `androidApp`, as an adapter for an interface declared in common code. Screens reach the platform through
  `LocalPlatform` (pickers, keep-screen-on, dates...), never through Android APIs.
- No `java.*`, `javax.*` or `android.*` imports in common code. CI compiles common code for iosArm64 on
  Linux (`:core:compileKotlinIosArm64`, `:shared:compileKotlinIosArm64`), so a JVM-only call fails the build, and
  `tools/ci/check_imports.sh` rejects these imports before that. Common replacements already in
  `core`: `ByteArrayOutput`, `fixed()`/`hex()`/`grouped()`/`zeroPadded()` (for `String.format`), `degrees()`/`radians()`,
  `Hsv` (for Android's `Color.colorToHSV`), `monotonicNanos()`, atomicfu locks. Icons are copied into `ui/AppIcons.kt`
  (the Material icons library is not updated for Compose Multiplatform).
- New platform needs (a sensor, a system service, a file type, a library that is JVM- or Android-only) get an
  interface in `shared/src/commonMain/.../platform`, an Android adapter in `androidApp/.../platform`, a fake in
  `shared-testing` and a contract test: an abstract suite in `shared-testing/.../testing/contract`, subclassed
  for the Android adapter (Robolectric in `androidApp/src/test`, or `androidApp/src/androidTest` when it needs a
  device) and for the fake when the fake keeps state like the platform. Do not use
  `expect`/`actual`: an `expect` without an iOS `actual` breaks the iOS compile.
- A feature that cannot exist on every platform (YouTube import, self-update) takes a nullable service; the
  UI hides the feature when it is null.
- Libraries used in common code must publish iosArm64 and iosSimulatorArm64 variants.
- Files are an opaque reference type in common code, never `android.net.Uri` or `java.io.File`.
- Tests use `kotlin.test` in `commonTest`. Test files are read with kotlinx-io (`TestResources`, `samplesDir`).
  JVM-only checks (for example parity with a JVM API) go in `jvmTest`. Seeded randomness uses `SeededRandom`.
- Test names must not contain `,`, `.`, `:` or `;` (Kotlin/Native rejects them).
- No common Kotlin code runs on a real-time audio thread: mix on a worker thread and push to the output.
