<!--
  Copyright (c) 2026 Cryndal Software

  This Source Code Form is subject to the terms of the Mozilla Public
  License, v. 2.0. If a copy of the MPL was not distributed with this
  file, You can obtain one at https://mozilla.org/MPL/2.0/.
-->
<p align="center">
  <img src="screenshots/icon.png" width="116" alt="Cryndal Files logo">
</p>

<h1 align="center">Cryndal Files</h1>

<p align="center">
  <strong>A fast, ~10.3 MB open-source Android file manager with offline TurboShare v3, Root &amp; Shizuku access, a built-in video and audio player, a 15+ language Code Editor, 10-format Archive Suite, APK Inspector, and split APK installer.</strong>
</p>

<p align="center">
  <a href="https://github.com/cryndal-software/cryndal-files/actions/workflows/build.yml"><img src="https://github.com/cryndal-software/cryndal-files/actions/workflows/build.yml/badge.svg" alt="Build APK"></a>
  <img src="https://img.shields.io/badge/version-3.0.0-00897B?style=flat-square" alt="Version 3.0.0">
  <img src="https://img.shields.io/badge/Android-5.0%2B%20(API%2021--36)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 5.0+ (API 21-36)">
  <img src="https://img.shields.io/badge/APK-~10.3%20MB-0288D1?style=flat-square" alt="APK ~10.3 MB">
  <img src="https://img.shields.io/badge/Kotlin%20%2B%20Compose-Material%203-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin and Jetpack Compose">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MPL--2.0-00897B?style=flat-square" alt="License: MPL-2.0"></a>
</p>

<p align="center">
  <a href="#highlights">Highlights</a> •
  <a href="#screenshots">Screenshots</a> •
  <a href="#features">Features</a> •
  <a href="#turboshare-v3">TurboShare v3</a> •
  <a href="#tech-stack">Tech Stack</a> •
  <a href="#permissions">Permissions</a> •
  <a href="#build--test">Build &amp; Test</a> •
  <a href="#support--credits">Support</a>
</p>

<p align="center">
  <a href="https://cryndal.pages.dev"><strong>🌐 cryndal.pages.dev</strong></a> &nbsp;·&nbsp;
  <a href="https://github.com/cryndal-software/cryndal-files/releases"><strong>📦 Releases</strong></a> &nbsp;·&nbsp;
  <a href="https://github.com/cryndal-software"><strong>🏢 Cryndal Software</strong></a>
</p>

---

**Cryndal Files** combines everyday file management with power-user tools in a featherweight **~10.3 MB** APK — **zero ads, zero analytics, zero trackers, and zero bloat**.

Built cleanly in **Kotlin** and **Jetpack Compose (Material 3)**, it runs smoothly from **Android 5.0 (API 21)** all the way up to **Android 16 (API 36)**, offering everything from offline Wi-Fi Direct / Hotspot QR file sharing to **Root** filesystem remounting, **Shizuku** `Android/data` &amp; `Android/obb` browsing, a multi-language syntax-highlighted **Code Editor**, **10-format Archive Suite**, and **APK Manifest &amp; Certificate Inspector**.

---

## Highlights

