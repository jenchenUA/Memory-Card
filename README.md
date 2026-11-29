# Memory Card

**English** · [Українська](README.uk.md)

Memory Card syncs your emulator saves between Android devices through **your own Google Drive**, and shows them like a console memory card: every save is drawn as the physical media of its console (cartridge, game card, disc, UMD…), grouped by console, with real game covers.

_Working name of the project: SaveShelf (repository history, `applicationId` `ua.jenchen.saveshelf`, Kotlin packages)._

## Screenshots

<p align="center">
  <img src="screenshots/odin3-ps2-memory-card.jpg" width="49%" alt="PS2 memory card games named from disc images (AYN Odin3)">
  <img src="screenshots/odin3-wii-u.jpg" width="49%" alt="Wii U saves from Cemu (AYN Odin3)">
  <img src="screenshots/odin3-gamecube.jpg" width="49%" alt="GameCube saves from Dolphin (AYN Odin3)">
  <img src="screenshots/thor-automatic-sync.jpg" width="49%" alt="Automatic sync settings (AYN Thor)">
</p>
<p align="center">
  <img src="screenshots/thor-dual-screen.jpg" width="60%" alt="Both screens of the AYN Thor: the grid on top, the selected save and sync buttons below">
</p>

## Features

- **Manual sync with two buttons.** "⬆ Upload" sends local changes, "⬇ Download" brings changes from the cloud. Every save shows its state: synced, has changes, newer in the cloud, conflict, cloud only.
- **Automatic sync, if you want it.** When the app opens, shortly after you leave an emulator, and/or on a schedule in the background (every 15 minutes to 24 hours, on a network). Every 15 minutes is a quick check that syncs only when another device uploaded something new. All off by default; ⋮ → "Automatic sync".
- **Safe by design.** Nothing is overwritten silently: a conflict is settled for you only when one side’s save is clearly newer by its own date (for PS2 cards, game by game), and every replaced or deleted file goes to a local backup first, downloads are hash-checked before they touch anything, and files are written to a temporary copy and renamed.
- **Delete with care.** From this device only, from the cloud only, or everywhere, with **Undo**. Saves deleted from the cloud are removed from Drive for good after 30 days.
- **Real game names.** Taken from ROM file names, the saves' own data, Cemu's game list, PS2 disc images (shared through the cloud with devices that don't have the discs) and 3DS ROM headers.
- **Covers.** From [SteamGridDB](https://www.steamgriddb.com) with your own free API key (the first-run wizard explains how to get one, with a QR code for your phone), or from libretro-thumbnails without a key.
- **Handhelds first.** Full gamepad / D-pad control, layouts for wide, square and tall screens, and dual-screen support on the **AYN Thor**: the save grid on the top screen, the selected save and the sync buttons on the bottom one.
- **Private.** The app only sees its own hidden folder in Drive (`drive.appdata` scope). No servers of ours, no ads, no analytics. See the [privacy policy](PRIVACY.md).
- **13 languages:** English, Ukrainian, Belarusian, Chinese (Simplified), Czech, French, German, Italian, Japanese, Polish, Portuguese, Romanian, Spanish. Android 13+ lets you pick the app language separately in its settings.

## Supported emulators

| Emulator | Consoles | What is synced | Status |
|---|---|---|---|
| RetroArch | NES, SNES, Genesis, GB/GBC/GBA, N64, DS, PS1, PSP | battery saves (`.srm`, `.sav`); PS1 memory cards show one tile per game | ✅ tested |
| PPSSPP | PSP | `SAVEDATA` game folders | ✅ tested |
| Dolphin | GameCube, Wii | GameCube `.gci` saves, Wii title folders | ✅ tested |
| Cemu | Wii U | game save folders (`mlc01/usr/save/00050000/<title ID>`); the active Cemu account's save moves to the active account on another device | ✅ tested |
| NetherSX2 / AetherSX2 | PS2 | memory cards, one tile per game | ✅ tested |
| ARMSX2 | PS2 | the same memory cards, shared with NetherSX2 | ✅ tested |
| Citra / Citra MMJ / Lime3DS | 3DS | game save folders (`title/00040000/<title ID>`), named from the ROMs or the game's extra data | ✅ tested |
| Azahar | 3DS | the same save folders, shared with Citra; also a user folder such as `Games/3DS` | ✅ tested |
| melonDS | DS | battery saves, also from the ROM folder (only `.sav`/`.dsv`, never ROMs) | ✅ tested |
| WatermelonDS | DS | battery saves, shared with melonDS | ✅ tested |
| DuckStation | PS1 | memory cards, one tile per game | ⏸ off in releases for now, see below |

DuckStation on Android 11+ creates its files readable by itself only, so no other app can open them, even with "All files access" (checked on the AYN Odin3), so release builds leave DuckStation out for now; debug builds still offer it, list its files and say why they can’t be read.

Every emulator above except DuckStation has been tested with real saves on two devices. Memory Card keeps a local backup of everything it replaces, but it is a young app: keeping your own backups of saves you care about is still a good idea.

Some emulators write the same save files: Citra and Azahar (3DS), melonDS and WatermelonDS (DS), NetherSX2 / AetherSX2 and ARMSX2 (PS2). Each pair syncs as one save per game, so a save made in one on a phone continues in the other on a handheld. On each device one of them syncs (the folder wizard keeps to that), and a ROM folder two emulators share belongs to one of them only, so no save is synced twice.

Tested on AYN Odin3, AYN Thor and the Android emulator (Android 13 and newer). Save states are not synced by default: they depend on the emulator version.

> On stock Android 11+ the `Android/data` folders of other apps are closed, so emulators that keep saves there (Dolphin on most phones) need "All files access" on handhelds that allow it, or Shizuku support (planned).

## Install

[**➕ Add to Obtainium**](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/jenchenUA/Memory-Card) or in Obtainium → Add App → `https://github.com/jenchenUA/Memory-Card`. Obtainium then installs updates for you.

You can also download the APK from [Releases](https://github.com/jenchenUA/Memory-Card/releases). Signing certificate (SHA-256):

```
19:87:58:7F:00:D2:2B:DD:17:23:B8:B7:6F:3E:BE:13:F2:5D:8C:CD:08:58:E4:E0:F1:F4:21:E5:91:94:F0:6A
```

> **Update every device before deleting saves from the cloud.** Versions before 0.8.0 don't know about cloud deletion and upload such saves again.

## First run

1. **Save folders.** Memory Card finds installed emulators and their save folders. Tick the ones to track; grant folder access (or "All files access") where it asks. Folders anywhere else, including the SD card, can be added manually.
2. **Covers (optional).** Paste your SteamGridDB API key, or skip. You can add it later in ⋮ → "Covers (SteamGridDB)".
3. **Google Drive.** Tap "Connect" and choose your Google account. Then use "⬆ Upload" on the device with your latest saves and "⬇ Download" on the others.

The ⋮ menu also has backup settings (how many copies, for how long), the second-screen switch, access diagnostics and the privacy policy.

## Building

JDK 17+ (the JBR bundled with Android Studio works) and Android SDK Platform 37.

```bash
./gradlew assembleSideloadDebug
```

```bash
./gradlew test lint
```

- **sideload** (default): SAF and "All files access". This is the flavor published in GitHub Releases.
- **play**: SAF only, without `MANAGE_EXTERNAL_STORAGE`. Kept for the future, not published (`applicationId` with a `.play` suffix).
- Debug builds have a `.debug` suffix and install next to the release.

To use Google Drive with your own builds, create a Google Cloud project with the Drive API enabled and an Android OAuth client for `ua.jenchen.saveshelf.debug` with the SHA-1 of your debug key.

## Modules

| Module | Contents |
|---|---|
| `:app` | Application (Hilt), `MainActivity`, navigation, icon, flavors |
| `:core:model` | Plain Kotlin models: emulator profiles, saves, sync status |
| `:core:files` | `FileAccess` with SAF and All-files implementations (Shizuku stub), atomic replace |
| `:core:database` | Room: sources, games, saves, versions, hidden saves (schemas and migrations in `core/database/schemas`) |
| `:core:sync` | Plain Kotlin: `CloudProvider`, version graph, `SyncDecider` (the local/base/remote table) |
| `:core:testing` | `FakeFileAccess`, `FakeCloudProvider` |
| `:data:emulators` | Emulator catalog (`assets/emulator_profiles.json`), detection, config reading, folder probing |
| `:data:saves` | Save scanner, game identification (RetroArch, Dolphin GCI/Wii banners, PPSSPP `PARAM.SFO`), hashes |
| `:data:sync` | `SyncEngine` (upload, download, conflicts, deletion), packaging, backups, stability check, janitor |
| `:data:cloud` | `DriveCloudProvider` (Drive REST v3, appDataFolder), Google authorization |
| `:data:art` | Covers: SteamGridDB and libretro-thumbnails |
| `:feature:setup` | Save folder wizard |
| `:feature:library` | Memory card browser, sync, deletion, covers step, dual screen |
| `:feature:spike` | Access diagnostics and report export |

## Releases

GitHub Actions ([release.yml](.github/workflows/release.yml)) builds, signs and publishes `MemoryCard-<version>.apk` with its `.sha256` for every `vX.Y.Z` tag. `versionName` equals the tag; `versionCode = MAJOR*10000 + MINOR*100 + PATCH`. Tags with a suffix (`v0.9.0-beta.1`) become pre-releases.

## Status

Version 0.8 completed the first phase (MVP): local library, Google Drive sync, conflicts, backups, deletion, covers, handheld UI. Version 0.9 adds automatic sync (when the app opens, after an emulator closes, on a schedule), conflicts settled by the saves' own dates, one tile per game on PS1/PS2 memory cards, Citra MMJ, Azahar, WatermelonDS and ARMSX2, emulators that share saves, and game names and covers for 3DS and DS. Since then: Cemu (Wii U), a 15-minute check for saves from other devices, and PS2 game names from disc images. Next: a full conflict comparison screen, "keep both", version history; later Shizuku for `Android/data`, client-side encryption and other storage providers.
