#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
APK="${1:-$ROOT/android/app/build/outputs/apk/debug/app-debug.apk}"
GAME_DIR="${2:-$ROOT/inputs/EV Nova}"
GAME_EXE="$GAME_DIR/EV Nova.exe"
PACKAGE="com.evnova.app"
REMOTE_DIR="/sdcard/Android/data/$PACKAGE/files/EV Nova"
EXPECTED_SHA256="4fd5d9b4b98a0ea8ae479a582e0c353f30d75cb86816d1435cedaf591ceaef32"

if [[ ! -f "$APK" ]]; then
    echo "APK not found: $APK" >&2
    echo "Build it first with ./android/build-debug.sh" >&2
    exit 2
fi
if [[ ! -f "$GAME_EXE" ]]; then
    echo "Game executable not found: $GAME_EXE" >&2
    echo "Pass the EV Nova folder as the second argument if it is elsewhere." >&2
    exit 2
fi

ACTUAL_SHA256="$(python3 - "$GAME_EXE" <<'PY'
import hashlib
import pathlib
import sys
print(hashlib.sha256(pathlib.Path(sys.argv[1]).read_bytes()).hexdigest())
PY
)"
if [[ "$ACTUAL_SHA256" != "$EXPECTED_SHA256" ]]; then
    echo "The executable is not the recorded EV Nova Community Edition r4 build." >&2
    exit 2
fi

if ! command -v adb >/dev/null 2>&1; then
    echo "Android platform-tools (adb) are required." >&2
    exit 2
fi

if [[ -n "${ANDROID_SERIAL:-}" ]]; then
    ADB=(adb -s "$ANDROID_SERIAL")
else
    DEVICES=()
    while IFS= read -r device; do
        DEVICES+=("$device")
    done < <(adb devices | awk 'NR > 1 && $2 == "device" { print $1 }')
    if [[ ${#DEVICES[@]} -ne 1 ]]; then
        echo "Connect exactly one Android device, or set ANDROID_SERIAL to its device ID." >&2
        adb devices -l
        exit 2
    fi
    ADB=(adb -s "${DEVICES[0]}")
fi

echo "Installing EV Nova on ${ADB[*]}..."
"${ADB[@]}" install -r "$APK"
"${ADB[@]}" shell "mkdir -p '$REMOTE_DIR'"
"${ADB[@]}" push "$GAME_DIR/." "$REMOTE_DIR/"

echo "Launching EV Nova..."
"${ADB[@]}" shell am force-stop "$PACKAGE"
"${ADB[@]}" shell am start -n "$PACKAGE/com.evnova.app.EVNovaActivity"

echo "Copied the complete game folder, installed and launched. Watch the device screen and logcat for first-run issues."
