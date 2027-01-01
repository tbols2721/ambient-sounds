#!/usr/bin/env bash
set -euo pipefail
: "${REPO:?}" "${SOURCE:?}"
[[ "$SOURCE" =~ ^[0-9a-f]{40}$ ]]
[[ "$(gh api "repos/$REPO/git/ref/heads/main" --jq .object.sha)" == "$SOURCE" ]] || { echo "Not current protected main"; exit 1; }
run_id="$(gh api "repos/$REPO/actions/workflows/ci.yml/runs?head_sha=$SOURCE&branch=main&event=push&status=success" --jq '.workflow_runs | map(select(.head_sha=="'"$SOURCE"'" and .event=="push" and .head_branch=="main" and .conclusion=="success")) | first | .id // empty')"
[[ "$run_id" =~ ^[0-9]+$ ]] || { echo 'No successful exact main CI'; exit 1; }
gh api "repos/$REPO/actions/runs/$run_id/jobs?per_page=100&filter=latest" | python3 -c '
import json,sys
jobs=json.load(sys.stdin)["jobs"]
expected={"Source, DSP, Android build and lint","Android emulator smoke","Android API 26 recording decode and playback"}
for name in expected:
    found=[j for j in jobs if j["name"]==name]
    assert len(found)==1 and found[0]["status"]=="completed" and found[0]["conclusion"]=="success", name
print("Verified all exact main CI gates")
'
