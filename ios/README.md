# Ambient Sounds for iPhone · initial native candidate

This is a separate native iOS 16+ SwiftUI target. It shares the Android project's exact two licensed cabin FLAC derivatives; no duplicate audio files or new recordings are included. The original continuous rail and noise model has a small C render port with the same filter coefficients, band weights and bass/gain limits. It uses a different seeded PRNG, so it is not an exact waveform replay. See [complete original provenance and source licenses](../docs/audio-library.md).

The app remembers one favorite and the current choice, volume, bass, timer and optional session mixing. Selecting a favorite does not start sound. Play explicitly activates the playback audio session. Background/locked playback is configured via the iOS audio background mode, and the now-playing session provides Stop/Pause when active. Interruptions and disconnected audio routes stop sound without automatic resumption. No microphone, external media import, network playback, third-party frameworks, accounts, ads, analytics, or external services. The iOS settings are local UserDefaults; iOS backup and audio routing are system-controlled. No Android settings transfer or shared data is implied.

The first iPhone implementation retains the currently audible source during preparation of a different selection, then restarts the native graph, rather than duplicating Android's 500 ms equal-power crossfade. A preparation error leaves the previous active sound alone; a graph-start error stops with explicit status. The C renderer ramps gain when starting, slews volume/bass and caps samples before hardware output. Stop and route/interruption stops are immediate in this initial source. The existing app-specific volume slider does not change the system hardware volume. Neither the model nor these bounds establish safe hearing levels or clinical benefits.

## Resource and trust boundary

- Only the two fixed app-bundle names, exact compressed length and SHA-256, 48 kHz stereo signed 16-bit PCM frame count and decoded digest are accepted. No external file picker, path, or URL is accepted. AVAudioFile performs native decoding. A decoder mismatch fails closed; the simulator must prove both hashes on the actual native path. The selected decoded buffer is bounded to at most 46,080,000 bytes, with at most one previous selected buffer retained during one prepare (combined distinct recordings 86,400,000 bytes), plus mapped compressed bytes and OS/engine memory. No decoded persistent cache or custom file writes.
- The C render state and prepared PCM are retained by the source-node closure until the engine stops/detaches. All allocation, asset loading, hashing and four-second rail model warm-up happen before playback. Only existing source frames and atomic gain/bass targets enter the render callback. Stop invalidates the preparation generation; another preparation cannot be queued while the current bounded task is outstanding. This is a design boundary, not proven real-time scheduling or memory behavior on iPhone hardware.
- `PrivacyInfo.xcprivacy` declares app-local user defaults CA92.1 and uptime-based timer 35F9.1 only; the app does not collect or transmit data. No tracking domains or entitlements. Store readiness (privacy review, icons, signing, device compatibility and submission) is separate.
- Official Apple references: [Playback category](https://developer.apple.com/documentation/avfaudio/avaudiosession/category-swift.struct/playback), [AVAudioSession](https://developer.apple.com/documentation/avfaudio/avaudiosession), [AVAudioEngine](https://developer.apple.com/documentation/avfaudio/avaudioengine), [AVAudioFile](https://developer.apple.com/documentation/avfaudio/avaudiofile), [required-reason APIs](https://developer.apple.com/documentation/bundleresources/app-privacy-configuration/nsprivacyaccessedapitypes/nsprivacyaccessedapitype). Device/platform behavior must be verified against the actual SDK and OS.

## Build and independent verification

On a Mac with Xcode and a compatible iOS Simulator runtime:

```sh
python3 tests/verify-recordings.py
python3 ios/tests/verify-source.py
ios/tests/test-dsp.sh
xcodebuild -project ios/AmbientSounds.xcodeproj -scheme AmbientSounds -configuration Release -sdk iphoneos -destination 'generic/platform=iOS' CODE_SIGNING_ALLOWED=NO build
xcrun simctl list devices available
xcodebuild -project ios/AmbientSounds.xcodeproj -scheme AmbientSounds -configuration Debug -destination 'platform=iOS Simulator,id=<disposable simulator UUID>' -parallel-testing-enabled NO CODE_SIGNING_ALLOWED=NO test
```

The public standard macOS workflow runs these source/DSP and native unsigned-device/simulator builds, verifies the *actual* app bundle's exact resources and privacy metadata, and executes the real app entry point in XCTest. It exercises selection, favorites, all seven sounds including both exact native recorded PCM verification paths, configuration retention, signed-independent launch, timer selection/countdown, Stop and explicit no-autoplay. A successful simulator test is not physical playback evidence. Inspect screenshots, Dynamic Type, landscape, native media controls and actual background/lock/route behavior before release. The full 15-minute timer expiry, device-level headroom/audio quality, energy/thermal behavior, headphones and phone/Siri interruption behavior require additional simulator and physical-device acceptance. Compare the iPhone procedural model's audible spectrum with the user's approved Android auditions before distribution.

No production signing, Apple account, certificates, provisioning profiles, paid membership, TestFlight, store submission, or `.ipa` release exists in this candidate. `CODE_SIGNING_ALLOWED=NO` is for device-SDK compile and simulator verification only, not an installable physical iPhone build. Apple signing/distribution is separate from Android GitHub Releases. No Android release job changed, no existing Android release asset overwritten.
