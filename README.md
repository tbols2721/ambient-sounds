# Ambient Sounds

A small offline Android background-sound player. Original procedural aircraft cabin and train interior ambience, white, pink and brown noise. A quiet cockpit-style interface with one central Play/Stop action, a curated sound library and one pinned favorite, saved sound selection, adjustable volume and gentle bass, and a sleep timer. No automatic playback, flashing or decorative moving gauge. Background playback uses Android's foreground media service and local media session; the optional Quick Settings tile opens the app or stops active sound.

No microphone, account, ads, networking, recorded sounds, or copyrighted music. Audio generation happens on the phone. Keep output at a comfortable volume. The app cannot ensure hearing-safe sound pressure or that external warnings remain audible.

## Android app

Download a verified signed APK from [GitHub Releases](https://github.com/tbols2721/ambient-sounds/releases). Use the same signing lineage for compatible future updates. Opening the app only restores settings, never starts playback. See [interface design](docs/interface.md) for controls, accessibility boundaries and design evidence.

## Install and build

Development builds are not production releases. Use JDK 17+, Android SDK platform 35/build-tools 35.0.0 and the checked Gradle wrapper:

```sh
./tests/verify-source.sh
./tests/test-dsp.sh
python3 tests/test-ui-palette.py
./tests/test-library.sh
./gradlew --dependency-verification strict :app:assembleDebug :app:lintDebug
./tests/verify-apk.sh app/build/outputs/apk/debug/app-debug.apk
```

The debug APK is an isolated testing artifact, not an upgrade-compatible production release. Production signing and release require separate approved key handling. See [architecture](docs/architecture.md), [security](docs/security.md), [test plan](docs/testing.md), [release process](docs/releases.md), [pipeline](pipeline.md), and [source references](docs/sources.md).
