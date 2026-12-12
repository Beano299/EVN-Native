# Android application integration

This directory contains the EV Nova Android-specific overlay, not a complete standalone
Gradle project yet.

## SDL3 host

The activity subclasses SDL3's `org.libsdl.app.SDLActivity`. Build integration must
start from the matching SDL3 release's `android-project` template so that SDL's Java
lifecycle/JNI glue and native SDL library are present. Copy this overlay's
`app/src/main/AndroidManifest.xml` and `app/src/main/java/com/evnova/app/EVNovaActivity.java`
into that project, then configure the package/activity name as
`com.evnova.app.EVNovaActivity`.

The native library must export SDL's `SDL_main` entry point. The current shared host
implements it in `tests/boot.c` for Android builds. It expects legally obtained game
files at:

```
<app-specific external files directory>/EV Nova/EV Nova.exe
```

Save data and preferences are written under:

```
<app-private internal files directory>/evn-user/
```

The game data is not bundled. A future in-app SAF importer should replace the initial
manual-copy requirement.

## Current limitation

There is not yet a Gradle wrapper/build file or a complete NDK CMake target in this
repository. This overlay is not independently buildable and must not be treated as an
APK. The remaining work is to bring in SDL3's Android project glue, define the native
ARM64 target (including the translated game objects and platform runtime), and verify
the build on an Android device.
