# Android application integration

This directory contains the EV Nova Android-specific overlay. It is not yet a
complete standalone Gradle project or an installable APK.

## SDL3 host

Use the matching SDL3 release's `android-project` template. It supplies the Java
lifecycle/JNI glue, Gradle configuration, resources and native SDL integration.
The checked release for the current port is SDL 3.4.16. Keep its template and
SDL library version in sync.

Copy this overlay's
`app/src/main/AndroidManifest.xml` and
`app/src/main/java/com/evnova/app/EVNovaActivity.java`
into that project, then configure the package/activity name as
`com.evnova.app.EVNovaActivity`. The native application library must be named
`main` and link SDL3.

The native library exports SDL's `SDL_main` entry point, currently implemented
in `tests/boot.c` for Android builds. The initial Android target should be
monolithic (do not define `XI_SPLIT`): the Android launcher calls `boot_run()`
directly and does not yet have an Android-safe dynamic game-module loading path.

## Game data and saves

The current entry point expects legally obtained game files at:

```
<app-specific external files directory>/EV Nova/EV Nova.exe
```

Save data and preferences are written under:

```
<app-private internal files directory>/evn-user/
```

No game executable, generated game C, or copyrighted game assets are committed
to this repository. The translated game C is generated locally from the user's
own game executable, so a complete native build needs that generated source tree
as well as the portable runtime and SDL3. The APK must not silently assume that
these derived files exist in a clean GitHub checkout.

A future in-app Storage Access Framework (SAF) importer should replace the
initial manual-copy requirement.

## Validation so far

The GitHub Actions ARM64 checks have passed for Android NDK 27.2.12479018:

- `tests/boot.c` passes an Android ARM64 syntax-only compile with SDL3 3.4.16
  headers, including the Android `SDL_main` entry point.
- `runtime/portable/plat_posix.c` passes the same syntax-only compile.
- The separate Android runtime compatibility check also passes.

These are compile checks for individual source files. They do not compile the
translated game objects, link the complete SDL application, package an APK, or
prove operation on an Odin 2. The SDL 3.4.16 Android Gradle template currently
specifies NDK 28.2.13676358; the final Gradle build should use the template's
NDK version consistently rather than treating the NDK 27 checks as a finished
app build.

## Remaining work

1. Add the matching SDL3 Android project template and keep its Java/JNI glue.
2. Add the ARM64 monolithic CMake target for generated game C, the portable
   runtime, and SDL3; resolve Android-specific compile and link issues.
3. Build a debug APK from a checkout that has the required locally generated
   game source, without committing game-derived files.
4. Add a SAF game-folder importer and clear first-run instructions.
5. Test installation, lifecycle pause/resume, rendering, audio, storage and
   physical controller input on the AYN Odin 2.
