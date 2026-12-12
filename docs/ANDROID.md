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

## Status

This branch currently contains planning and acceptance criteria only. No Android source
integration has been completed, no APK has been built, and no device test has been run.
