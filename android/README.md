# Android application

This is the native Android application project for the AYN Odin 2 and other
ARM64 Android devices. It uses SDL 3.4.16 and builds only the `arm64-v8a`
ABI. The app shell, SDL Java lifecycle/controller glue, Gradle configuration
and CMake integration are now in this repository.

## Build requirements

- Android Studio with Android SDK Platform 35
- Android NDK 28.2.13676358
- CMake 3.22.1
- JDK 17 (as required by Android Gradle Plugin 8.7.3)
- Network access during the first CMake configure, to fetch SDL 3.4.16
- The user's own legally obtained EV Nova Community Edition r4 files and
  locally generated `generated/c` translation

Open this `android/` directory in Android Studio. Once the game translation
exists, build the `app` debug variant. From a shell with Gradle installed,
the equivalent command is:

```sh
gradle -p android :app:assembleDebug
```

The native CMake target defaults to `EVN_BUILD_GAME=ON`. It deliberately stops
with a clear error if `generated/c` is absent: a shell-only APK would not be a
working game and must not be presented as one.

## Native architecture

- `app/src/main/java/com/evnova/app/EVNovaActivity.java` subclasses SDL's
  Android activity.
- `app/src/main/java/org/libsdl/app/` contains the matching SDL 3.4.16 Java
  lifecycle, audio, controller, USB-HID and input support sources.
- `app/jni/CMakeLists.txt` fetches the matching SDL3 source release.
- `app/jni/src/CMakeLists.txt` compiles the portable runtime and, when local
  generated game C is present, links the monolithic `libmain.so` containing
  SDL's `SDL_main` entry point.
- The Android build does not define `XI_SPLIT`; Android dynamic game-module
  loading is not used.

The SDL source's zlib license is included as `SDL-LICENSE.txt`.

## Game files and saves

Copy the legally obtained game folder to:

```
<app-specific external files directory>/EV Nova/EV Nova.exe
```

The Android entry point reads that location through
`SDL_GetAndroidExternalStoragePath()`. Save data and preferences are stored
under:

```
<app-private internal files directory>/evn-user/
```

No game executable, generated game C, or copyrighted game assets are committed
to this repository. Generate the translation locally by following the
repository's main README. A future Storage Access Framework importer will make
game-folder selection easier; the current first-run setup requires copying the
folder into the app-specific external files directory.

## Validation

The earlier Android NDK 27 checks passed syntax compilation of the Android
launcher entry point and POSIX platform layer. A new CMake workflow now
configures SDL 3.4.16 for Android ARM64 and builds the portable runtime as a
separate target without requiring game-derived source. This is a runtime
compile check, not an APK build.

A complete APK still requires the local `generated/c` game translation.
Installation, lifecycle, rendering, audio, storage and physical controller
behaviour must then be tested on an actual AYN Odin 2 before device support can
be called verified.
