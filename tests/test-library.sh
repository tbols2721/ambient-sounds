#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)";trap 'rm -rf "$tmp"' EXIT
src=app/src/main/java/io/github/tbols2721/ambientsounds
javac -d "$tmp" "$src/Ambience.java" "$src/RailSource.java" "$src/SoundLibrary.java" tests/SoundLibraryTest.java
java -cp "$tmp" io.github.tbols2721.ambientsounds.SoundLibraryTest