| Capability | What Cryndal Files v3.0.0 Delivers |
| --- | --- |
| ⚡ **Featherweight &amp; Fast** | **~10.3 MB** R8-minified release APK • Android 5.0–16 support • Light, Dark &amp; System themes |
| 📡 **TurboShare v3 (`CSH3`)** | **No Bluetooth needed** — offline transfers via Wi-Fi Direct, Local Hotspot + Camera2 QR, or PC/iOS Browser Mode |
| 🎬 **Cryndal Player** | Built-in video and audio player with Media3 + FFmpeg software decoding for 10-bit video, subtitles, equalizer, PiP and background playback |
| 📲 **APK &amp; Split Installer** | Install `.apk`, `.apks`, `.xapk` and `.apkm` bundles with Root, Shizuku or the system installer, plus a storage-wide APK scanner |
| 🛡️ **Root &amp; Shizuku Ready** | Browse `/`, live **R/O ↔ R/W** partition indicator &amp; 1-tap remount, plus Android 11–16 `Android/data` &amp; `obb` bypass |
| 💻 **Built-in Code Editor** | Syntax highlighting for **15+ languages**, line numbers, Find &amp; Replace, 60-step Undo/Redo, snippet bar |
| 📦 **10-Format Archive Suite** | Browse, preview &amp; extract `ZIP`, `7Z`, `RAR`, `TAR`, `GZ`, `BZ2`, `XZ` (+ password support &amp; Zip-Slip guard) |
| 🔍 **APK &amp; App Toolkit** | Deep APK inspector (Manifest, ABI, SHA-256 certs, DEX, permissions) + Installed Apps backup (`.apk` &amp; `.apks`) |
| 🔒 **100% Private** | No accounts, no telemetry, no ad SDKs — network is used only for user-initiated local shares &amp; GitHub update checks |

---

## Screenshots

| Home Dashboard | Bookmarks &amp; Quick Access | Send (TurboShare v3) |
| :---: | :---: | :---: |
| <img src="screenshots/1-home.png" width="220" alt="Home screen with storage, categories and shortcuts"> | <img src="screenshots/2-bookmarks.png" width="220" alt="Bookmarks drawer"> | <img src="screenshots/3-send.png" width="220" alt="Send screen with Wi-Fi Direct, Wi-Fi Hotspot QR and Browser mode"> |

| Receive &amp; Pairing | About &amp; Links | Live Transfer |
| :---: | :---: | :---: |
| <img src="screenshots/4-receive.png" width="220" alt="Receive screen showing device identity and instant QR"> | <img src="screenshots/5-about.png" width="220" alt="About dialog with developer and project links"> | <img src="screenshots/6-send.png" width="220" alt="Active peer-to-peer transfer over Wi-Fi Direct"> |

---

## Features

### 📁 File Manager &amp; Navigation
- **Unified Storage Explorer:** Browse Internal Storage, external SD cards, `Download`, `DCIM`, `Documents`, and privileged system paths from a clean **Home / Files / Share** bottom bar.
- **Smart All-Storage Media Scanner:** Dedicated **Apps, Audio, Docs, Images, Videos, and Recent** categories scan both Internal Storage and SD cards with persistent caching and automatic background refresh.
- **Flexible Views &amp; Sorting:** Toggle **List / Grid** views, show/hide dotfiles, and sort ascending or descending by **Name, Size, Date, or Type**.
- **Full File Actions:** Create folders/files, Rename, Copy, Move, Share via Android, multi-select batch bar, and a persistent **Clipboard** that stays active across directories.
- **Integrity &amp; Inspection:** Built-in **MD5 / SHA-256 checksum calculator** with one-tap copy, detailed Properties sheet (path, permissions, size, timestamps), and fast in-folder search.
- **Custom Bookmarks:** Pin and reorder favorite folders in the quick-access Bookmarks drawer.

---

### TurboShare v3
**High-speed offline peer-to-peer file &amp; app sharing — no internet, no mobile data, no router, and no Bluetooth required.**

Cryndal Files uses a custom persistent binary TCP protocol (**TurboShare v3 / `CSH3`**) with 512 KB chunked streaming, real-time **CRC32 integrity verification**, live **MB/s speed &amp; ETA**, and non-destructive duplicate handling (files save cleanly to `Download/CryndalShare` with automatic numbering).

