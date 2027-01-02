#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
work=$(mktemp -d);trap 'rm -rf "$work"' EXIT
common=app/src/main/java/io/github/tbols2721/ambientsounds
javac --release 17 -d "$work" "$common"/{Ambience,RailSource,PcmLoop,RecordingSpec}.java xfce/src/io/github/tbols2721/ambientsounds/DesktopPlayer.java xfce/tests/io/github/tbols2721/ambientsounds/DesktopPlayerTest.java
java -Xmx128m -cp "$work" io.github.tbols2721.ambientsounds.DesktopPlayerTest app/src/main/assets/audio
