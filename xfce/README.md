# Ambient Sounds for Xfce
An original, offline external Xfce panel module, not a generic tray indicator or a separate background service. It reuses the Android renderer's existing Java source classes and the two exact CC0 recordings. The package targets Ubuntu 24.04 ARM64 (including DGX Spark) and amd64, with a separate Debian 13 amd64 compatibility gate. No claim is made for other desktops or releases. Version 0.1.0 is a verified published release: [amd64 package](https://github.com/tbols2721/ambient-sounds/releases/download/xfce-v0.1.0/ambient-sounds-xfce_0.1.0_amd64.deb), [ARM64 package](https://github.com/tbols2721/ambient-sounds/releases/download/xfce-v0.1.0/ambient-sounds-xfce_0.1.0_arm64.deb), [checksums](https://github.com/tbols2721/ambient-sounds/releases/download/xfce-v0.1.0/SHA256SUMS) and [source metadata](https://github.com/tbols2721/ambient-sounds/releases/download/xfce-v0.1.0/xfce-release.json). Android uses a different signed APK version; the desktop tag never replaces the mobile latest release.

## Add it to your panel
1. From [the Xfce release](https://github.com/tbols2721/ambient-sounds/releases/tag/xfce-v0.1.0), download the verified `ambient-sounds-xfce_<version>_<arch>.deb` for your system from the **Xfce-specific** release. Verify the SHA-256 in the matching release manifest. Check your architecture with `dpkg --print-architecture`.
2. Install with `sudo apt install ./ambient-sounds-xfce_<version>_<arch>.deb`. This is an explicit user action, not automatic.
3. In Xfce: right-click the panel → **Panel → Add New Items** → **Ambient Sounds**. It starts silently.
4. The play/stop button starts or stops the selected sound. The adjacent settings arrow opens the sound chooser, favorite controls, volume and bass. Pin the selected sound or use **Play favorite**. Use Tab and Enter/Space on buttons, arrow keys on the sound selector and sliders. A changed sound while playing fades out and restarts the chosen source; there may be a short preparation gap. The volume slider changes the stream, not system-wide volume. Bass is capped at +4 dB.
5. Stop playback, then remove the panel item from Xfce if desired. Playback does not start again on panel restart. The saved preference belongs to the local Xfce panel instance.

### Verify, install, update, uninstall

Check your operating system and architecture:

```sh
dpkg --print-architecture
xfce4-panel --version
```

Download the matching package and the release's `SHA256SUMS` and `xfce-release.json`. Compare the package's SHA-256 to both metadata files before installing. For example, with the correct package in your Downloads directory:

```sh
sha256sum ambient-sounds-xfce_0.1.0_amd64.deb
sudo apt install ./ambient-sounds-xfce_0.1.0_amd64.deb
```

Use `arm64` rather than `amd64` in the filename on an ARM64 system. Both package filenames are present in the verified 0.1.0 release. The desktop package is not an APK and does not use the Android signing key. Download a newer matching desktop package and install it with the same command to upgrade. Stop playback first; if the Xfce panel still uses the old binary, remove and re-add the item or restart the panel at your convenience. Never automatically restart the user's panel during a package build or test.

To uninstall, stop playback, remove the panel item, then run:

```sh
sudo apt remove ambient-sounds-xfce
```

The package has no service, startup hook or privileged maintainer script. The package manager removes packaged files; the user's Xfce configuration may retain local preference records. Do not delete unrelated Xfce settings.

### Troubleshooting

- **No panel item:** Check architecture, Xfce version (4.18 or newer) and the installed package with `dpkg -s ambient-sounds-xfce`. Use Xfce's Add New Items dialog after installing. No generic tray or standalone application is installed.
- **Output unavailable:** Check that the desktop's local PulseAudio server or PipeWire PulseAudio compatibility service is running and that the intended default output is available. The app uses the standard local Unix socket; a missing service, route change or failed monitor stops playback. Choose Play again after resolving the cause. It never silently falls back to another speaker or recording.
- **Sound not ready:** The first cabin playback prepares and verifies the local recording; switching may pause briefly. Ensure the package dependencies and exact assets are intact. Reinstall the same verified package if validation fails; do not replace media files with downloads from unrelated sources.
- **No immediate audible stop:** The normal fade and audio buffer drain can last briefly, with a four-second cleanup watchdog. Use system output controls if immediate silence is necessary.
- **Volume or bass:** Sliders apply to this stream, not global system volume. Bass is optional, with +4 dB cap. Comfortable levels vary by output and listener.

Two cabin recordings (737 and A320), Deep rail, Smooth rail, white, pink and brown noise. No music, new pulse model, arbitrary imports, microphone, networking, cloud, login or autostart. A pinned favorite is local only. Keep volume comfortable; there is no hearing-level guarantee.

## Design and boundaries
The external GTK3 module is loaded by the supported Xfce plugin API and keeps no Java renderer process while stopped. On explicit play, a single owned child runs the exact existing `Ambience`, `RailSource`, `RecordingSpec` and `PcmLoop` code. Its fixed recording assets are verified by compressed length/SHA-256, decoded into bounded memory by the system FFmpeg using local file and pipe protocols, then checked against the existing exact PCM SHA-256 and length before playback. There is no generated fallback on failure. No copied proprietary sounds or new synthesis. See [original audio credits](https://github.com/tbols2721/ambient-sounds/blob/main/docs/audio-library.md); the same document is in this package.

The renderer outputs stereo PCM through a local Unix-socket PulseAudio client (`paplay`), compatible with a desktop PipeWire PulseAudio service. The client explicitly uses the default local output at start; monitor errors, output removal or server default changes stop playback conservatively. This is not a guarantee of immediate hardware route detection, acoustical playback or external warning audibility. A missing service or asset fails closed. A short-lived bounded decoder and output process are tied to the renderer; normal Stop allows up to four seconds for the fade/drain before forcing cleanup. Panel removal closes its pipe and sends termination to the dedicated process group; the renderer cleans up its owned children. This is not the same timed watchdog guarantee as normal Stop. Preferences contain only preset IDs and bounded slider settings; no persistent PCM or recording cache. The original Android/iPhone application IDs, signing and sound files are unchanged.

## Build and verification
Use GTK3/libxfce4panel development packages, Java 17+ JDK, FFmpeg and Debian package tools. From a clean exact commit run `xfce/tests/test-renderer.sh` and `xfce/build-deb.sh /absolute/existing/output-directory`. The build checks native architecture, uses compiler hardening and deterministic version/source/mtime and JAR inputs; exact toolchain/OS versions can change compiled bytes. Package inspection checks ELF architecture, package version, exact source marker, allowlisted root-owned files, no symlinks or maintainer scripts, and original audio hashes. The release passed actual native Ubuntu 24.04 amd64 and ARM64 package build and panel acceptance; the same amd64 package was installed and tested in a pinned Debian 13 container. Two identical local AMD64 builds and actual isolated Debian 13 Xfce 4.20.4 panel interaction also passed. See [exact main workflow](https://github.com/tbols2721/ambient-sounds/actions/runs/53228156276) for both successful native jobs; the first publication stopped on an authenticated draft lookup error, then completed through an independently reviewed fixed-ID recovery using the exact same verified main artifacts. No physical speaker/headphone result is claimed. Hosted runners install only into disposable environments, not an owner session. A Linux release has separate version and tag, and must not replace the latest signed Android APK release.

Source and redistribution: the project owner authorized publication of the existing project package; the two recording derivatives retain their CC0 provenance in the bundled audio-library.md. The bundled copyright file does not grant a new blanket license for project source. System libraries and FFmpeg retain their respective distribution terms. No proprietary Apple sample or new pulse source is included.

Sources: [Xfce panel plugin register macros](https://developer.xfce.org/xfce4-panel/libxfce4panel-Panel-Plugin-Register-Macros.html), [Debian package policy](https://www.debian.org/doc/debian-policy/ch-binary.html), [control fields](https://www.debian.org/doc/debian-policy/ch-controlfields.html), [GitHub-hosted runner architectures](https://docs.github.com/en/actions/reference/runners/github-hosted-runners).
