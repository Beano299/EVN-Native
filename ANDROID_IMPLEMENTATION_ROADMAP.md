# Android port implementation roadmap

This file tracks planned work for the EV Nova Android/Odin 2 build. It is a planning document; an item is not complete until it has been implemented and tested on a device.

## Priority 1 — Stabilise the current EV Nova Android build

- [x] Verify AYN Odin 2 built-in physical controls on the 20 December 2026 00:30 APK: D-pad/analogue navigation and selection work in the launcher, flight controls steer/move the ship, and Fire, Thrust and Target respond. User also confirmed virtual controls automatically disappear when a physical controller is detected. Preserve this working detection and auto-hide behaviour.
- [ ] Verify 2ND and Z actions on the Odin 2.
- [ ] Verify MAP, LAND, TGT, NEXT and HYPER actions with physical controls.
- [x] Verify touch controls automatically hide when a physical controller is detected; user confirmed this works as intended.
- [ ] Fix pilot renaming: selecting Rename Pilot must open the Android virtual keyboard and allow text entry.
- [ ] Improve title-screen sizing and in-game text readability; verify on both Odin 2 and Samsung XCover 7.
- [ ] Verify the original EV Nova launcher artwork is used by the installed APK.

## Priority 2 — Add selectable EV scenarios

Keep each scenario's resource files, plug-ins, pilots/saves, fonts and media in its own directory. Do not overwrite the existing EV Nova installation or mix scenario plug-ins.

- [x] Explain and enforce the shared-engine dependency in the Android launcher: EV Classic and EV Override remain separate selectable games, but require EV Nova Community Edition to be imported once first. Selecting either without Nova offers to open the Nova ZIP importer; after import, the selected edition can be launched directly. User has now confirmed that all games launch and the Nova-engine-required message appears correctly when Nova is not installed/imported.

### EV Classic for Nova 1.1.6

- [ ] Add as a separate selectable scenario.
- [ ] Package the supplied `Nova Files` resources: `EV Data.rez`, `EV Fixes.rez`, `EV Graphics.rez`, `EV Sounds.rez`, and `EV Titles.rez`.
- [ ] Include its supplied `Sillycon.ttf` and test the interface font on Android.
- [ ] Test its optional `EV Manual Flares.rez` and `EV AI Rocket Hack.rez` plug-ins separately.
- [ ] Test the supplied intro video and music on Android.
- [ ] Preserve its own `Pilots` and plug-in folders.
- Source instructions require EV Nova Community Edition r4 or later (or EV Nova mod 4 or later).

### EV Override for Nova 1.1.6

- [ ] Add as a separate selectable scenario.
- [ ] Package its supplied `Override Data 1.rez`, `Override Data 2.rez`, `Override Fixes.rez`, `Override Graphics.rez`, `Override Sounds.rez`, and `Override Titles.rez`.
- [ ] Include its supplied `Sillycon.ttf` and test the interface font on Android.
- [ ] Test optional `EVO Random Mission Fix.rez` and `EVO AI Rocket Hack.rez` plug-ins separately.
- [ ] Test the supplied intro video and music on Android.
- [ ] Preserve its own pilots and plug-in folders.
- Source instructions require EV Nova Community Edition r4 or later (or EV Nova mod 4 or later).

## Priority 3 — rEV 1.1 enhancement for EV Classic

- [ ] Offer rEV as an optional add-on to EV Classic, not as a standalone scenario.
- [ ] Follow the supplied installation instructions: install the latest EV Classic for Nova first, then place selected .rez files in that scenario's plug-ins folder.
- [ ] Include `rEV Base.rez`, `rEV Ships.rez`, `rEV Universe.rez`, and `rEV Yards.rez` in the tested base configuration.
- [ ] Offer optional `rEV Data.rez` and `rEV xData.rez` separately and test compatibility.
- [ ] Offer `rEV XL Ships 1.rez` and `rEV XL Ships 2.rez` only with the xData configuration, as recommended by the supplied readme.
- [ ] Retain the included rEV graphics licence and required creator credits in any redistributed package.
- [ ] Test each add-on combination for resource conflicts, startup stability and gameplay.

## Priority 4 — Quality-of-life options requested for Android

Status notes below are based on the current Android source review. A planned item is not complete until it is implemented and verified on-device.

### Controller profiles and feedback

- [ ] Add multiple named controller profiles (for example AYN Odin 2 and Bluetooth controller profiles). The current `EVNovaGamepad` stores one set of bindings and settings in the shared `evnova_gamepad` preferences; preserve the existing default profile and add profile selection/import-safe storage.
- [ ] Add controller vibration on/off. First verify Android device vibration support and whether the connected controller exposes a usable rumble interface; show the option only where it can work.

### Display

- [ ] Add an enhanced-contrast display option. First identify whether the game renderer exposes a safe palette/shader/filter hook; avoid changing original game assets.
- [ ] Add a sharper-graphics option. Audit the renderer, scaling and texture filtering paths first, then expose only settings that produce a measurable improvement without breaking the original pixel/art style.

### Saves and session handling

- [ ] Investigate and implement Quick Save / Quick Load if the native game engine exposes a safe save-state or pilot-save operation. Do not assume Android can safely snapshot the running game.
- [ ] Add multiple selectable save slots, keeping each game's/scenario's pilot data separate. Existing launcher pilot import/export is present, but it is not an in-game quick-save or slot manager.
- [ ] Add an automatic save when returning to the launcher, only after a reliable engine save hook exists; avoid overwriting a good save on an unsafe or failed exit.
- [ ] Verify pause/resume when the app loses focus or the user switches apps. Android/SDL lifecycle callbacks exist in the platform layer, but gameplay pause behaviour has not yet been confirmed; test focus loss, app switching, screen-off and return-to-game on both target devices.

