#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
javac -d "$dir" app/src/main/java/io/github/tbols2721/ambientsounds/{Ambience,RailSource,PcmLoop,SourcePreparation,SessionPolicy,RecordingSpec,VerifiedPcmWriter}.java tests/DspTest.java tests/PreparationTest.java tests/SessionPolicyTest.java tests/VerifiedPcmWriterTest.java
java -cp "$dir" io.github.tbols2721.ambientsounds.DspTest
java -cp "$dir" io.github.tbols2721.ambientsounds.SessionPolicyTest
java -cp "$dir" io.github.tbols2721.ambientsounds.PreparationTest
java -cp "$dir" io.github.tbols2721.ambientsounds.VerifiedPcmWriterTest
