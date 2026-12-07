<p align="center">
  <img src="screenshots/icon.png" width="112" alt="Cryndal Files icon">
</p>

<h1 align="center">Cryndal Files</h1>

<p align="center">A fast, simple file manager for Android with offline file transfer built in — written in Kotlin and Jetpack Compose.</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MPL--2.0-00897B" alt="License: MPL-2.0"></a>
  <img src="https://img.shields.io/badge/Android-5.0%2B-3DDC84" alt="Android 5.0+">
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-5C6BC0" alt="Kotlin and Jetpack Compose">
  <img src="https://img.shields.io/badge/version-2.0-F57C00" alt="Version 2.0">
</p>

<p align="center"><a href="https://cryndal.pages.dev/">All Cryndal apps, in one place: cryndal.pages.dev</a></p>

Cryndal Files does the everyday things: browse storage, move files around,
unzip an archive, find something you saved last week. It also copies files
between two phones with no router, no internet and no account: Wi-Fi Direct,
the same Wi-Fi network, or a plain link you open in a PC browser.

No ads, no analytics, no cloud.

## Highlights

**Send a folder to the phone next to you.** Wi-Fi Direct pairs two phones with
no router and no internet. On one Wi-Fi network both phones find each other by
name. Or start the browser mode, scan the QR code, and pull the files from a PC.
Folders are zipped on the fly, the receiver accepts before anything is written,
and an existing name gets a number instead of being overwritten.

**Reach `Android/data` and `Android/obb`.** Scoped storage stops most file
managers at the door. With Shizuku running, or root, this one walks in: private
app folders, game OBB files, the system partition, with a real read/write or
read-only check before it writes.

**Open an APK and read it.** Package name, version, SDK range, permissions,
components, dex files and the signing certificate, without installing anything.
Pull the APK out of an installed app, share it, or hand it to the installer.

**Look inside an archive first.** Zip, 7z and RAR open in place, extract to the
folder you pick, and can be created from a selection or a whole folder.

**A code editor in the file list.** Kotlin, Java, Python, C++, HTML, JS, JSON,
XML, Markdown and shell, with syntax colouring, line numbers, find and replace.

**2.3 MB, Android 5.0 and up.** No ads, no analytics, no account, no cloud. The
only outside request is the update check against GitHub.

## Screenshots

| Home | File browser | Menu |
| --- | --- | --- |
| <img src="screenshots/1-home.png" width="220" alt="Home screen with storage cards, categories and Send/Receive shortcuts"> | <img src="screenshots/2-files.png" width="220" alt="File browser showing folders in internal storage"> | <img src="screenshots/3-menu.png" width="220" alt="Menu with sort, theme, root manager, Android/data and Android/obb"> |

| Send | Receive | Archive |
| --- | --- | --- |
| <img src="screenshots/4-send.png" width="220" alt="Turbo Share screen scanning for a nearby phone"> | <img src="screenshots/5-receive.png" width="220" alt="Receive screen ready for a transfer"> | <img src="screenshots/6-archive.png" width="220" alt="Zip file actions: view contents, extract here, extract to folder"> |

| Code editor | About | Features |
| --- | --- | --- |
| <img src="screenshots/7-editor.png" width="220" alt="Code editor with XML syntax colouring and find and replace"> | <img src="screenshots/8-about.png" width="220" alt="About dialog with the copyright, licence and contact links"> | <img src="screenshots/9-features.png" width="220" alt="In-app feature list: root, Shizuku, transfer, editor, archives"> |

## Features

### Files and folders

- Browse internal storage, the SD card and the whole file system (root
  entries can be hidden from About).
- List view and grid view, with size, date and type sorting.
- Copy, move, rename, delete, create folder, create file, share to other apps.
- Multi-select with a selection bar, and a clipboard that survives folder
  changes.
- Search inside the current folder.
- Recycle bin for deleted files, so a wrong tap is not the end.
- Bookmarks, recent files, storage overview and category shortcuts
  (App, Audio, Document, Image, Recent, Video).
- Light, dark, or follow the system theme.

### Previews and editors

- Thumbnails for images, larger tiles for pictures and audio.
- Full-screen image viewer with pinch zoom.
- Text viewer for logs, notes and config files.
- Code editor with syntax colouring for Kotlin, Java, Python, C++, HTML, JS,
  JSON, XML, Markdown and shell, plus find and replace.
- APK inspector: package name, version, SDK range, permissions, components,
  dex files and the signing certificate.
- Unknown files open in the app that can handle them.

