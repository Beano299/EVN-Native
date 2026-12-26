# Optional HUD investigation

Status: investigation only; no gameplay code or Stable changes.

## Goal

Explore a small, optional in-game HUD for EVN-Native while preserving the original Escape Velocity interface as the default. The feature must be per-edition, read-only, and reversible: disabling it must restore the game's original presentation without changing pilots, saves, plug-ins, or game data.

## Findings from the current rendering path

- `shell_present(const uint32_t* px, int w, int h)` receives the completed game frame as pixels, copies it into `sh.last`, then calls `show()`.
- `compose()` copies that frame into the EVN canvas (`sh.cv`) and draws the existing side panel and shell controls. This is the natural place to composite a separate HUD layer without changing the game's own framebuffer.
- `show()` sends the composed pixels to `user32_present()`. On Android, the title-screen starfield is a separate presentation pass; it is not a suitable place to derive gameplay data.
- `shell_flip(Guest* g)` runs on the game's thread and identifies the current screen from the guest call stack. It has access to guest memory through the runtime's `Guest` address space helpers (`rd8/rd16/rd32/rdf32` and `GUEST_PTR`).
- The existing status bar and minimap are already drawn by the game into the captured frame. The shell currently positions/recolours parts of that image; it does not have a validated semantic model of the ship, target, shields, energy, or navigation values.

## Important limitation

The rendering hook is understood, but the investigation has not yet established safe, version-validated guest-memory addresses for live HUD values. Reading guessed addresses would risk displaying corrupt values or crashing the game. Do not implement data reads until each field is traced to the pinned Community Edition r4 executable and validated in-game.

## Proposed first prototype

1. Keep the existing game HUD untouched.
2. Add a separate, optional HUD overlay in the shell canvas, initially limited to information whose source can be proven reliable.
3. Store its enablement in the existing per-edition `presentation.json`; default it to off.
4. Draw only in `SCR_PLAY`, and do not intercept or change game input.
5. Provide an immediate disable path and verify that turning it off restores the original frame exactly.
6. Test Nova first, then confirm unsupported editions/builds leave the option unavailable rather than guessing.

## Validation required before implementation

- Trace candidate values in the CE r4 executable and document their address, type, units, update cadence, and validity conditions.
- Confirm addresses are valid only for the supported image timestamp/build; gate all reads behind that check.
- Check thread timing: capture a consistent snapshot on the guest thread, then render from the snapshot in `compose()`.
- Test with different ships, targets, map states, and plug-in loadouts; confirm no writes to guest memory and no changes to saves or pilots.

## Current decision

Proceed with data-source tracing before drawing a HUD. No HUD controls or gameplay overlay have been added in this investigation commit.

## Data-source tracing results

- The pinned build registry identifies the supported executable as **EV Nova Community Edition r4**, SHA-256 `4fd5d9b4b98a0ea8ae479a582e0c353f30d75cb86816d1435cedaf591ceaef32`. The current metadata is therefore tied to one exact executable, not to arbitrary Nova installations.
- The repository includes `tools/ce_names.py`, which imports names from the CE source checkout's `sym.cpp` into local generated debug metadata. This is a useful route for identifying known globals without copying CE source into this repository.
- The CE symbol map exposes some general globals (main context, current context, screen dimensions, main buffer canvas, status-bar areas and active dialog). It does **not** by itself identify validated player-ship, target, shield, energy, fuel or navigation fields.
- The existing shell screen detector uses CE-r4-specific return addresses to distinguish menu and gameplay. That is evidence for screen gating only; it is not evidence that unrelated data addresses or structures are safe to read.
- The checked-in recompiler metadata describes executable code ranges and function boundaries. It is not a typed map of gameplay data structures. Treating a plausible address or a decompiler label as a validated HUD field would be unsafe.

### Next trace step

Use the local CE r4 symbol map and the pinned executable in a debugger/decompiler to follow the game's own reads and writes for one candidate value at a time (start with player ship identity or shield/energy display). Record the owning structure, pointer chain, field width/type, units, update point and null/transition conditions. Then validate against live gameplay and multiple ship/target states before adding any runtime read. No guest-memory address has been approved for HUD use yet.

### Follow-up against the CE source tree

Read-only review of the public EV Nova CE source tree found two useful but limited clues:

- `src/stat-display-fix.asm` patches the Player Info dialog's turning, acceleration and speed calculations (around CE-r4 addresses `0x0049AF49`, `0x0049B052` and `0x0049B14E/0x0049B1C0`). This confirms where those *display calculations* occur, but the patch operates on temporary floating-point values on the stack; it does not identify a stable player-ship structure or a live HUD data pointer.
- `src/scale-status-bar.asm` adjusts status-bar and minimap layout. It confirms the status bar is drawn by the game and has several rendering/layout call sites, but it does not expose semantic values for shields, energy, fuel, target or navigation.