### Audio

- [ ] Add separate music and sound-effects volume controls if the engine exposes separate audio channels/buses. Audit the native audio mixer first.
- [ ] Add a mute option. Persist it per game/scenario and ensure it does not interfere with Android system volume or audio focus.

### Help and launcher presentation

- [ ] Add a built-in help and controls guide covering touch controls, gamepad mappings, menus, targeting, landing, map and hyper-jump actions.
- [x] Launcher cover artwork is already present for NOVA, CLASSIC and OVERRIDE (`nova_cover.webp`, `classic_cover.webp`, and `override_cover.webp`).
- [ ] Add fuller game/scenario descriptions alongside the existing cover artwork. Keep the current artwork and launcher layout; descriptions should identify each edition and its installed/available status.

## Acceptance checks

- [x] Each scenario launches independently from the in-app selector (user-confirmed on-device).
- [ ] Switching scenarios does not mix or delete pilots, saves, plug-ins or settings. Code review confirms the native runtime derives a separate `EVN_HOME/<EVN_EDITION>/` directory for each selected game, with its own `Pilots/`, `Plugins/` and `edition.json`; Classic/Override scenario resources are mounted from their own imported edition folders. This is source-level confirmation only; cross-edition save and plug-in isolation still needs on-device testing.
- [x] Original EV Nova still launches (user-confirmed on-device).
- [x] Touch and physical controls work in menus and gameplay on the AYN Odin 2; virtual controls auto-hide when physical controls are detected.
- [ ] Fonts, graphics, audio and intro media are checked on actual Android hardware.
- [ ] Only mark a scenario as supported after testing on the Odin 2 and a second Android device.

## Display scaling and aspect ratio

- [x] Confirm Android reports the live surface dimensions and display density to SDL whenever the surface is created or resized.
- [x] Confirm touch-control positions use screen-relative coordinates; button sizes remain density-based and user-adjustable.
- [x] Change Android frame presentation from forced stretching to SDL's aspect-preserving letterbox presentation. The game now scales to fit the display without distorting its original proportions; unused space is letterboxed only when the source and device aspect ratios differ.
- [ ] Verify the title screen and gameplay on AYN Odin 2 and Samsung XCover 7, including readability, touch-control alignment and any letterbox bars.

## Priority 4 — Android quality-of-life features

### App switching and lifecycle pause/resume

- [x] Confirm the Android/SDL lifecycle path pauses the native game when the app is backgrounded: SDLActivity calls `pauseNativeThread()` from `onPause()` on normal single-window devices, and from `onStop()` on multi-window devices.
- [x] Confirm the EV Nova activity releases held gamepad inputs and closes transient map/route controls in `onPause()`.
- [ ] Test on AYN Odin 2 and Samsung XCover 7: switch to Home/another app and return; verify gameplay remains paused while backgrounded, resumes cleanly, and no controls remain stuck.
- [ ] Decide whether an explicit in-game pause overlay is needed in addition to SDL's native pause.

### Save system and remaining options

- [ ] Inspect live pilot-save behaviour before implementing Quick Save, Quick Load, multiple slots or autosave. Android currently imports and exports `.plt` pilot files and backs up an existing pilot before import; the native runtime supports file writes and flushes, but the actual in-game save timing and safe capture point still need verification.
- [x] Inspect audio mixing paths: music and sound effects have separate playback paths and gain handling; sound effects use SDL-compatible Android playback, and a shared player mute is present.
- [ ] Add and test an Android-compatible music decoder. `music.c` has no Android decoder selected, so imported `.mp3`/`.m4a` music is skipped even though the music playback path exists on other platforms. Archive inspection confirms all three supplied Nova/Classic/Override music tracks are ordinary MP3 files (stereo, 44.1 kHz); Android's NDK MediaExtractor/MediaCodec APIs are available from API 21 and the app minimum is API 26. `quicktime.c` resolves the guest media path to a host path before calling `music_open`, and the importer extracts the ZIP contents to ordinary files. Candidate implementation: decode with NDK MediaExtractor + MediaCodec, convert the decoder's PCM output with SDL_AudioStream, then append the existing 16-bit stereo 44.1 kHz PCM chunks.
- [ ] Add and test an Android-compatible video decoder. Android currently links `movie_none.c`, so intro videos and other movies with pictures do not open; the existing video decoders target Apple, Windows and Linux. Supplied Classic/Override intros are MP4 (MPEG-4 video + AAC audio); Nova race clips are MOV containers with MPEG-4 video. Android NDK MediaExtractor + MediaCodec is a candidate, but frame conversion/timing and archive-backed VFS paths still need investigation.
- [ ] Check whether existing music/SFX volume and mute controls are exposed in the Android UI; add UI only if a useful control is missing.
- [x] Inspect rendering paths: the runtime already applies game-requested gamma ramps, supports colour-filter effects, and carries texture-filter settings. These are rendering capabilities, not user-facing Android graphics controls; no existing Android contrast/sharpness control was found. Do not add a duplicate or speculative graphics menu without a concrete, testable user benefit.
- [x] Add a built-in Help & Controls guide inside Gamepad Configuration, covering flight, combat, navigation, other actions, default AYN Odin 2 bindings and profile customisation.
- [x] Improve the launcher scenario descriptions without changing the Nova, Classic or Override cover artwork: concise two-line subtitles plus an information dialog for each scenario, based on the supplied edition readmes. Device readability still needs to be checked on the Odin 2 and XCover 7.
