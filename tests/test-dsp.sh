#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
javac -d "$dir" app/src/main/java/io/github/tbols2721/ambientsounds/Ambience.java tests/DspTest.java
java -cp "$dir" io.github.tbols2721.ambientsounds.DspTest
