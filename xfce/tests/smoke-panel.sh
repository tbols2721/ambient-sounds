#!/usr/bin/env bash
set -euo pipefail
# Run ONLY from a fresh disposable hosted runner/isolated mount+PID namespace.
[[ "${AMBIENT_XFCE_DISPOSABLE:-}" == yes ]] && test ! -e /dev/snd
uid=$(id -u);test "$uid" -ne 0
runtime="/run/user/$uid"
test -d "$runtime" && test -O "$runtime" && test ! -e "$runtime/pulse"
test -n "${DISPLAY:-}" && test -n "${DBUS_SESSION_BUS_ADDRESS:-}"
work=$(mktemp -d);chmod 700 "$work"
export HOME="$work/home" XDG_CONFIG_HOME="$work/config" XDG_CACHE_HOME="$work/cache" XDG_DATA_HOME="$work/data"
export XDG_RUNTIME_DIR="$runtime" LC_ALL=C GDK_BACKEND=x11
dbus-update-activation-environment HOME XDG_CONFIG_HOME XDG_CACHE_HOME XDG_DATA_HOME XDG_RUNTIME_DIR LC_ALL GDK_BACKEND
mkdir -m 700 -p "$HOME" "$XDG_CONFIG_HOME" "$XDG_CACHE_HOME" "$XDG_DATA_HOME" "$runtime/pulse"
export AMBIENT_EVIDENCE="$(realpath "${1:?existing evidence directory}")"
test -d "$AMBIENT_EVIDENCE"
here=$(cd "$(dirname "$0")";pwd)
pactl_local(){ pactl --server="unix:$runtime/pulse/native" "$@"; }
pulseaudio -n --daemonize=no --exit-idle-time=-1 --log-target=stderr --load="module-native-protocol-unix socket=$runtime/pulse/native" >"$work/pulse.log" 2>&1 &
pulse=$!
panel= wm=
cleanup(){
    test -z "$panel" || kill "$panel" 2>/dev/null || :
    test -z "$wm" || kill "$wm" 2>/dev/null || :
    kill "$pulse" 2>/dev/null || :
    wait "$pulse" 2>/dev/null || :
    # Fixed fixture-owned files only; evidence bounded and no private data.
    for log in pulse panel wm;do test ! -f "$work/$log.log" || tail -c 200000 "$work/$log.log" >"$AMBIENT_EVIDENCE/$log.log";done
    rm -rf "$work"
}
trap cleanup EXIT
for i in $(seq 1 60);do if pactl_local info >/dev/null 2>&1;then break;fi;sleep .1;done
pactl_local info >/dev/null
test -z "$(pactl_local list sinks short)"
export AMBIENT_TEST_MODULE=$(pactl_local load-module module-null-sink sink_name=ambient_test)
[[ "$AMBIENT_TEST_MODULE" =~ ^[0-9]+$ ]]
pactl_local set-default-sink ambient_test
xfconf-query -c xfce4-panel -p /panels -n -t int -s 1 -a
xfconf-query -c xfce4-panel -p /panels/panel-1/position -n -t string -s 'p=6;x=0;y=0'
xfconf-query -c xfce4-panel -p /panels/panel-1/size -n -t uint -s 40
xfconf-query -c xfce4-panel -p /panels/panel-1/length -n -t double -s 100
xfconf-query -c xfce4-panel -p /panels/panel-1/plugin-ids -n -t int -s 1 -a
xfconf-query -c xfce4-panel -p /plugins/plugin-1 -n -t string -s ambient-sounds
xfwm4 --compositor=off >"$work/wm.log" 2>&1 & wm=$!
xfce4-panel --disable-wm-check >"$work/panel.log" 2>&1 & panel=$!
timeout 100s python3 -B "$here/native-panel.py" first
# Normal panel quit triggers plugin cleanup; no restart of playback is allowed.
xfce4-panel --quit
for i in $(seq 1 60);do if ! kill -0 "$panel" 2>/dev/null;then break;fi;sleep .1;done
! kill -0 "$panel" 2>/dev/null
wait "$panel" || :
panel=
test -z "$(pactl_local list sink-inputs short)"
xfce4-panel --disable-wm-check >>"$work/panel.log" 2>&1 & panel=$!
timeout 100s python3 -B "$here/native-panel.py" restart
test -z "$(pactl_local list sink-inputs short)"
echo 'Actual Xfce panel start, controls, switch, favorite, route failure, restart and no autoplay verified'
