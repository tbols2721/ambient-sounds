# Architecture

## Android

A framework-native Java Activity owns a small local preferences UI. The bound and started PlaybackService owns the only MediaSession, foreground media notification, timer and focus request. The service binds locally (not exported); started intents are a fixed play/stop enum. MediaSession only accepts defined playback actions, no external URI, arbitrary media, search or filesystem access. Quick Settings tile is permission-protected and cold start opens Activity for user confirmation. No persistent autostart or boot receiver.

One AudioEngine worker owns the AudioTrack and releases it in a finally block. The curated sources produce 48 kHz stereo PCM16 chunks: original continuously generated rail/noise or the exact bundled, rights-cleared cabin loops. Recording preparation is separate from the real-time playback worker; bounded private cache and exact checked derivative assets avoid network, unbounded decode, and loading multiple raw recordings into memory. A selection change prepares the intended source and crossfades; a failed preparation retains the real previous sound, reverts the current preference, and exposes a recoverable active error state. Initial preparation failure stays idle. See [audio library](audio-library.md) for exact model, validation and cache details.

The original bounded gain and bass controls, soft ceiling, user Stop fade, immediate route/focus loss, temporary focus resume before timer expiry, and immutable focus-session identity remain. dBFS is not dB SPL. The per-play monotonic sleep timer does not persist across process death.

Preferences are app-private and device backup disabled. No user microphone recording or stored sensor data. The bundled cabin media is app content; its derived private PCM cache is limited to the exact known files. The Android system may expose media title and playback state to its output controls; this is expected. No account or advertising.


## Native iPhone and Xfce

The native iPhone source uses SwiftUI and AVAudioEngine/AVAudioFile, with local settings and its own platform lifecycle. See [iPhone guide](../ios/README.md). An unsigned build or simulator run is not an installable signed iPhone release.

The external Xfce GTK3 panel plugin has its own process boundary and local preference record. No renderer process exists while idle. Explicit Play starts the owned Java process using the fixed shared Java DSP classes and source-verified bundled recordings; bounded FFmpeg decode and a local PulseAudio-compatible output produce the same PCM assets. Route/monitor failure stops rather than selects another output. No separate daemon, boot start, mic, network, or desktop timer. See [desktop guide](../xfce/README.md).
