#!/usr/bin/env bash
set -euo pipefail
: "${REPO:?}" "${SOURCE:?}" "${RUNNER_TEMP:?}"
[[ "$SOURCE" =~ ^[0-9a-f]{40}$ ]]
apk="${1:?signed APK}"
IFS=$'\t' read -r version code < <(release/inspect-apk.sh "$apk" signed)
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ && "$code" =~ ^[1-9][0-9]{0,9}$ ]]
tag="v$version"
tmp="$(mktemp -d "$RUNNER_TEMP/ambient-publish.XXXXXX")"
trap 'rm -rf "$tmp"' EXIT
pin="$(cat release/signing-cert.sha256)"
cp "$apk" "$tmp/ambient-sounds-$version.apk"
(
  cd "$tmp"
  sha256sum "ambient-sounds-$version.apk" > SHA256SUMS
  python3 - "$version" "$code" "$SOURCE" "$pin" <<'PY'
import hashlib,json,pathlib,sys
v,c,s,p=sys.argv[1:]
apk=pathlib.Path(f"ambient-sounds-{v}.apk")
pathlib.Path("release.json").write_text(json.dumps(dict(schema=1,package="io.github.tbols2721.ambientsounds",version=v,version_code=int(c),source_commit=s,certificate_sha256=p,apk_sha256=hashlib.sha256(apk.read_bytes()).hexdigest()),indent=2,sort_keys=True)+"\n")
PY
)
# Audit every prior published release metadata and monotonicity; do not trust a mutable "latest" marker.
gh api --paginate "repos/$REPO/releases?per_page=100" --jq '.[] | [.tag_name,.draft] | @tsv' >"$tmp/releases.tsv"
while IFS=$'\t' read -r prior draft; do
  [[ "$prior" =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo 'Unexpected release tag'; exit 1; }
  [[ "$prior" == "$tag" ]] && continue
  [[ "$draft" == false ]] || { echo "Unresolved prior draft"; exit 1; }
  mkdir "$tmp/prior"
  gh release download "$prior" --repo "$REPO" --pattern release.json --pattern SHA256SUMS --pattern "ambient-sounds-${prior#v}.apk" --dir "$tmp/prior"
  prev_source="$(gh api "repos/$REPO/commits/$prior" --jq .sha)"
  python3 - "$tmp/prior" "${prior#v}" "$pin" "$code" "$prev_source" <<'PY'
import hashlib,json,pathlib,sys
p,v,pin,code,source=sys.argv[1:]; p=pathlib.Path(p)
m=json.loads((p/"release.json").read_text())
apk=p/f"ambient-sounds-{v}.apk"; digest=hashlib.sha256(apk.read_bytes()).hexdigest()
assert m==dict(schema=1,package="io.github.tbols2721.ambientsounds",version=v,version_code=m["version_code"],source_commit=source,certificate_sha256=pin,apk_sha256=digest)
assert type(m["version_code"]) is int and 0<m["version_code"]<int(code)
assert (p/"SHA256SUMS").read_text()==f"{digest}  {apk.name}\n"
PY
  prior_cert="$("${ANDROID_HOME:?}/build-tools/35.0.0/apksigner" verify --verbose --print-certs "$tmp/prior/ambient-sounds-${prior#v}.apk")"
  [[ "$(grep -c '^Signer #[0-9]* certificate SHA-256 digest:' <<<"$prior_cert")" == 1 ]]
  grep -qx "Signer #1 certificate SHA-256 digest: $pin" <<<"$prior_cert"
  grep -qx 'Verified using v2 scheme (APK Signature Scheme v2): true' <<<"$prior_cert"
  grep -qx 'Verified using v3 scheme (APK Signature Scheme v3): true' <<<"$prior_cert"
  rm -rf "$tmp/prior"
done < "$tmp/releases.tsv"
existing="$(awk -F '\t' -v t="$tag" '$1==t {print $2}' "$tmp/releases.tsv")"
if [[ -z "$existing" ]]; then
  # Existing tag without a release must never be retargeted.
  if gh api "repos/$REPO/git/ref/tags/$tag" >/dev/null 2>&1; then
    [[ "$(gh api "repos/$REPO/commits/$tag" --jq .sha)" == "$SOURCE" ]] || exit 1
  fi
  gh release create "$tag" --repo "$REPO" --target "$SOURCE" --draft --title "Ambient Sounds $version" --notes "Offline APK. Verify SHA256SUMS and the signing certificate in release.json."
  existing=true
fi
if [[ "$existing" == true ]]; then
  [[ "$(gh release view "$tag" --repo "$REPO" --json targetCommitish --jq .targetCommitish)" == "$SOURCE" ]] || { echo "Draft target differs"; exit 1; }
fi
# Reconcile partial draft only, compare each existing byte; never clobber assets or publish mismatches.
gh release view "$tag" --repo "$REPO" --json assets --jq '.assets[].name' >"$tmp/assets.txt"
mapfile -t assets <"$tmp/assets.txt"
for name in "${assets[@]}"; do
   case "$name" in "ambient-sounds-$version.apk"|SHA256SUMS|release.json) ;; *) echo 'Unexpected asset'; exit 1;; esac
   mkdir -p "$tmp/existing"
   gh release download "$tag" --repo "$REPO" --pattern "$name" --dir "$tmp/existing"
   cmp "$tmp/$name" "$tmp/existing/$name"
done
for name in "ambient-sounds-$version.apk" SHA256SUMS release.json; do
  if ! printf '%s\n' "${assets[@]}" | grep -Fxq "$name"; then
    [[ "$existing" == true ]] || { echo 'Incomplete published release'; exit 1; }
    gh release upload "$tag" --repo "$REPO" "$tmp/$name"
  fi
done
# Tag may only materialize when a draft is published. Require exact target when present.
if gh api "repos/$REPO/git/ref/tags/$tag" >/dev/null 2>&1; then
  [[ "$(gh api "repos/$REPO/commits/$tag" --jq .sha)" == "$SOURCE" ]]
fi
if [[ "$existing" == true ]]; then
  release/verify-main.sh
  gh release edit "$tag" --repo "$REPO" --draft=false
fi
[[ "$(gh api "repos/$REPO/commits/$tag" --jq .sha)" == "$SOURCE" ]]
gh release view "$tag" --repo "$REPO" --json url,isDraft,assets