| Transfer Mode | How It Works | Best For |
| --- | --- | --- |
| **1. Wi-Fi Direct (`P2P + DNS-SD`)** | Discovers nearby Cryndal Files receivers via Wi-Fi P2P service discovery and pairs directly over a high-speed P2P link. | Fast Android-to-Android transfers anywhere without any router or hotspot. |
| **2. Wi-Fi / Hotspot Link + Scan QR** | Receiver opens an instant `LocalOnlyHotspot` (2.4 / 5 GHz) or LAN listener (`49876`). Sender discovers peers automatically via UDP broadcast or pairs in ~1 second using the built-in **Camera2 + ZXing QR Scanner** (with torch toggle) and socket-bound `WifiNetworkSpecifier`. | Maximum throughput &amp; rock-solid connection when Wi-Fi Direct is busy or across different device vendors. |
| **3. Browser Mode (Dual QR)** | Starts a local HTTP server (`8098`) generating both a **Wi-Fi Auto-Join QR** and a **Web URL QR** with a responsive mobile/desktop download UI, HTTP `206` range seeking, and instant `/download-all.zip` streaming. | Sending files or folders to **PC, Mac, Linux, or iPhone** without installing anything on the receiving device. |

**Extra Sharing Capabilities:**
- **Send Installed Apps:** Share single `.apk` files or multi-split **`.apks` bundles** straight from the picker.
- **System Share Target:** Appears directly in Android's native **Share** sheet (`ACTION_SEND` &amp; `ACTION_SEND_MULTIPLE`) to send content from any other app over TurboShare.

---

### 🛡️ Root Manager &amp; Shizuku Access
- **Root Explorer (`/`):** Direct root directory browsing with automatic **Magisk, KernelSU, and APatch** `su` detection.
- **Live R/O vs R/W Indicator &amp; Remount:** Top bar displays live filesystem mount status (`R/O` or `R/W`) for the active directory; includes a **Root Manager** dialog with one-tap **Mount R/W / Mount R/O** controls.
- **Privileged File Editing:** Read, edit, copy, move, rename, and delete files across root/system paths when granted superuser access.
- **`Android/data` &amp; `Android/obb` Bypass (Android 11–16):** Full Scoped Storage access via **Shizuku** (`IShizukuFileService` AIDL `UserService`) with seamless **Root** fallback when Shizuku is inactive.

---

### 💻 Built-in Code &amp; Text Editor
- **15+ Language Syntax Highlighting:** Kotlin, Java/Groovy/Gradle, Python, JS/TS/JSX/TSX/Vue/Svelte, C/C++/C#, Rust, Go, Dart, XML/HTML/SVG, JSON, CSS/SCSS/Less, SQL, Shell/Dockerfile/Makefile, YAML/TOML/INI/Properties/`.env`, and Markdown.
- **Developer Ergonomics:** Line-number gutter, Light &amp; Dark editor palettes, **Find &amp; Replace** with match counter, **60-step Undo/Redo**, quick symbol snippet bar (`{ } ( ) [ ] = ; ->`), word-wrap toggle, and `11sp–22sp` font zoom.
- **Privileged Saving:** Edit config/system files directly inside Root or Shizuku paths with safe temp-cache staging.

---

### 📦 Archive Suite &amp; APK Inspector
- **Browse &amp; Extract 10 Formats:** Open and browse **`ZIP`, `7Z`, `RAR` (v4), `TAR`, `TAR.GZ` (`.tgz`), `TAR.BZ2` (`.tbz2`), `TAR.XZ` (`.txz`), `GZIP`, `BZIP2`, and `XZ`** without full extraction.
- **Smart Archive Tools:** Search inside archives, preview code/text or images straight from entries, extract single items, unlock password-protected `.zip`/`.7z` files, create `.zip` or `.7z` archives, and stay protected against **Zip-Slip** path traversal.
- **APK Inspector &amp; Quick Sheet:** Tap any `.apk` to install, browse internal entries (`classes.dex`, `res/`, `assets/`), or inspect full metadata: Package ID, version comparison against installed version, Min/Target SDK, Native ABIs, Zip entry count, signing certificate **Subject &amp; SHA-256**, requested Permissions, Activities, Services, Receivers, and Providers.
- **Installed Apps Manager:** Search User &amp; System apps, sort by Name or Size, Launch, open Android App Info, inspect APK details, export/backup `.apk` or split `.apks` bundle to `Downloads`, Share, or Uninstall.

---

