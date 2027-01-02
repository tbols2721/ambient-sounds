#!/usr/bin/env bash
set -euo pipefail
umask 022
cd "$(dirname "$0")/.."
out="$(realpath "${1:?existing output directory}")"
test -d "$out"
version=$(cat xfce/VERSION); [[ "$version" =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]]
arch=$(dpkg --print-architecture); [[ "$arch" = amd64 || "$arch" = arm64 ]]
multiarch=$(gcc -print-multiarch)
source=$(git rev-parse HEAD);[[ "$source" =~ ^[0-9a-f]{40}$ ]]
test -z "$(git status --porcelain --untracked-files=all)"
export SOURCE_DATE_EPOCH=$(git show -s --format=%ct "$source")
export TZ=UTC LC_ALL=C
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
pkg="$work/package"; classes="$work/classes"
install -d "$pkg/DEBIAN" "$pkg/usr/lib/$multiarch/xfce4/panel/plugins" "$pkg/usr/share/xfce4/panel/plugins" "$pkg/usr/lib/ambient-sounds-xfce" "$pkg/usr/share/ambient-sounds-xfce/audio" "$pkg/usr/share/doc/ambient-sounds-xfce" "$classes"
target="$pkg/usr/lib/$multiarch/xfce4/panel/plugins/libambient-sounds.so"
flags=(-std=gnu11 -fPIC -shared -O2 -Wall -Wextra -Werror -fstack-protector-strong -D_FORTIFY_SOURCE=2 -Wl,-z,defs,-z,relro,-z,now)
# Local development only: verified extracted Debian headers allow a build without apt install.
# CI uses the normal distro pkg-config path and never this override.
if [[ -n "${XFCE_ISOLATED_DEV_ROOT:-}" ]];then
 s=$(realpath "$XFCE_ISOLATED_DEV_ROOT"); [[ "$arch" = amd64 ]] # local verified Debian13 header fixture
 gcc "${flags[@]}" -o "$target" xfce/src/panel.c $(pkg-config --cflags glib-2.0 gio-2.0) \
   -I"$s/usr/include/xfce4" -I"$s/usr/include/xfce4/libxfce4panel-2.0" -I"$s/usr/include/gtk-3.0" \
   -I"$s/usr/include/atk-1.0" -I"$s/usr/include/cairo" -I"$s/usr/include/gdk-pixbuf-2.0" -I"$s/usr/include/pango-1.0" \
   -I"$s/usr/include/harfbuzz" -I"$s/usr/include/freetype2" -I"$s/usr/include/fribidi" -I"$s/usr/include/pixman-1" \
   $(pkg-config --libs glib-2.0 gio-2.0) -Wl,-l:libxfce4panel-2.0.so.4 -Wl,-l:libgtk-3.so.0 -Wl,-l:libgdk-3.so.0 -Wl,-l:libatk-1.0.so.0
else
 gcc "${flags[@]}" -o "$target" xfce/src/panel.c $(pkg-config --cflags --libs libxfce4panel-2.0 gtk+-3.0 gio-2.0)
fi
strip --strip-unneeded "$target"
chmod 755 "$target"
common=app/src/main/java/io/github/tbols2721/ambientsounds
javac --release 17 -d "$classes" "$common"/{Ambience,RailSource,PcmLoop,RecordingSpec}.java xfce/src/io/github/tbols2721/ambientsounds/DesktopPlayer.java
# Fixed file order and timestamps for deterministic JAR within the same compiler/toolchain.
(cd "$classes"; mapfile -t entries < <(find . -type f -printf '%P\n'|sort); jar --create --file "$pkg/usr/lib/ambient-sounds-xfce/player.jar" --date="$(date -u -d "@$SOURCE_DATE_EPOCH" '+%Y-%m-%dT%H:%M:%SZ')" "${entries[@]}")
install -m 644 xfce/ambient-sounds.desktop "$pkg/usr/share/xfce4/panel/plugins/ambient-sounds.desktop"
install -m 644 app/src/main/assets/audio/aircraft-{737,a320}.flac "$pkg/usr/share/ambient-sounds-xfce/audio/"
install -m 644 docs/audio-library.md "$pkg/usr/share/doc/ambient-sounds-xfce/audio-library.md"
install -m 644 xfce/README.md "$pkg/usr/share/doc/ambient-sounds-xfce/README.md"
install -m 644 xfce/CHANGELOG.md "$pkg/usr/share/doc/ambient-sounds-xfce/CHANGELOG.md"
install -m 644 xfce/copyright "$pkg/usr/share/doc/ambient-sounds-xfce/copyright"
printf '%s\n' "$source" > "$pkg/usr/share/ambient-sounds-xfce/SOURCE"
cat > "$pkg/DEBIAN/control" <<CONTROL
Package: ambient-sounds-xfce
Version: $version
Architecture: $arch
Section: sound
Priority: optional
Maintainer: Ambient Sounds contributors <tbols2721@users.noreply.github.com>
Depends: xfce4-panel (>= 4.18), libxfce4panel-2.0-4 (>= 4.18), libgtk-3-0t64 (>= 3.24), libglib2.0-0t64 (>= 2.72), libatk1.0-0t64, libc6 (>= 2.34), default-jre-headless | java17-runtime-headless, ffmpeg, pulseaudio-utils
Homepage: https://github.com/tbols2721/ambient-sounds
Description: Offline Ambient Sounds plugin for the Xfce panel
 A native panel control for continuous original rail/noise and
 two verified CC0 cabin recordings. No autoplay or recording.
CONTROL
chmod 644 "$pkg/usr/lib/ambient-sounds-xfce/player.jar" "$pkg/usr/share/ambient-sounds-xfce/SOURCE" "$pkg/DEBIAN/control"
find "$pkg" -type d -exec chmod 755 {} +
find "$pkg" -exec touch -h -d "@$SOURCE_DATE_EPOCH" {} +
name=ambient-sounds-xfce_${version}_${arch}.deb
test ! -e "$out/$name"
dpkg-deb --root-owner-group --build "$pkg" "$out/$name"
python3 -B xfce/tests/verify-deb.py "$out/$name" "$arch" "$version" "$source"
