#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
GAME_DIR="${1:-$ROOT/inputs/EV Nova}"
GAME_EXE="$GAME_DIR/EV Nova.exe"
EXPECTED_SHA256="4fd5d9b4b98a0ea8ae479a582e0c353f30d75cb86816d1435cedaf591ceaef32"

if [[ ! -f "$GAME_EXE" ]]; then
    echo "Game executable not found: $GAME_EXE" >&2
    echo "Unzip EV_Nova_Community_Edition.zip into inputs/ first, or pass the EV Nova folder." >&2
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
    echo "This executable is not the recorded EV Nova Community Edition r4 build." >&2
    echo "Expected: $EXPECTED_SHA256" >&2
    echo "Found:    $ACTUAL_SHA256" >&2
    exit 2
fi

cd "$ROOT"
mkdir -p generated/images/ce-r4
cp "$GAME_EXE" generated/images/ce-r4/EV_Nova.exe

if [[ "${EVN_SKIP_RECOMPILER_BUILD:-0}" != "1" ]]; then
    echo "Building the native recompiler..."
    cargo build --release -p ev-recomp
fi

if [[ "${EVN_SKIP_GAME_TRANSLATION:-0}" != "1" ]]; then
    # Keep host callback pointers and recompiler hook sites in sync; table.c defines each rt_hook_* symbol.
    echo "Translating the verified CE r4 executable to C with dialog callback checkpoints..."
    target/release/ev-recomp recomp \
        --meta meta/EV_Nova.ce-r4.meta.json \
        --image generated/images/ce-r4/EV_Nova.exe \
        --retail generated/images/ce-r4/EV_Nova.exe \
        --out generated/c --all --stats \
        --patches meta/EV_Nova.ce-r4.patches.json \
        --hooks nearest_begin=0x004A43DE,nearest_hit=0x004A4773,nearest_twin=0x004A4A24,nearest_twin=0x004A4A30,nearest_finish=0x004A4424,dialog_created=0x004CF7FB,dialog_dispatch_enter=0x004CFEB2,dialog_dispatch_return=0x004CFEB8

    echo "Extracting pilot stream callbacks plus title-menu dispatch and screen-loop functions..."
    target/release/ev-recomp recomp \
        --meta meta/EV_Nova.ce-r4.meta.json \
        --image generated/images/ce-r4/EV_Nova.exe \
        --retail generated/images/ce-r4/EV_Nova.exe \
        --out generated/pilot-trace \
        --functions 0x004CB260,0x004EEF30,0x004EEFC0,0x004F0FB0,0x004F1000,0x00500180,0x005072A0,0x00508510,0x005278D0,0x00527930,0x00527BD0,0x00527C30,0x00527D40,0x00527F10,0x00527FD0,0x00528070,0x00528120,0x00528130,0x00528160,0x00486880,0x004AB8D0,0x004BC5C0 \
        --patches meta/EV_Nova.ce-r4.patches.json
    if [[ "${EVN_DUMP_PILOT_TRACE:-0}" == "1" ]]; then
        echo "--- Original pilot-loading C translation ---"
        echo "Generated pilot-trace C files (source retained in generated/pilot-trace):"
    find generated/pilot-trace -maxdepth 1 -type f -name 'funcs_*.c' -printf '%f %s bytes\\n' | sort
        echo "--- End pilot-loading C translation ---"
    fi
fi

echo "Building the Android ARM64 plug-in artwork decoder..."
ART_LIB="$ROOT/android/app/src/main/jniLibs/arm64-v8a/libevn_art_android.so"
if [[ ! -f "$ART_LIB" ]]; then
    if ! command -v cargo-ndk >/dev/null 2>&1; then
        cargo install cargo-ndk --locked
    fi
    cd "$ROOT"
    cargo ndk -t arm64-v8a -o android/app/src/main/jniLibs build --release -p evn-art-android
fi

if [[ "${EVN_SKIP_APK_BUILD:-0}" != "1" ]]; then
    echo "Building the Android ARM64 debug APK..."
    GRADLE_ARGS=()
    if [[ "${EVN_TRACE_GDI:-0}" == "1" ]]; then
        GRADLE_ARGS+=("-PevnTraceGdi=true")
        echo "Enabling opt-in GDI and enhanced panel diagnostics..."
    fi
    ./android/gradlew -p android :app:assembleDebug "${GRADLE_ARGS[@]}"
    echo "APK: $ROOT/android/app/build/outputs/apk/debug/app-debug.apk"
fi
