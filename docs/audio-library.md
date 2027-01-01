# Offline audio library and quality gates

Ambient Sounds contains two licensed recorded cabin textures and two original continuous rail textures, plus the existing white, pink and brown noise. Cabin recordings are finite **long** loops. Rail textures are generated continuously, not sample loops, and are not recordings of actual trains. The app does not record sound, request microphone or network access, import arbitrary media, or stream from an external service.

## Stable presets and recording sources

| Saved ID | Display name | Sound | Source/license |
|---|---|---|---|
| AIRCRAFT | 737 cabin | 210 second recording loop | Christopher C. Courter, [737 Plane Flight (passenger cabin)](https://freesound.org/people/courter/sounds/447825/), [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) |
| AIRCRAFT_A320 | A320 cabin | 240 second recording loop, deeper bass | Kinoton, [Airliner, Jet, Interior Ambience, Idle in flight](https://freesound.org/people/Kinoton/sounds/438972/), [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) |
| TRAIN | Deep rail | Original continuously generated nonmusical texture | First-party persistent noise/filter model |
| TRAIN_SMOOTH | Smooth rail | Original continuously generated nonmusical texture | First-party persistent noise/filter model |

The legacy AIRCRAFT and TRAIN stored IDs remain valid and select their improved textures. WHITE, PINK and BROWN remain unchanged IDs and retain their original steady-state signal profiles. No volume, bass, timer or favorite setting is reset by the renderer. There is no 25-second train recording in this app. The earlier short rail candidate was deliberately rejected; five longer candidates failed quantitative stability screening and another was not accessible as a complete public preview. Original generation is honest about what it is.

Both recorded assets derive from the author's explicitly public high-quality MP3 playback preview, not the account-gated full file. The CC0 author pages permit reuse, editing and distribution; author credit is retained. Neither the raw source nor the author's full-quality download is included. Lossless FLAC preserves the derivative PCM exactly; it cannot restore information removed by the preview codec. Courter describes the passenger cabin capture as having no intelligible words; Kinoton describes prior EQ/low-pass processing on the A320. Objective analysis is not independent proof of the absence of speech or music. If a source is found to contain inappropriate material, stop using it and review it.

### Exact derivative provenance

| Property | 737 | A320 |
|---|---:|---:|
| Original listing duration | 237.728 s | 300.170 s |
| Public preview bytes | 5,345,469 | 6,510,720 |
| Contiguous source start | 19 s | 10 s |
| Contiguous source used | 215 s | 245 s |
| Seam overlap | 5 s | 5 s |
| Final period | 210 s | 240 s |
| Final sample format | 48,000 Hz, stereo, signed 16-bit PCM | Same |
| Bundled FLAC bytes | 8,930,910 | 9,516,099 |
| Exact decoded PCM bytes | 40,320,000 | 46,080,000 |

Preview digests:

- 737: `1e09d89bb44b1aa7b4b19c79decf1151268e7c4fcfc580b9773228e3ec54acf9` (public source representation: [HQ preview](https://cdn.freesound.org/previews/447/447825_1224849-hq.mp3)).
- A320: `77966337fe2f20120f608df0293b9b887ee5597c63163b8bd123681acc17e022` ([HQ preview](https://cdn.freesound.org/previews/438/438972_2247456-hq.mp3)).

FLAC SHA-256:

- 737: `813f468b649a0546bda05c1c5579a475e907c265b2c8efa1f1bffe8beb8bc53a`
- A320: `8bcf981973da506579a1129649d2bbdd0db8163b73744fe3ca46f0a21b0949c3`

Decoded interleaved little-endian PCM SHA-256:

- 737: `173e605685bb36d3a4de3be06f1a5b2f4b6e4408203cfc1c2a3308c9d9d88f34`
- A320: `ffd2ffeeec4e2a3c4850b3504b6c2182d58554f8e4e985f62adc3f0684dbdd79`

Edit process: decode to stereo 48 kHz float32 via FFmpeg. Apply a 2nd-order Butterworth bandpass (25–5600 Hz, zero-phase forward/backward), take one contiguous source segment, overlap its first and final five seconds with an equal-power raised-cosine crossfade. Start the period at the end of the initial overlap and finish on the preceding natural consecutive sample. Remove DC and use one static gain to target −30 LUFS while preserving peak headroom. No time-stretch, inserted material, short internal repeat, compressor, gate, or dynamic loudness normalization was used. Encode signed 16-bit PCM losslessly as FLAC. The separate audition MP3 has start/end fades; the application uses the pre-crossfaded master without those audition fades.

`tools/render-recordings.py` recreates exact FLAC and PCM from explicitly supplied, hash-verified preview bytes. It does not fetch anything or access a gated source. Use Python 3.12.16, NumPy 2.3.5, SciPy 1.17.0 and FFmpeg 7.1.6 (Debian 13) to reproduce the original build:

~~~sh
mkdir approved-audio-output
python3 tools/render-recordings.py 737 /path/to/exact-public-737-preview.mp3 approved-audio-output
python3 tools/render-recordings.py a320 /path/to/exact-public-a320-preview.mp3 approved-audio-output
~~~

The tool rejects a different source, an existing output file, and a mismatched result. Both derivatives were regenerated byte-for-byte during development. There is no requirement to run this offline tool in CI; committed assets have fixed digests and are independently verified.

## Continuous rail model

Each rail source uses independently generated Gaussian mid/side noise passed through persistent third-order Butterworth bandpass SOS cascades; the states retain continuity across frames/chunks. The per-band amplitudes are square roots of the nominated power fractions divided by measured filter RMS response. A very small irregular bounded envelope (1.8% maximum scale), based on a 0.23 Hz low-pass stochastic process rather than a periodic oscillator, avoids abrupt amplitude modulations. A four-second unplayed warm-up initializes the states off the audio thread. The source continues those same states into playback. Its seed changes for a new source session; there is no loop file or intentional periodic clip restart.

| Model | Band Hz / power fraction / side width |
|---|---|
| Deep | 30–70 / .015 / .05; 65–135 / .29 / .08; 120–250 / .60 / .12; 235–480 / .089 / .16; 450–950 / .006 / .20 |
| Smooth | 30–75 / .07 / .10; 65–145 / .30 / .14; 122–285 / .23 / .20; 245–560 / .24 / .25; 480–1060 / .12 / .30; 900–2100 / .04 / .30 |

Coefficients in `RailSource.java` were produced by SciPy `signal.butter(3, [lo, hi], fs=48000, btype="bandpass", output="sos")`. Normalization uses `signal.sosfreqz(sos, worN=131072, fs=48000)` and the square root of mean squared response. Envelope uses `signal.butter(1, .23, fs=48000, output="sos")` with the separately measured response RMS. Base scaling is .027 times a static −0.37 dB adjustment for deep or −0.8 dB for smooth. The runtime Java PRNG differs from the initial Python audition generator; the waveform is not an exact replay, but the spectrum and dynamics were measured against the approved original texture model.

## Evidence before device release

| Source | Measured duration | Integrated LUFS | True peak dBTP | 400 ms / 3 s P95–P5 loudness spread |
|---|---:|---:|---:|---:|
| 737 recording (four wraps) | 840 s | −30.0 | −17.0 | 1.45 / 1.13 LU |
| A320 recording (four wraps) | 960 s | −30.0 | −17.0 | 1.32 / 0.63 LU |
| Java deep rail, seed 192172 | 300 s | −30.0 | −17.6 | 1.462 / .560 LU |
| Java smooth rail, seed 178941 | 300 s | −30.0 | −17.7 | .906 / .369 LU |

Both recorded masters passed separate exact PCM wrap checks over 20 minutes (57,600,000 sample frames each); join sample deltas were below their ordinary 99th percentile sample changes (737 74 vs 117 counts, A320 43 vs 70). Java independent five-minute rail renders each produced 60 different five-second block hashes. Deep Java power in 60–250 Hz was about 82.8%; smooth about 49.0%. Java host render time for 300 s was about 12.2 s deep and 15.3 s smooth including preparation. These are CPU-only observations, not Android startup, battery or thermal guarantees. FFmpeg's EBU R128 measures are measurement tools, not hearing-safe target levels. The four source textures passed the user's audition; that judgment is not a claim of clinical benefit or physical playback verification.

## Playback and resource bounds

At startup the foreground service retains the existing audio focus, timer, media session and wake-lock lifecycle. Prepare only the selected sound. A single process-wide preparation executor has at most one running task and one queued task; a newer selection supersedes the previous selection. No MediaCodec, asset hashing, cache write or filter warm-up occurs on the blocking AudioTrack writer. The writer uses 20 ms stereo chunks. Switching retains the audible source while the latest choice prepares; then a half-second equal-power mix transitions to it. Do not restart a transition mid-frame. Volume and bass remain smoothly slewed, bass is limited to +4 dB and the existing soft sample ceiling remains. Output hardware gain, external warning audibility and acoustic sound pressure are not controlled by these bounds.

For a recording, the app verifies the fixed APK asset length/hash. Android [MediaExtractor](https://developer.android.com/reference/android/media/MediaExtractor) reads the uncompressed-in-ZIP FLAC via its bounded asset descriptor. On AOSP, the FLAC extractor itself can decode the source and advertise its track as `audio/raw` (see [Android 8 FLACExtractor](https://android.googlesource.com/platform/frameworks/av/+/android-8.0.0_r1/media/libstagefright/FLACExtractor.cpp), and [Android 15 FLACExtractor](https://android.googlesource.com/platform/frameworks/av/+/android-15.0.0_r1/media/module/extractors/flac/FLACExtractor.cpp)). For that known already-decoded track, read bounded, frame-aligned PCM directly instead of sending it to a second decoder. Both bundled FLAC STREAMINFO blocks have a maximum 4608-frame packet (18,432 stereo PCM bytes); the source gate verifies these properties. Require the one known 48 kHz stereo track and 16-bit PCM metadata when supplied. On a platform returning a compressed `audio/flac` track, [MediaCodec](https://developer.android.com/reference/android/media/MediaCodec) decodes it. Other MIME or unsupported metadata fails closed. Both paths share the same exact output byte-count, frame alignment and SHA-256 writer. The cache file's decoded length and SHA-256 must exactly match the known derivative before it can play. An absolute preparation deadline and cancellation checks bound the decoder loop, hashing and writes; the outer preparation wait is also bounded. Android [supported media formats](https://developer.android.com/media/platform/supported-formats) lists FLAC; actual minimum-API execution is required because codec/driver behavior can vary.

The selected recording is decoded into an app-private fixed-name partial file and moved atomically only after verification. The directory is in Android's evictable app cache, not a shared location, document library, backup or user-recording store. No external file paths or URL inputs exist. Symlink/nonregular paths are refused. A cache hit validates complete decoded bytes again before mapping; a mapped clip can be reused within the same audio session. Fixed directory and file names cap persistent recording cache content to 86,400,000 bytes, two known files. A partial is at most 46,080,000 bytes, only one decode at a time; conservative total disk envelope including a partial is 132,480,000 bytes. Invalid entries are removed only at exact expected regular-file paths; abandoned known partials are cleaned on next preparation. Future asset changes must explicitly retire any old digest-keyed files to preserve that bound. Do not infer resident memory from the mapped size: mapped pages are OS-managed, only selected clips map, application heap has small buffers rather than whole decoded arrays, and actual peak RSS/PSS depends on the device. The cache can be reclaimed by Android or the user at any time.

Reading is frame-aligned from verified read-only memory mappings. The loop proceeds directly from last frame to first without decoder restart or data reload. No fail-open placeholder audio is generated if a recording fails. Failure during initial Play shows unavailable and stops cleanly. Failure while switching keeps the actual prior sound running, restores its persisted selection, and shows a recoverable explicit status. A later selection retries; timer, focus, Stop and favorite identity remain independent of this rollback. Stop or focus loss cancels preparation and releases logical references; a verified public-source cache may remain for faster future Play. The architecture does not depend on an internet service or access to user data.

## Validation and limits

- `tests/verify-source.sh` validates exact permission/backup/export policy and two known asset names, sizes and SHA-256. The current debug/unsigned/signed APK checks also require exact stored FLAC ZIP entries. Historical immutable prior APKs retain original package, version, SDK, signature and lineage checks; they are not required to contain assets added in later versions.
- `tests/test-dsp.sh` tests deterministic generation, low-frequency discrimination, headroom, frame/chunk continuity, no finite original replay, exact synthetic stereo PCM wrap, fade, single-worker preparation generation/cancellation and error recovery, shared PCM writer for both decoder paths including invalid length/alignment/digest/cancellation, and focus/timer policy.
- `tests/run-recording-instrumentation.sh` is restricted to one disposable Android emulator. Actual installed Android instrumented tests exercise accepted and rejected track metadata, report the validated cold decode route and numeric metadata, and verify exact native FLAC decoder output, both full frame wraps, lazy selection, cache reuse/corruption recovery, cancellation cleanup, symlink refusal, generated-to-recorded switches, failed-switch retention, retry and Stop. Hosted API 35 runs this before the existing independent UI smoke. A separate API 26 job checks the minimum supported decoder and playback path. Tests do not run on an owner's phone. The emulator uses no physical audio output; actual route, listening quality, Bluetooth, volume/SPL, battery and thermal behavior require physical-device verification.
- The observed code and fixture results must be reviewed for the final exact combined commit. Do not promote a failing or incomplete decoder, UI, signed upgrade, permission or release gate. Keep the same package, signer and stored preset IDs; no publication from this feature branch.
