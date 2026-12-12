# Android port: source audit

This audit is based on the current `android/odin2-native` branch and the existing desktop
runtime. It is deliberately separate from the implementation plan in `docs/ANDROID.md`.

## Reusable pieces

- `runtime/portable/plat_posix.c` already implements the platform abstraction using
  pthreads, mmap/mprotect, futexes, POSIX files and clocks. Android is Linux-based, so
  this is a candidate starting point, not proof of Android compatibility.
- `runtime/portable/input.c` already consumes SDL3 keyboard, mouse and gamepad events.
  The SDL gamepad abstraction is a good fit for the Odin 2's physical controls.
- `runtime/portable/shell.c` and `present.c` already present the game's software-rendered
  frames through SDL. A separate Android renderer should not be invented unless device
  testing proves the SDL renderer path insufficient.
- The translated game is built as a separate module (`runtime/xi_module.c`) and the
  runtime host loads it. This split is already used by the desktop launcher.

## Android-specific blockers found

1. **The current boot program is a desktop command-line executable.** `tests/boot.c`
   expects a game folder in `argv[1]`, creates a Wine-like user directory relative to
   the process working directory, and installs desktop crash handlers. An Android app
   must instead obtain its game-data and writable paths from the Android app context.
2. **The build driver has no Android target.** `tools/build.py` recognises macOS,
   Windows and Linux; its cross-build path uses Zig and desktop SDL library layouts.
   Android needs the NDK's `aarch64-linux-android` compiler, Android ABI settings,
   and SDL3's Android build integration.
3. **There is no Android application project.** The repository has no Gradle app,
   manifest, SDL Android activity, JNI/native entry point, or APK packaging workflow.
4. **The dynamic module path needs an Android decision.** The desktop host currently
   locates `ev_game.so` beside its executable (or uses `EVN_MODULE`). Android should
   load the module from the app's native library directory or a verified app-private
   location, not assume a desktop working directory.
5. **Storage is not yet Android-safe.** The current boot path creates relative folders
   and mounts ordinary host paths. Android must pass app-private paths explicitly;
   user-selected plug-ins/TCs need the Storage Access Framework or a supported import
   mechanism.
6. **Lifecycle is unhandled.** Pause/resume, loss of focus, audio interruption,
   controller disconnect/reconnect, and process recreation need explicit integration
   with SDL and the host's game loop.

## Recommended implementation order

1. Add a small Android host entry point that accepts explicit game-data, module, and
   writable-user paths. Keep the desktop `main` path unchanged.
2. Add an Android Gradle/SDL3 project and NDK CMake build for `arm64-v8a`.
3. Compile the existing shared runtime and translated module with the NDK, resolving
   actual compiler/linker failures one at a time. Do not assume that a Linux Zig build
   is an Android build.
4. Implement app-private storage and module discovery before adding touch controls.
5. Map Android lifecycle and Odin 2 gamepad events, then test on physical hardware.
6. Add CI packaging only after a clean NDK build works. CI should produce a debug APK
   without proprietary game assets.

## Validation status

This is a source audit, not a successful build. No Android NDK compile, APK install,
or Odin 2 device test has been performed. Do not mark Android support complete until
those tests pass.
