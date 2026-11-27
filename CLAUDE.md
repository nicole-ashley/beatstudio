# Beat Composer notes for contributors

- `core` must stay pure Kotlin/JVM (no Android imports) so it runs in plain unit tests.
- Never commit game or community bundles. Tests use our own `.chart` fixtures and synthetic bundles (`TestBundles`). Real bundles stay outside the repo and are checked with `BEAT_COMPOSER_SAMPLES` (must re-encode byte for byte).
- Do not copy code from ExternalAddress4401's repositories (no licence); reimplement from behaviour.
- All code, docs and commit messages in English.
