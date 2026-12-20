#!/bin/bash
# Host-side touch helpers for spike C via the emulator console (shell cannot write /dev/input).
# Usage: touch.sh <serial> doubletap X Y | pinchout | swipe X Y1 Y2. Screen 1080x2400 -> 0..32767.
export PATH="$PATH:${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools"
S=$1; shift
e() { adb -s "$S" emu event send "$@" EV_SYN:0:0 >/dev/null; }
sx() { echo $(( $1 * 32767 / 1080 )); }
sy() { echo $(( $1 * 32767 / 2400 )); }
down() { e EV_ABS:ABS_MT_SLOT:$1 EV_ABS:ABS_MT_TRACKING_ID:$((100+$1)) EV_ABS:ABS_MT_POSITION_X:$(sx $2) EV_ABS:ABS_MT_POSITION_Y:$(sy $3); }
move() { e EV_ABS:ABS_MT_SLOT:$1 EV_ABS:ABS_MT_POSITION_X:$(sx $2) EV_ABS:ABS_MT_POSITION_Y:$(sy $3); }
up() { e EV_ABS:ABS_MT_SLOT:$1 EV_ABS:ABS_MT_TRACKING_ID:-1; }
case "$1" in
  doubletap) down 0 $2 $3; up 0; down 0 $2 $3; up 0 ;;
  pinchout)
    down 0 500 1150; down 1 580 1250
    for d in 40 80 120 160 200 240 280 320 360 400; do move 0 $((500-d/2)) $((1150-d)); move 1 $((580+d/2)) $((1250+d)); done
    up 0; up 1 ;;
  *) echo "unknown: $1" >&2; exit 2 ;;
esac