### 🖼️ Media Viewer, Background Engine &amp; Updates
- **Pinch-to-Zoom Image Viewer:** Smooth pan, double-tap/pinch zoom, and swipe gallery browsing with EXIF orientation support.
- **Background Operations (`FileOperationService`):** Large copy, move, compress, and extract jobs run in a foreground service with progress notification, **Run in Background** mini bar, **Keep Screen On** toggle, and instant cancel.
- **Self-Update &amp; Diagnostics:** Silent background GitHub Releases check on launch (with non-intrusive install prompt that preserves all files/settings), live **Debug Log** viewer, and 1-tap Bug Report prefilled with device specs to `report.cryndal@gmail.com`.

---

## Tech Stack

| Layer | Technology |
| --- | --- |
| **Language &amp; UI** | Kotlin `2.2.21` • Jetpack Compose (BOM `2025.05.00`) • Material 3 • Edge-to-Edge |
| **Architecture** | MVVM + StateFlow • Navigation Compose `2.9.0` (type-safe `@Serializable` routes) • Foreground Service |
| **Privileged I/O** | Rikka Shizuku SDK `13.1.5` (AIDL `UserService`) + Native `su` Root Bridge |
| **Archives &amp; Media** | Apache Commons Compress `1.28.0` • Tukaani XZ `1.12` • Junrar `8.1.2` • AndroidX ExifInterface |
| **Sharing &amp; QR** | Custom `CSH3` TCP binary protocol • Wi-Fi Direct + LocalOnlyHotspot + UDP Discovery • Camera2 + ZXing Core `3.5.3` |
| **Build &amp; Testing** | Android Gradle Plugin `9.1.1` • R8 Shrinker • JUnit 4 + Robolectric `4.14.1` |

---

## Permissions

Cryndal Files follows strict least-privilege practices — sensitive permissions are requested only when you use the feature that needs them:

| Permission | Purpose | When Requested |
| --- | --- | --- |
| `MANAGE_EXTERNAL_STORAGE` / Legacy Storage | Browse &amp; manage files across Internal Storage and SD cards | On first browse setup |
| `NEARBY_WIFI_DEVICES` / `ACCESS_FINE_LOCATION` | Android OS requirement for Wi-Fi Direct &amp; LocalOnlyHotspot discovery | Only when opening **Send / Receive** |
| `CAMERA` | Scan receiver QR codes directly inside **Send → Scan QR** (100% offline via Camera2 + ZXing) | Only when tapping **Scan QR** |
| `REQUEST_INSTALL_PACKAGES` | Install `.apk` files or in-app GitHub updates | Only when installing an APK |
| `POST_NOTIFICATIONS` / `FOREGROUND_SERVICE_DATA_SYNC` | Keep large file operations &amp; transfers running smoothly in background | During background tasks |
| `INTERNET` / `ACCESS_WIFI_STATE` / `CHANGE_WIFI_STATE` | Local Wi-Fi / Browser transfer servers &amp; optional GitHub release check | Local shares &amp; update checks |

---

## Project Structure

