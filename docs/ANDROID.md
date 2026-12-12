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
- [x] Add a manual GitHub Actions cloud-build workflow that checks out game files from a separate private repository, verifies the CE r4 executable hash, generates C on the runner and uploads the ARM64 debug APK as a 14-day artifact.
- [ ] Complete a full cloud build: translate and compile the game, link the native library and package a debug APK.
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

## Cloud build setup (no game files in the public repository)

The manual workflow is `.github/workflows/android-odin2-apk.yml`. It builds only when
you select **Actions → Android Odin 2 APK → Run workflow**. It checks out the Android
port and your separate private game-files repository, verifies the exact CE r4
executable SHA-256, runs `android/build-debug.sh`, and uploads
`evnova-android-arm64-debug` as a 14-day Actions artifact. The private checkout and
generated C are not committed to the public port.

One-time setup in GitHub:

1. Create a **private** repository in your GitHub account for your legally obtained
   EV Nova Community Edition r4 files. Put the contents of the `EV Nova` folder at
   the repository root, so `EV Nova.exe` is at the root alongside `Nova Files`,
   fonts and the other original game data. Do not make this repository public.
2. Create a fine-grained personal access token restricted to that one private game
   repository, with **Contents: Read-only** permission. Do not grant write or
   administration permissions.
3. In `Beano299/EVN-Native`, open **Settings → Secrets and variables → Actions**.
   Add repository variable `EVN_GAME_FILES_REPO` with the private repository name in
   `owner/repository` form. Add repository secret `EVN_GAME_FILES_TOKEN` with the
   read-only token. Never put the token in a workflow file, commit, issue or chat.
4. Open the **Actions** tab, select **Android Odin 2 APK**, press **Run workflow**,
   and wait for the build. On success, open that run and download the
   `evnova-android-arm64-debug` artifact.

The workflow is deliberately manual and read-only against the private game repository.
The artifact expires after 14 days. The first full build may take a while and can still
fail due to runner memory, compiler or Android toolchain issues; a successful APK
build is not yet proof of device compatibility. Anyone with access to the public
repository can see its workflow and build logs, so do not store secrets or game data
in logs.

## Next steps

1. Configure the private game repository and read-only Actions secret/variable above.
2. Run the cloud build and fix any full-game compile or link errors it exposes.
3. Inspect the APK's native libraries and install it on the Odin 2.
4. Verify first launch, rendering, scaling, audio, saves, controller mappings,
   pause/resume and sustained gameplay.
5. Add SAF-based game-folder import and a configurable touch overlay after physical
   controller input is validated.

## Current status

The Android Gradle project, SDL Java glue, manifest, Gradle wrapper and NDK CMake target
are committed. The Android host entry compatibility (including helper-script syntax), Android NDK
compatibility, Gradle/SDL Java compilation, and SDL3 + portable-runtime ARM64 CMake
workflows all passed on code commit `d6ea0210` and docs commit `0d06bd1d`. A manual
full-game cloud APK workflow has since been added in commit `e65a602b`; it has not yet
been run because the private game repository and Actions secret/variable still need
to be configured. Those four CI checks validate the Android shell and portable runtime, not the
translated game C. The new manual workflow is intended to perform that remaining
full-game build using private source files. No APK containing the game has yet been built, and no
Odin 2 hardware test has been performed.
