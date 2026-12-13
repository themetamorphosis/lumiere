#!/bin/sh
# Runs the same scripted touches on the connected phone and prints how many
# frames were late, one block per pass. Usage: android-jank.sh [package]
# TABS names the bar's places to switch between (default: Lumière's). PASSES picks
# the passes (default: all). Another app: PASSES="scroll switch", so nothing is opened.
set -eu
pkg=${1:-com.lumiere.app}
tabs=${TABS:-Library Discover Home}
first=${tabs%% *}

adb get-state >/dev/null 2>&1 || { echo "no phone: connect one with USB debugging on"; exit 1; }
size=$(adb shell wm size | tail -n 1 | sed 's/.*: //' | tr -d '\r')
w=${size%x*}
h=${size#*x}

# Taps the middle of the first thing on screen labelled $1.
tap() {
	adb shell uiautomator dump /sdcard/jank.xml >/dev/null
	bounds=$(adb shell cat /sdcard/jank.xml | tr '>' '\n' |
		grep -E "(text|content-desc)=\"$1\"" | head -n 1 |
		sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p')
	[ -n "$bounds" ] || { echo "  ($1 not on screen)"; return 1; }
	# shellcheck disable=SC2086
	set -- $bounds
	adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
}

swipe() { adb shell input swipe "$1" "$2" "$3" "$4" 250; }

measure() {
	name=$1
	shift
	adb shell dumpsys gfxinfo "$pkg" reset >/dev/null
	"$@"
	sleep 1
	echo "== $name"
	adb shell dumpsys gfxinfo "$pkg" | tr -d '\r' |
		grep -E '^(Total frames rendered|Janky frames:|50th percentile|90th percentile|99th percentile)'
}

scroll() {
	for _ in 1 2 3 4 5; do swipe $((w / 2)) $((h * 3 / 4)) $((w / 2)) $((h / 4)); done
	for _ in 1 2 3 4 5; do swipe $((w / 2)) $((h / 4)) $((w / 2)) $((h * 3 / 4)); done
}

pages() {
	for _ in 1 2 3; do swipe $((w * 5 / 6)) $((h * 2 / 5)) $((w / 6)) $((h * 2 / 5)); done
	for _ in 1 2 3; do swipe $((w / 6)) $((h * 2 / 5)) $((w * 5 / 6)) $((h * 2 / 5)); done
}

switch() {
	for _ in 1 2; do
		for t in $tabs; do tap "$t" || true; done
	done
}

open() {
	for _ in 1 2 3; do
		adb shell input tap $((w / 4)) $((h / 2))
		sleep 1
		adb shell input keyevent BACK
		sleep 1
	done
}

adb shell am force-stop "$pkg"
adb shell monkey -p "$pkg" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 4
for pass in ${PASSES:-pages scroll open switch}; do
	case $pass in
	pages) measure "swipe the first page" pages ;;
	scroll)
		tap "$first" || true
		sleep 1
		measure "scroll $first" scroll
		;;
	open) measure "open and close" open ;;
	switch) measure "switch tabs" switch ;;
	esac
done
