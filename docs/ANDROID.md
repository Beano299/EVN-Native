# Android port (AYN Odin 2 target)

This document tracks the native Android port. The first device target is the AYN Odin 2
(ARM64 / Android); a conventional Android phone is a secondary compatibility target.

**This is not an emulator or Wine port.** The intended deliverable is an ARM64 Android
application containing a native build of the translated game and runtime.

## Current repository state

The existing runtime already has a shared C implementation and SDL3-based presentation,
audio and input. The build driver currently recognises macOS, Windows and Linux only:
`tools/build.py` selects a POSIX or Windows platform source, uses desktop SDL library
paths, and links a desktop executable. There is no Android Gradle project, Android
manifest, SDL Android Java activity, NDK target, or Android CI job in the current
`main` branch.

The Android work therefore needs a real platform integration; adding an Android target
name to the existing desktop cross-compiler command would not produce a working APK.

## Device target and acceptance criteria

- [ ] Build an ARM64 (`arm64-v8a`) native runtime and translated game module with the
      Android NDK toolchain.
- [ ] Package SDL3 using its supported Android project/activity integration.
- [ ] Launch in landscape, immersive fullscreen, with the game surface fitted to the
      Odin 2 display without stretching the game's aspect ratio.
- [ ] Present the existing software-rendered game frame through SDL3; verify Vulkan
      first, then use SDL's supported fallback if required by the device.
- [ ] Route Odin 2 physical controls through SDL game-controller input. Provide an
      optional touch overlay for devices without a controller.
- [ ] Handle Android pause/resume, focus loss, audio interruption and process recreation.
- [ ] Store pilots, preferences and logs in app-private storage. Import plug-ins and
      total conversions through Android's Storage Access Framework; do not assume
      desktop filesystem paths exist.
- [ ] Verify save/load, sound, music, movies, keyboard/controller navigation and
      sustained gameplay on real Odin 2 hardware.
- [ ] Add an automated build job that produces a debug APK without bundling proprietary
      game files.

## Implementation sequence

1. **Platform/build boundary**
   - Add an Android platform selection to the build system without changing desktop
     defaults.
   - Use NDK clang for `arm64-v8a`; do not use the desktop Zig Linux target as a
     substitute for Android.
   - Build SDL3 for Android and link the runtime against the NDK/system libraries.
   - Audit POSIX assumptions in `plat_posix.c`, especially signals, thread setup,
     memory mapping, dynamic loading and filesystem paths.

2. **Android application shell**
   - Add a Gradle project, manifest, SDL3 activity and native library packaging.
   - Request no network permission for offline gameplay.
   - Set landscape orientation and fullscreen behavior, and correctly handle Android
     lifecycle callbacks.

3. **Input and display**
   - Map SDL controller events to the game's existing input layer and test the Odin 2
     controls.
   - Add a configurable touch overlay only after the physical controls work.
   - Test scaling and frame pacing at the device's native resolution.

4. **Storage and media**
   - Redirect game writes to app-private storage.
   - Use the Storage Access Framework for user-selected plug-in/TC folders.
   - Check the Android media decoder path for the game's movie files; retain SDL audio
     for music and effects.

5. **Packaging and device validation**
   - Produce a debug APK in CI, then install and test it on real ARM64 hardware.
   - Keep the game executable, game data, music and movies out of this repository and
     out of CI artifacts unless distribution rights are explicitly cleared.

## Distribution and rights gate

The project plan records that the mobile release must wait for written permission to
redistribute all game content. Engine/runtime development and a build that expects the
player to supply legally obtained game files can proceed separately, but this branch
must not package or publish the proprietary game assets.

## Latest implementation findings

The shared runtime already initializes SDL3 video, events and gamepad support in
`runtime/portable/user32.c`. It creates SDL windows and renderers, polls SDL events,
and routes focus changes into the guest Win32 message layer. The existing
`runtime/portable/input.c` translates SDL keyboard and gamepad events into the
DirectInput-compatible state used by the game. This is the intended starting point
for Odin 2 controls; a second Android-only renderer or controller stack is not planned.

The Android work has also removed one known compiler incompatibility: the six bundled
fonts are now converted by `tools/gen_builtin_fonts.py` into
`build/builtin_fonts.h`, and `fonts.c` includes that generated header instead of
using C23 `#embed`. The normal native build driver and Android syntax-check workflow
invoke the generator. The updated workflow now includes `fonts.c` in its source list.
This change is committed, but it is **not yet build-verified** because no fresh Actions
run has been produced for the updated workflow.

### Host integration boundary

The current `tests/boot.c` is not an Android entry point. Its `main` requires a game
folder argument, derives the executable and default module paths from desktop paths,
creates a relative `evn-user` tree, mounts those paths into the guest filesystem, and
then initializes the runtime. The Android host should preserve that initialization
sequence while moving the path decisions out of the desktop-only `main`:

- A shared host-start function should accept explicit game-data, writable-user and
  game-module paths.
- Desktop `main` should keep its current command-line behavior and call that function.
- The Android SDL activity should launch the same native host with paths obtained from
  Android's app context; pilots, preferences and logs must live in app-private storage.
- The Android module must be packaged and loaded from a location permitted by Android's
  native-library loading rules. Do not assume a desktop executable directory or current
  working directory.
- SDL's Android activity should own lifecycle integration. Pause/resume and audio
  interruption must be checked against the guest's focus handling before declaring it
  safe to background the app.

The boot sequence has now been factored into `boot_run(game_dir, user_dir, module_path,
argc, argv)`, declared in `tests/boot.h`. The desktop `main` keeps its existing
command-line interface and delegates to this function; an Android build can compile
the shared host with `__ANDROID__` defined (suppressing the desktop `main`) and call
`boot_run` with paths from its app context. An explicit game-module path now takes
precedence over `EVN_MODULE`. This is a host refactor only: there is not yet an Android
caller, and it has not been compiled or run on Android.

### SDL3 Android entry point and app shell

The native host now provides an Android-only exported `SDL_main()` entry point.
It obtains the app-specific external files directory and private internal files
directory through SDL3's Android system APIs, expects the player to place their
legally obtained game folder at `EV Nova/EV Nova.exe` under the former, and puts
the writable guest `C:\\` tree under `evn-user/` in the latter. It deliberately
does not bundle game data or request broad storage permissions.

A small Android activity subclass and landscape manifest have also been added under
`android/app/src/main`. The activity delegates lifecycle and input integration to
SDL3's `SDLActivity`. These files are an overlay for SDL3's official Android project
template, not a complete Gradle project: the SDL Java/JNI glue, Gradle wrapper and
NDK CMake target are still missing. The entry point and Android shell have not yet
been compiled, packaged or device-tested.

### Immediate implementation sequence

1. Keep the shared `boot_run()` entry and validate it with a native Android compile.
2. Bring in the matching SDL3 Android project glue and finish the Gradle/NDK target for
   `arm64-v8a`; the current activity/manifest are only an overlay.
3. Resolve actual NDK compile and link failures, including Android-specific POSIX,
   dynamic-loading and filesystem differences. Prefer a monolithic native library for
   the first Android build unless the game-module loader is proven to work on-device.
4. Launch with a minimal legally distributable app shell and verify the first frame
   before adding touchscreen overlays.
5. Add SAF import for game folders and plug-ins/TCs, lifecycle handling and Odin 2
   controller validation.
6. Produce a debug APK in CI only after the native target builds reproducibly.

## Status

This branch now contains an SDL_main bridge, Android activity/manifest overlay, and shared
host-start code. The Gradle project and NDK build target are still incomplete; no APK has
been built and no device test has been run.
