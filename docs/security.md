# Security and privacy

## Android

Threat boundary: untrusted external apps and media controllers, malformed parameters, unexpected audio route/focus changes, process death, and supply chain. Runtime allowlist is foreground service, media playback service and wake lock; no Internet, microphone, broad storage, accessibility, Bluetooth scanning, boot or location. Merged APK permissions checked. No network source, URLs, arbitrary files or remote media accepted. Only the two exact bundled, hash-checked FLAC recordings can be decoded into the bounded app-private cache; no user media import or microphone recording. See [audio library](audio-library.md). Fixed app-private preference types with bounded values. Immutable PendingIntents and non-exported playback service; Quick Settings exported only with Android signature permission. Android itself manages media session trust/visibility. No code executes user content. External focus loss and headphone disconnect terminate or pause according to platform policy; wake lock only during active playback and released on stop/error/teardown. No exemptions from Android resource policies.

No claim of microphone monitoring, noise cancellation, privacy shielding, or medical/hearing safety. The owner should review dependencies and workflow pins, Android manifest, static lint, and actual signed release evidence independently. No real signing secrets in this tree, logs, APK, artifact or tests.


## Xfce desktop

The package has no setuid executable, daemon, autostart or privileged maintainer script. The external plugin runs under the user's panel session. Its owned renderer uses fixed local executable/asset/Unix-socket identifiers with bounded numeric parameters and no shell interpolation or user media. Package verification checks root-owned allowlisted members and exact payload/source hashes before release. The runtime does not require microphone, network or root access. The local output service sees the ambient stream while playing; this is normal audio routing, not private audio recording. No physical output-safety claim.

Package metadata and published checksums are integrity evidence, not Android APK-style cryptographic package signing or independent publisher attestation. Install only the reviewed GitHub release; do not bypass signature or dependency controls. The Xfce publisher uses the scoped workflow token only and no Android keystore. See [release process](releases.md).
