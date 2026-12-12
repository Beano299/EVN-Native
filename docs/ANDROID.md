# Android port (AYN Odin 2 target)

This document tracks the native Android port. The first device target is the AYN Odin 2
(ARM64 / Android); a conventional Android phone is a secondary compatibility target.

**This is a native Android port, not an emulator or Wine port.** The intended deliverable
is an ARM64 Android application containing a native build of the translated game and
portable runtime.

## Current repository state

The branch `android/odin2-native` contains an Android Gradle application project,
SDL 3.4.16 Java activity/controller/audio/lifecycle sources, an Android manifest,
an NDK CMake build, a native `SDL_main` entry point and Android CI workflows.

The project targets `arm64-v8a`, Android API 26+, Android NDK 28.2.13676358 and
CMake 3.22.1. CMake fetches SDL 3.4.16 at configure time. The first Android build is
monolithic (no `XI_SPLIT` dynamic game module). The native target refuses to build the
game app when `generated/c` is missing, because a shell-only APK would not be a playable
game.

## Verified milestones

- [x] Android Gradle project and ARM64 app configuration added.
- [x] SDL 3.4.16 Java lifecycle, input, controller and audio glue added.
- [x] Android `SDL_main` bridge and app-specific game/save paths added.
- [x] Android NDK syntax checks passed for launcher and POSIX platform sources.
- [x] SDL 3.4.16 and the complete portable runtime compile for Android ARM64;
      CMake produced `libevn_runtime.a`.
- [x] Android game-library CMake target uses C11 and caps Ninja compile concurrency at two
      translated source files to reduce memory pressure (full game link still pending).
- [x] Gradle 8.12 / Android Gradle Plugin 8.7.3 Java compilation passed for the
      Android activity and SDL Java support sources.
- [x] Android helper scripts pass Bash syntax validation.
- [ ] Link the monolithic native game library from local generated game C.
- [ ] Package a debug APK from a checkout with locally generated game source.
- [ ] Install and launch on AYN Odin 2; verify first frame and aspect ratio.
- [ ] Verify pause/resume, focus loss, audio, saves, controller input and sustained play.
- [ ] Add a Storage Access Framework importer and optional touchscreen controls.

## Build architecture

- `android/settings.gradle`, `build.gradle`, `gradle.properties` and the checked-in
  Gradle 8.12 wrapper define the Android app project.
- `android/app/src/main/java/com/evnova/app/EVNovaActivity.java` subclasses SDL's
  Android activity.
- `android/app/src/main/java/org/libsdl/app/` contains SDL 3.4.16's Java platform
  sources, including controller and USB-HID support. SDL's zlib license is included.
- `android/app/jni/CMakeLists.txt` fetches SDL 3.4.16 and generates the bundled font
  declarations before configuring the native target.
- `android/app/jni/src/CMakeLists.txt` builds the portable runtime and, when local
  `generated/c` files are present, links `libmain.so` with the translated game and
  Android `SDL_main`.
- The Android target does not define `XI_SPLIT`; dynamic game-module loading is not
  used for the first Android build.

## Game files, saves and distribution

The current entry point expects the player's legally obtained game folder at:

```
<app-specific external files directory>/EV Nova/EV Nova.exe
```

It uses SDL's Android external-files path for game files and the app-private internal
files path for saves under `evn-user/`. No broad storage permission is requested.

No game executable, generated game C, music, movies or other copyrighted game assets
are committed to this repository. The translated game C is generated locally from the
user's own EV Nova CE r4 files by following the main README. A complete APK therefore
requires that local `generated/c` tree. The project intentionally fails with a clear
CMake error rather than packaging a non-functional app when it is absent.

The mobile release must also wait for written permission to redistribute game content.
Engine/runtime development and a build that expects the player to supply legally
obtained game files can proceed separately.

## Runtime considerations

The shared runtime initializes SDL3 video, events and gamepad support in
`runtime/portable/user32.c`. It creates SDL windows/renderers, polls SDL events and
routes focus changes into the guest Win32 message layer. `runtime/portable/input.c`
translates SDL keyboard and gamepad events into the DirectInput-compatible state used
by the game. This is the intended starting point for Odin 2 controls.

The six bundled fonts are converted by `tools/gen_builtin_fonts.py` into
`build/builtin_fonts.h`; `fonts.c` includes this generated header instead of C23
`#embed`. The Android NDK compatibility workflow has passed this source path.

The native Android `SDL_main()` entry point in `tests/boot.c` gets the app-specific
external and internal paths from SDL3. It expects `EV Nova/EV Nova.exe` under the
external-files directory and stores the guest writable tree under `evn-user/` in
internal storage. The SDL activity owns Android lifecycle and controller dispatch;
real pause/resume and audio-interruption behaviour still needs device testing.

## Next steps

1. Generate the translated game C locally from the user's own EV Nova CE r4 files.
   The uploaded executable matches the repository's recorded CE r4 SHA-256, so the
   committed r4 metadata can be reused without a new discovery pass.
2. Build `./android/gradlew -p android :app:assembleDebug` with the generated C present.
3. Inspect the APK's native libraries and install it on the Odin 2.
4. Verify first launch, rendering, scaling, audio, saves, controller mappings,
   pause/resume and sustained gameplay.
5. Add SAF-based game-folder import and a configurable touch overlay after physical
   controller input is validated.

## Current status

The Android Gradle project, SDL Java glue, manifest, Gradle wrapper and NDK CMake target
are committed. The latest branch commit (`6c9497d`) has all four Android CI workflows green:
Android host entry compatibility (including helper-script syntax), Android NDK
compatibility, Gradle/SDL Java compilation, and the SDL3 + portable-runtime ARM64
CMake build. All four checks completed successfully on that exact commit. These checks validate the Android shell and portable runtime, not the
translated game C. The final game library and playable APK still require the local
translated CE r4 C source. No APK containing the game has yet been built, and no
Odin 2 hardware test has been performed.
