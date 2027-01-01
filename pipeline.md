# Pipeline

The exact proposed source is checked by a read-only-token workflow on feature and main pushes and pull requests. Required checks (when repository protection supports them): **Source, DSP, Android build and lint**; **Android emulator smoke**. No PR signing, external service integration or publishing. Each run builds exact checked source; the uploaded debug artifact is for testing only and has SHA-256 reported.

- Immutable GitHub Actions commit pins, no checkout credentials retained.
- Pinned Gradle wrapper distribution checksum, Android platform/build tools and AGP version; verified Gradle metadata lock required in strict mode. Bootstrap XML from separate branch and PR CI on exact 0c01d303 was byte-identical (SHA-256 987d121529c72ed282d51ec60596788647cae13ed392129e84b5b5da75b6b1b4); 248 components, 424 unique artifact checksums and no project-level exclusions. This is checksum trust-on-first-use, not an independent vendor signature audit. Review future dependency adjustments before committing new hashes.
- Checksum-pinned Gitleaks scans repository tree and history, explicit built-in rules and empty ignore list, inline allow markers ignored, source permission/export allowlist, deterministic original audio and bounded DSP tests, compiled APK permission/package inspection, Android lint.
- Real disposable hosted API35 emulator tests from user launcher.
- Protect main from force pushes and deletions and require review/green checks where plan/API permits. No self-certification of unavailable hosted checks. Repo stays private.
- Separate exact-main versioned signed-release process after key and release authorization; source CI runs synthetic release signer tests without secrets. Sign job has read-only repository access; independent signed emulator acceptance before publication. No release-by-PR or debug artifact presented as release. See docs/releases.md.
