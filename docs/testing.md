# Validation and limitations

Host tests use deterministic seeds, independent spectral discrimination metrics, low-frequency boost, DC and peak bounds, continuous sample/buffer boundaries, fast preset changes, finite inputs and fade-out. A separate pure-session policy test verifies frozen duck preference, stale focus identity invalidation, timer expiry and reset boundaries. These do not assess subjective ambience or acoustic sound pressure.

Actual Android emulator launch test checks visible controls, train selection, playback FGS and media session metadata, home and short screen-off, Stop, force-stop, and preference retention. It requires an explicit emulator serial and qemu property. Do not run on someone's physical phone. A compile/lint pass is not emulator evidence. Android focus/route and physical output must be tested on a consented Pixel, plus speaker/headphone/Bluetooth, calls/navigation/music interruptions, timer expiry while screen off, long-running battery/CPU/underrun observation, loudness comfort and audible discontinuities. Do not claim true mixing with other apps or guaranteed overnight behavior until measured. No microphone capture is needed.

Timer is monotonic; when focus-paused and system suspends the process, it will check expiry before resuming. Force stop cannot be bypassed. No claim of recovery after reboot/force stop by design.
