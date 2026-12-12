# Android application

This is the native Android application project for the AYN Odin 2 and other
ARM64 Android devices. It uses SDL 3.4.16 and builds only the `arm64-v8a`
ABI. The Gradle project, SDL Java lifecycle/controller/audio glue, manifest,
Gradle wrapper and NDK CMake integration are committed.

## Build requirements

- Android Studio with Android SDK Platform 35
- Android NDK 28.2.13676358
- CMake 3.22.1
- JDK 17
- Network access during the first CMake configure, to fetch SDL 3.4.16
- The user's own legally obtained EV Nova Community Edition r4 files and
  locally generated `generated/c` translation

Open this `android/` directory in Android Studio. Once the game translation
exists, build the `app` debug variant. From the repository root, run:

```sh
./android/gradlew -p android :app:assembleDebug
```

The native CMake target defaults to `EVN_BUILD_GAME=ON`. It deliberately stops
with a clear error if `generated/c` is absent: a shell-only APK would not be a
working game and must not be presented as one.


## One-command local build

After unzipping your own EV Nova Community Edition archive, run this from the
repository root:

```sh
./android/build-debug.sh
```

If the game folder is elsewhere, pass its path:

```sh
./android/build-debug.sh "/path/to/EV Nova"
```

The script checks the executable against the committed CE r4 SHA-256 before
using the existing metadata, builds the Rust recompiler, generates
`generated/c` locally and then assembles the Android debug APK. It does not
upload game files or generated code to GitHub. The expected APK output is
`android/app/build/outputs/apk/debug/app-debug.apk`.

## Install and launch on an AYN Odin 2

After building the APK, enable USB debugging on the Odin 2, connect it to
your computer, and make sure Android Platform Tools (adb) can see it:

```sh
adb devices
./android/install-odin2.sh
```

The installer verifies the CE r4 executable, installs the debug APK, copies
the **entire** EV Nova game folder (including its `.rez` data files) into the
app-specific external files directory, and launches the app. If more than one
Android device is connected, set `ANDROID_SERIAL` to the Odin 2 device ID.
You can pass custom paths as the first (APK) and second (game folder)
arguments:

```sh
./android/install-odin2.sh /path/to/app-debug.apk "/path/to/EV Nova"
```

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
repository's main README. The ADB installer above copies the complete folder into this location. A
future Storage Access Framework importer will make game-folder selection easier.

## Validation

The following GitHub Actions checks have passed:

- Android ARM64 syntax checks for the native SDL entry point and POSIX platform.
- A complete SDL 3.4.16 + portable-runtime CMake compile for `arm64-v8a`,
  producing `libevn_runtime.a`.
- Gradle 8.12 / Android Gradle Plugin 8.7.3 resource, manifest and Java compile
  for the app and SDL Java support sources.

These checks do not compile the translated game C, link the final `libmain.so`,
package a complete playable APK, or verify operation on an Odin 2. A complete
APK still requires the local `generated/c` game translation. Installation,
lifecycle, rendering, audio, storage and physical controller behaviour must
then be tested on an actual AYN Odin 2.
