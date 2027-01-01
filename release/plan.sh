#!/usr/bin/env bash
set -euo pipefail
: "${REPO:?}" "${SOURCE:?}"
output="${1:?artifact directory or plan-only}"
release/verify-main.sh >&2
version="$(sed -n "s/^[[:space:]]*versionName '\([^']*\)'$/\1/p" app/build.gradle)"
code="$(sed -n 's/^[[:space:]]*versionCode \([0-9]*\)$/\1/p' app/build.gradle)"
[[ "$version" =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ && "$code" =~ ^[1-9][0-9]{0,9}$ ]]
tag=v$version
pin="$(cat release/signing-cert.sha256)"; [[ "$pin" =~ ^[0-9a-f]{64}$ ]]
tmp="$(mktemp -d)";trap 'rm -rf "$tmp"' EXIT
# Successful request, no 404/error-as-absence. Inspect exact immutable direct tag refs.
gh api --paginate "repos/$REPO/releases?per_page=100" --jq '.[] | [.tag_name,.draft,.prerelease] | @tsv' >"$tmp/releases"
gh api --paginate "repos/$REPO/git/matching-refs/tags/v?per_page=100" --jq '.[] | [.ref,.object.type,.object.sha] | @tsv' >"$tmp/refs"
python3 - "$tmp" <<'PY'
import pathlib,sys,re
p=pathlib.Path(sys.argv[1]);r=[x.split("\t") for x in (p/"releases").read_text().splitlines()];t=[x.split("\t") for x in (p/"refs").read_text().splitlines()]
assert all(len(x)==3 and re.fullmatch(r"v(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)",x[0]) and x[1] in ("true","false") and x[2]=="false" for x in r)
assert all(len(x)==3 and x[0].startswith("refs/tags/") and x[1]=="commit" and re.fullmatch("[0-9a-f]{40}",x[2]) for x in t)
assert len({x[0] for x in r})==len(r) and len({x[0] for x in t})==len(t)
assert {x[0] for x in r}=={x[0].removeprefix("refs/tags/") for x in t}, "Orphan/missing release tag; manual review"
PY
eligible=true; highest=0
while IFS=$'\t' read -r prior draft pre; do
  prev_source="$(awk -F '\t' -v p="refs/tags/$prior" '$1==p {print $3}' "$tmp/refs")"
  [[ "$prev_source" =~ ^[0-9a-f]{40}$ ]]
  if [[ "$draft" == true ]]; then
    [[ "$prior" == "$tag" && "$prev_source" == "$SOURCE" ]] || { echo "Unresolved draft"; exit 1; }
    continue
  fi
  [[ "$(gh api "repos/$REPO/compare/$prev_source...$SOURCE" --jq .status)" =~ ^(ahead|identical)$ ]]
  mkdir "$tmp/prior"
  gh release view "$prior" --repo "$REPO" --json assets --jq '.assets[].name' | sort >"$tmp/prior-assets"
  printf '%s\n' "ambient-sounds-${prior#v}.apk" SHA256SUMS release.json | sort | cmp - "$tmp/prior-assets"
  gh release download "$prior" --repo "$REPO" --pattern release.json --pattern SHA256SUMS --pattern "ambient-sounds-${prior#v}.apk" --dir "$tmp/prior" >&2
  oldcode="$(python3 - "$tmp/prior" "${prior#v}" "$version" "$pin" "$code" "$prev_source" <<'PY'
import hashlib,json,pathlib,sys
p,v,new,pin,code,source=sys.argv[1:];p=pathlib.Path(p)
m=json.loads((p/"release.json").read_text());apk=p/f"ambient-sounds-{v}.apk";assert apk.stat().st_size<=50*1024*1024
digest=hashlib.sha256(apk.read_bytes()).hexdigest()
assert m==dict(schema=1,package="io.github.tbols2721.ambientsounds",version=v,version_code=m["version_code"],source_commit=source,certificate_sha256=pin,apk_sha256=digest)
old=m["version_code"];assert type(old) is int and old>0
if v==new:assert old==int(code)
else:assert tuple(map(int,v.split(".")))<tuple(map(int,new.split("."))) and old<int(code)
assert (p/"SHA256SUMS").read_text()==f"{digest}  {apk.name}\n"
print(old)
PY
)"
  release/inspect-apk.sh "$tmp/prior/ambient-sounds-${prior#v}.apk" prior "${prior#v}" "$oldcode" >&2
  printf '%s\t%s\n' "${prior#v}" "$oldcode" >>"$tmp/lineage"
  if [[ "$prior" == "$tag" ]]; then eligible=false
  elif (( oldcode > highest )); then
    highest="$oldcode"
    if [[ "$output" != plan-only ]]; then cp "$tmp/prior/ambient-sounds-${prior#v}.apk" "$output/previous.apk"; fi
  fi
  rm -rf "$tmp/prior"
done < "$tmp/releases"
if [[ -f "$tmp/lineage" ]]; then
  python3 - "$tmp/lineage" <<'PY2'
import pathlib,sys
rows=[(tuple(map(int,v.split("."))),int(c)) for v,c in (x.split("\t") for x in pathlib.Path(sys.argv[1]).read_text().splitlines())]
rows.sort()
assert all(a[0]<b[0] and a[1]<b[1] for a,b in zip(rows,rows[1:])), "Non-monotonic historical release versions"
PY2
fi
printf '%s\n' "$eligible"