The CE header `inc/nova.h` types several UI objects (contexts, canvases and dialogs) and declares the known globals. It does not define the gameplay object structures required for a live status overlay. The symbol map's `g_nv_statusBarAreas` is geometry, not the status values themselves.

**Conclusion unchanged:** there is still no defensible live gameplay field or pointer chain to read. The next meaningful step requires inspecting the exact CE-r4 executable in a debugger/decompiler (or observing the relevant values during gameplay) and tracing the game's own accesses. Do not turn the Player Info stack temporaries, UI geometry globals, or nearby addresses into runtime HUD reads.

## Exact CE r4 distribution located

A repository/release-asset search found the upstream public EV Nova Community Edition r4 release. The r4 GitHub release includes:

- `EV_Nova_Community_Edition.zip` (87,952,636 bytes): full distribution package.
- `EV_Nova_CE_Upgrade.zip` (1,322,820 bytes): upgrade package, not assumed to be a complete executable source.

The EVN-Native pinned metadata identifies the target executable by SHA-256:

`4fd5d9b4b98a0ea8ae479a582e0c353f30d75cb86816d1435cedaf591ceaef32`

This is a useful breakthrough: the exact upstream r4 distribution is publicly available, rather than needing to ask the user to locate an arbitrary game copy. However, the release ZIP itself has not yet been downloaded or unpacked in this environment, so the executable path and hash match have not been independently verified. The GitHub connector can inspect release metadata but cannot download release-asset bytes; the browser fetch path for this binary asset was also inaccessible. Do not treat the executable as locally available or start address tracing until the exact file is extracted and its SHA-256 matches the pinned metadata.

The upstream repository's current r5 release is not a substitute. Keep analysis pinned to r4 unless the Android runtime's supported-build registry is deliberately changed in a separate task.

Next step: obtain the exact r4 full distribution ZIP through a supported file-transfer route, extract the executable, verify its SHA-256 against the pinned value, then inspect it with executable-level tooling. No guessed guest-memory reads, runtime code changes, or APK builds are authorized by this investigation.

## Available conversation uploads checked

The currently mounted uploads were inspected for executable candidates. The available `Acheron 1.1.zip` contains Nova plug-in resources and an `.nplay` launcher descriptor, but no `.exe`, `.dll`, or CE executable. The two mounted `shell.c` files are Android shell source, not the Windows guest executable. The previously named EV Classic/EV Override ZIP uploads are not present in the current mounted working directory and were not treated as available evidence. This does not change the need to verify the exact CE r4 executable hash before tracing guest memory.


## User-provided CE r4 installation in EVN-Game-Files

The private repository `Beano299/EVN-Game-Files` has now been populated. Its `main` tree contains:

- `EV Nova CE Read Me.txt`, which explicitly identifies the installation as **EV Nova Community Edition r4** and documents CE-specific features including debug mode and unencrypted pilot files.
- `EV Nova.exe` (1,971,712 bytes), available through the connected GitHub file reader as base64 content.
- The six `Nova Data *.rez` archives, seven `Nova Ships *.rez` archives, three `Nova Graphics *.rez` archives, four `Nova Titles *.rez` archives, `Nova.rez`, plus music, sounds, fonts and supporting files.

This is the first user-provided installation matching the target release description, and it removes the earlier blocker of having no executable candidate identified. The readme establishes the stated release version, but the executable's SHA-256 has **not yet been independently verified** against the pinned value `4fd5d9b4b98a0ea8ae479a582e0c353f30d75cb86816d1435cedaf591ceaef32`. The connected GitHub file reader exposes the executable as base64 but does not directly place binary bytes in the analysis container. Do not start address tracing or approve guest-memory reads until the exact binary can be transferred and its checksum verified.

No files in EVN-Game-Files have been modified. No runtime code, APK, or Stable branch changes were made.


## Executable checksum verified from the private repository

The exact bytes returned by GitHub for `EV Nova.exe` were decoded in-memory and SHA-256 hashed. Result:

- File size: **1,971,712 bytes**
- SHA-256: `4fd5d9b4b98a0ea8ae479a582e0c353f30d75cb86816d1435cedaf591ceaef32`
- Result: **exact match** for the EVN-Native pinned CE r4 executable hash.
- PE header: valid `PE\0\0`; x86 / Intel 386 (`0x014c`), 15 sections, PE32 (`0x010b`).

This verifies that the user's `EV Nova.exe` is byte-for-byte the pinned CE r4 executable. The version/build uncertainty is now resolved.

### Remaining practical limitation

The connected GitHub reader can return the executable as base64 text, allowing its checksum and PE metadata to be verified, but it does not place the binary on the local analysis filesystem. The executable therefore still needs to be attached directly to the conversation (or transferred through another supported binary-file route) before using local disassembly/decompiler tools to trace gameplay fields. No addresses have been guessed and no runtime code has been changed.
