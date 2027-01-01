# Pipeline

The exact proposed source is checked by a read-only-token workflow on feature and main pushes and pull requests. Required checks (when repository protection supports them): **Source, DSP, Android build and lint**; **Android emulator smoke**. No PR signing, external service integration or publishing. Each run builds exact checked source; the uploaded debug artifact is for testing only and has SHA-256 reported.

- Immutable GitHub Actions commit pins, no checkout credentials retained.
- Pinned Gradle wrapper distribution checksum, Android platform/build tools and AGP version; initial hosted run records dependency checksums for independent review. Until a reviewed verification metadata file is committed, hosted build is a bootstrap only; no production-ready claim. Later builds must enforce the checked metadata.
- Checksum-pinned Gitleaks scans repository tree and history, source permission/export allowlist, deterministic original audio and bounded DSP tests, compiled APK permission/package inspection, Android lint.
- Real disposable hosted API35 emulator tests from user launcher.
- Protect main from force pushes and deletions and require review/green checks where plan/API permits. No self-certification of unavailable hosted checks. Repo stays private.
- Separate versioned signed-release process only after key and release authorization. No release-by-PR or debug artifact presented as release.
