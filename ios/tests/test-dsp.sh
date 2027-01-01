#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
bin=$(mktemp -t ambient-ios-dsp.XXXXXX)
trap 'rm -f "$bin"' EXIT
${CC:-cc} -std=c11 -Wall -Wextra -Werror -O2 AmbientSounds/DSP.c tests/test-dsp.c -lm -o "$bin"
"$bin"
