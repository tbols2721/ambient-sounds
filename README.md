# Ambient Sounds

A small offline Android background-sound player. Original procedural aircraft cabin and train interior ambience, white, pink and brown noise. One screen with play/stop, adjustable volume and gentle bass, and a sleep timer. Background playback uses Android's foreground media service and local media session; the optional Quick Settings tile opens the app or stops active sound.

No microphone, account, ads, networking, recorded sounds, or copyrighted music. Audio generation happens on the phone. Keep output at a comfortable volume. The app cannot ensure hearing-safe sound pressure or that external warnings remain audible.

## Install and build

Development builds are not production releases. Use JDK 17+, Android SDK platform 35/build-tools 35.0.0 and the checked Gradle wrapper:

```sh
./tests/verify-source.sh
./tests/test-dsp.sh
./gradlew :app:assembleDebug :app:lintDebug
./tests/verify-apk.sh app/build/outputs/apk/debug/app-debug.apk
```

The debug APK is an isolated testing artifact, not an upgrade-compatible production release. Production signing and release require separate approved key handling. See [architecture](docs/architecture.md), [security](docs/security.md), [test plan](docs/testing.md), [release process](docs/releases.md), [pipeline](pipeline.md), and [source references](docs/sources.md).
