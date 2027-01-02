# Ambient Sounds

Offline ambient audio for focus and relaxation. Aircraft, rail and noise soundscapes, favorites, adjustable volume and gentle bass. The Android app has a sleep timer and a quiet cockpit interface. Native iPhone source and a compact Xfce panel module are also maintained here.

| Platform | Availability | Instructions |
| --- | --- | --- |
| Android | Signed APK, latest verified release 0.2.1 | [Download APK](https://github.com/tbols2721/ambient-sounds/releases/latest) |
| iPhone | Native SwiftUI source; unsigned compile and simulator tests, no signed iPhone release | [iPhone build guide](ios/README.md) |
| Xfce desktop | Verified 0.1.0 Debian packages, both native architectures | [amd64](https://github.com/tbols2721/ambient-sounds/releases/download/xfce-v0.1.0/ambient-sounds-xfce_0.1.0_amd64.deb) · [ARM64](https://github.com/tbols2721/ambient-sounds/releases/download/xfce-v0.1.0/ambient-sounds-xfce_0.1.0_arm64.deb) · [Setup](xfce/README.md) |

The Xfce release uses its own version and `xfce-v<version>` tag. It does not replace the latest Android APK. See [all releases](https://github.com/tbols2721/ambient-sounds/releases), the [mobile changelog](CHANGELOG.md) and [Xfce changelog](xfce/CHANGELOG.md).

## Sounds and privacy

Two curated CC0 cabin recordings (737 and A320), two original continuously generated rail textures (Deep and Smooth), and original white, pink and brown noise. See [audio library and source credits](docs/audio-library.md) for the exact source licenses, loop lengths, continuous models, verification and cache limits. The package carries those same credits and a [copyright notice](xfce/copyright); no new blanket source license is granted.

No microphone recording, account, ads, networking, arbitrary media import, or autoplay. Playback starts only when you choose it. Keep output comfortable. The app cannot ensure hearing-safe sound pressure or that external warnings remain audible. No health or treatment claim is made.

## Android

1. Download the signed APK for the latest mobile release. Check its SHA-256 against the release checksum file. This is not a Play Store installation.
2. Install or update it with Android's package installer. Use the same signing lineage for future updates; do not uninstall a production installation to install a differently signed debug APK.
3. Open the app. Select a sound and press Play. Set volume, bass, favorite and sleep timer as needed. Opening the app only restores settings; playback is not automatic.

Background playback uses Android's foreground media service and local media session. The optional Quick Settings tile opens the app or stops active sound. Existing aircraft and train saved IDs select their updated sounds. Preferences stay local. Scroll to **About → What's new** in 0.2.1 and later for bundled offline change notes. See [interface design](docs/interface.md) for controls and accessibility boundaries.

## Xfce desktop

From [the verified desktop release](https://github.com/tbols2721/ambient-sounds/releases/tag/xfce-v0.1.0), choose the `ambient-sounds-xfce_<version>_<architecture>.deb` matching your system. The package passed native Ubuntu 24.04 amd64 and ARM64 tests (DGX Spark uses ARM64) and the same amd64 package passed Debian 13 compatibility. Install it yourself, then add **Ambient Sounds** to the panel. One click starts or stops, with an adjacent settings button for the sound selector, favorite, volume and bass. The desktop module has no mobile sleep timer or mobile background service.

The [Xfce guide](xfce/README.md) gives exact installation, upgrade, uninstall, controls, troubleshooting, architecture and local build steps. The hosted [exact main native verification](https://github.com/tbols2721/ambient-sounds/actions/runs/53228156276) passed both package builds and actual panel acceptance; the independently verified numeric draft recovery completed publication after a draft lookup error. Physical output and installation on individual devices remain unverified. The release includes [SHA256SUMS](https://github.com/tbols2721/ambient-sounds/releases/download/xfce-v0.1.0/SHA256SUMS) and [source metadata](https://github.com/tbols2721/ambient-sounds/releases/download/xfce-v0.1.0/xfce-release.json).

## Develop and verify

Android development builds are not production releases. Use JDK 17+, Android SDK platform 35/build-tools 35.0.0 and the checked Gradle wrapper:

```sh
./tests/verify-source.sh
./tests/test-dsp.sh
python3 tests/test-ui-palette.py
./tests/test-library.sh
./gradlew --dependency-verification strict :app:assembleDebug :app:lintDebug
./tests/verify-apk.sh app/build/outputs/apk/debug/app-debug.apk
```

For the native Xfce package use Java 17+, GCC, GTK3 and libxfce4panel development headers, FFmpeg, and Debian package tools. See [Xfce build steps](xfce/README.md#build-and-verification). For iPhone development, use the [native iPhone guide](ios/README.md).

[Architecture](docs/architecture.md) · [Security and privacy](docs/security.md) · [Testing and limitations](docs/testing.md) · [Release process](docs/releases.md) · [CI and secrets](pipeline.md) · [Change-note maintenance](docs/changelog.md) · [Source references](docs/sources.md)
