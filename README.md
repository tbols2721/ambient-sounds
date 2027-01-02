# Ambient Sounds

An offline ambient-sound player for Android, with native iPhone source and an Xfce panel module. Two curated long cabin recordings (737 and A320), two original continuously generated rail textures (Deep and Smooth), and white, pink and brown noise. A quiet cockpit-style interface with one central Play/Stop action, a curated sound library and one pinned favorite, saved sound selection, adjustable volume and gentle bass, and a sleep timer. No automatic playback, flashing or decorative moving gauge. Background playback uses Android's foreground media service and local media session; the optional Quick Settings tile opens the app or stops active sound.

No microphone recording, account, ads, networking, arbitrary media import, or copyrighted music. The two bundled cabin recordings are edited CC0 derivatives playing entirely offline; rail and noise are generated on the phone. See [audio library and source credits](docs/audio-library.md) for exact source licenses, finite loop lengths, continuous models, verification and cache limits. Keep output at a comfortable volume. The app cannot ensure hearing-safe sound pressure or that external warnings remain audible.

## Android app

Download a verified signed APK from [GitHub Releases](https://github.com/tbols2721/ambient-sounds/releases). Use the same signing lineage for compatible future updates. Existing aircraft/train saved IDs select their updated sounds; old levels and timer preferences remain local. Opening the app only restores settings, never starts playback. From candidate builds 0.2.1 and later, scroll to **About → What's new** for bundled offline change notes. The [changelog](CHANGELOG.md) covers Android releases and unsigned iPhone source separately; see [change-note maintenance](docs/changelog.md). See [interface design](docs/interface.md) for controls, accessibility boundaries and design evidence.

## Xfce desktop panel

[Ambient Sounds for Xfce](xfce/README.md) is a native panel item with explicit play/stop, sound selection, favorite, volume and bass. Independent Linux release assets target amd64 and ARM64 Debian-compatible systems. They are separate from the signed Android APK; install only the matching verified package and add the item to your panel yourself.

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

The debug APK is an isolated testing artifact, not an upgrade-compatible production release. Production signing and release require separate approved key handling. See [audio library](docs/audio-library.md), [architecture](docs/architecture.md), [security](docs/security.md), [test plan](docs/testing.md), [release process](docs/releases.md), [pipeline](pipeline.md), and [source references](docs/sources.md).