### Archives

- Zip, 7z and RAR open and extract, to the current folder or a folder you name.
- Look inside an archive before extracting anything.
- Create a zip from a selection or a whole folder.
- Encrypted archives are listed, not decrypted.

### Apps

- Every installed app with its size, version and package name.
- Search by app name or package, user apps only with a tap.
- Sort by name or size.
- Launch, inspect, share the APK, back it up to Downloads, or uninstall.

### Root and Shizuku

- With Shizuku running, `Android/data` and `Android/obb` are browsable and
  writable without root.
- With root, the whole file system, system partitions included.
- Read/write or read-only is detected per mount, and remounting is offered.

### Send and receive

- **Wi-Fi Direct:** two phones find each other and connect directly. No
  router, no mobile data, no internet.
- **Same Wi-Fi or hotspot:** both phones on one network. The receiver shows
  its IP and port; the sender scans the network and lists every phone
  running Cryndal Files. Manual IP entry covers networks that block discovery.
- **Browser:** the sending phone starts a small web server with a QR code. Open the shown
  address on a PC and download the files from the page. Folders are zipped
  on the fly.
- QR scanning with the camera starts a transfer in one scan.
- The receiver accepts an offer before anything is written.
- Files land in `Download/CryndalShare` on the receiving phone.
- Live progress on both phones; a file with the same name is never
  overwritten (it gets a numbered name instead).

### Updates

The app checks GitHub for a newer release in the background on every
launch. When one exists, a dialog offers to download and install it. The
download goes to the app cache and opens the system installer; files and
settings are untouched.

## Build

Built with Gradle (Kotlin DSL), Kotlin, Jetpack Compose, Material 3, and Android Gradle Plugin.

```sh
gradle :app:assembleDebug
```

## Project layout

```
build.gradle.kts                                Root Gradle configuration
settings.gradle.kts                             Gradle project settings
gradle/libs.versions.toml                       Dependency version catalog
app/build.gradle.kts                            App module configuration
app/src/main/AndroidManifest.xml                App manifest, permissions, FileProvider
app/src/main/java/com/cryndal/files/
  MainActivity.kt                               Edge-to-edge host and Navigation Compose graph
  viewmodel/
    MainViewModel.kt                            Home dashboard, file browser, clipboard, updates
    SendViewModel.kt                            Wi-Fi Direct, LAN, and Browser transfer state
    ReceiveViewModel.kt                         Receive server and Wi-Fi Direct group management
  data/
    FileUtils.kt, ArchiveHelper.kt, RootHelper.kt, ImageThumbnailCache.kt,
    MediaCategoryScanner.kt, PrivilegedFs.kt, UpdateChecker.kt, Dbg.kt
  share/
    PeerDiscovery.kt, WifiDirectController.kt, ShareNetwork.kt,
    TransferServer.kt, TransferClient.kt, WebShareServer.kt,
    ShareQrParser.kt, QrCode.kt, ShareIntakeHelper.kt, InstalledAppsHelper.kt
  shizuku/
    ShizukuManager.kt, ShizukuFileService.kt    Scoped-storage access through Shizuku
  ui/
    theme/Theme.kt                              Light/dark Cryndal palettes & Material 3 theme
    navigation/NavRoutes.kt                     Type-safe Navigation Compose routes
    components/CommonComponents.kt              Shared top bar, pills, pulse radar, thumbnails
    screens/
      HomeAndBrowserScreen.kt                   Home dashboard, file browser, drawer, dialogs
      HomeDashboard.kt, FileBrowserContent.kt, HomeDialogs.kt
      SendScreen.kt, ReceiveScreen.kt, PickFilesScreen.kt, ViewerScreens.kt
      AppsManagerSheet.kt, ApkViewerScreen.kt, CodeEditorScreen.kt, QrScannerDialog.kt
app/src/main/assets/LICENSE                     MPL-2.0 text, shipped inside the APK
app/src/main/res/                               Compose/Android vector icons, strings, adaptive icon
screenshots/                                    README images
```

## Privacy

Cryndal Files does not collect anything. There is no analytics, no crash
reporter, no advertising ID and no account. The only network calls are the
update check to GitHub and the local file transfer servers you start
yourself, which listen on your own network.

## License

Mozilla Public License 2.0. See [LICENSE](LICENSE).

```
Copyright (c) 2026 Cryndal Software

This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.
```

"Cryndal" and the Cryndal logo are trademarks of Cryndal Software. The
license covers the code, not the name or the icon.