```text
├── .github/
│   ├── workflows/build.yml                 CI debug & release APK builds
│   ├── workflows/headers.yml               Automated MPL-2.0 header check
│   ├── ISSUE_TEMPLATE/                     Structured bug report & feature templates
│   └── PULL_REQUEST_TEMPLATE.md            PR review checklist
├── app/
│   ├── build.gradle.kts                    App config (minSdk 21, targetSdk 36, R8, AIDL)
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml         Permissions, ShareTargetAlias, FileProviderLite
│       │   ├── aidl/com/cryndal/files/     IShizukuFileService.aidl IPC contract
│       │   ├── java/com/cryndal/files/
│       │   │   ├── MainActivity.kt         Edge-to-edge host, Compose NavHost, Share intake
│       │   │   ├── data/                   ArchiveHelper, FileUtils, MediaCategoryScanner,
│       │   │   │                           PrivilegedFs, RootHelper, ImageThumbnailCache,
│       │   │   │                           FileProviderLite, UpdateChecker, Dbg
│       │   │   ├── service/                FileOperationService (foreground copy/move/archive)
│       │   │   ├── share/                  TurboShare v3 (TransferProtocol, TransferClient,
│       │   │   │                           TransferServer), WifiDirectController,
│       │   │   │                           HotspotLinkManager, PeerDiscovery, WebShareServer,
│       │   │   │                           ShareQrParser, QrCode, ShareNetwork,
│       │   │   │                           InstalledAppsHelper, ShareIntakeHelper
│       │   │   ├── shizuku/                ShizukuManager, ShizukuFileService
│       │   │   ├── viewmodel/              MainViewModel, SendViewModel, ReceiveViewModel
│       │   │   └── ui/
│       │   │       ├── theme/              Cryndal Light/Dark Material 3 theme & palettes
│       │   │       ├── navigation/         NavRoutes (@Serializable routes)
│       │   │       ├── components/         TopBar, Pills, PulseRadar, FileThumbnail
│       │   │       └── screens/            HomeDashboard, FileBrowserContent, HomeDialogs,
│       │   │                               SendScreen, ReceiveScreen, PickFilesScreen,
│       │   │                               QrScannerDialog, ShareUiComponents, CodeEditorScreen,
│       │   │                               ApkViewerScreen, AppsManagerSheet, ViewerScreens
│       │   └── res/                        Strings, adaptive icon, custom vector drawables
│       └── test/java/com/cryndal/files/    Robolectric & TurboShare protocol unit tests
├── gradle/libs.versions.toml               Centralized dependency version catalog
├── tools/add-headers.mjs                   MPL-2.0 license header verifier
├── CONTRIBUTING.md                         Contribution & code style guidelines
└── SECURITY.md                             Security architecture & vulnerability disclosure
```

---

## Build &amp; Test

Requires **JDK 21** and Android SDK Platform 36 (`compileSdk = 36`, `minSdk = 21`).

```sh
# Run unit & Robolectric tests (including TurboShare v3 CSH3 protocol tests)
./gradlew :app:testDebugUnitTest

# Build debug APK
./gradlew :app:assembleDebug

# Build R8-minified release APK (~10.3 MB)
./gradlew :app:assembleRelease
```

> **Note on license headers:** Every source and CI config file carries the Cryndal Software MPL-2.0 header. You can verify headers locally with `node tools/add-headers.mjs`.

---

## Privacy

Cryndal Files collects **nothing**:
- No analytics, telemetry, crash SDKs, advertising IDs, or user accounts.
- The **only** external network request is an optional check against GitHub Releases for new app versions (`api.github.com`).
- All file transfers and web sharing servers run strictly on your local Wi-Fi, hotspot, or Wi-Fi Direct link.

---

## Support &amp; Credits

- **Developer:** **Mamun M.** — [Cryndal Software](https://github.com/cryndal-software)
- **Website:** [https://cryndal.pages.dev](https://cryndal.pages.dev)
- **Source Code:** [github.com/cryndal-software/cryndal-files](https://github.com/cryndal-software/cryndal-files)
- **General Inquiries:** [contact.cryndal@gmail.com](mailto:contact.cryndal@gmail.com)
- **Bug Reports:** [report.cryndal@gmail.com](mailto:report.cryndal@gmail.com) or [Open an Issue](https://github.com/cryndal-software/cryndal-files/issues/new/choose)

See [CONTRIBUTING.md](CONTRIBUTING.md) if you'd like to contribute, or [SECURITY.md](SECURITY.md) for responsible disclosure.

---

## License

Licensed under the **Mozilla Public License 2.0 (MPL-2.0)**. See [LICENSE](LICENSE) for the full text.

```text
Copyright (c) 2026 Cryndal Software

This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.
```

*"Cryndal" and the Cryndal Files logo are trademarks of Cryndal Software. The MPL-2.0 license covers the source code, not the brand name or icon.*

Cryndal Files is a Cryndal Software project. Cryndal brand guidelines and trademark policy are in [`TRADEMARK.md`](TRADEMARK.md) and the [Cryndal brand repository](https://github.com/cryndal-software/brand).
