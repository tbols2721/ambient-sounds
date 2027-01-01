#!/usr/bin/env bash
# Pure mock API contract: no real GitHub, release IDs, credentials, or key.
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
tmp="$(mktemp -d)";trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/fixture/"{release,app,out,bin}
cp "$root/release/"{plan,verify-main}.sh "$tmp/fixture/release/"
cp "$root/app/build.gradle" "$tmp/fixture/app/"
cd "$tmp/fixture"
export REPO=synthetic/repo SOURCE="$(printf 'a%.0s' {1..40})"
printf '%064d\n' 1 > release/signing-cert.sha256
export PATH="$tmp/fixture/bin:$PATH"
cat > bin/gh <<'MOCK'
#!/usr/bin/env bash
set -euo pipefail
case "$*" in
  *git/ref/heads/main*) printf '%s\n' "$SOURCE";;
  *actions/workflows/ci.yml/runs*) printf '1\n';;
  *actions/runs/1/jobs*) printf '%s\n' '{"jobs":[{"name":"Source, DSP, Android build and lint","status":"completed","conclusion":"success"},{"name":"Android emulator smoke","status":"completed","conclusion":"success"}]}';;
  *releases?per_page*) if [[ "${MODE:-}" == malformed ]]; then printf 'malformed\n'; fi;;
  *git/matching-refs/tags/v*) case "${MODE:-}" in orphan) printf 'refs/tags/v0.1.0\tcommit\t%s\n' "$SOURCE";; fail) exit 2;; esac;;
  *) printf 'Unexpected synthetic route\n' >&2;exit 1;;
esac
MOCK
chmod +x bin/gh
[[ "$(release/plan.sh out)" == true ]]
[[ "$(release/plan.sh plan-only out/plan.json)" == true ]]
for mode in malformed orphan fail; do
  if MODE="$mode" release/plan.sh plan-only out/plan.json; then echo "Accepted invalid plan $mode";exit 1;fi
done
sed -i 's/"previous_sha256":null/"previous_sha256":"bad"/' out/plan.json
if release/plan.sh plan-only out/plan.json; then echo 'Accepted changed predecessor';exit 1;fi
echo 'Synthetic first release, duplicate/malformed policy, orphan, API failure and predecessor drift checks passed'
