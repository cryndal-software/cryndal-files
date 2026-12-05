<p align="center">
  <img src="screenshots/icon.png" width="112" alt="Cryndal Files icon">
</p>

<h1 align="center">Cryndal Files</h1>

<p align="center">A fast, simple file manager for Android with offline file transfer built in.</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MPL--2.0-00897B" alt="License: MPL-2.0"></a>
  <img src="https://img.shields.io/badge/Android-5.0%2B-3DDC84" alt="Android 5.0+">
  <img src="https://img.shields.io/badge/APK-under%201%20MB-5C6BC0" alt="APK under 1 MB">
  <img src="https://img.shields.io/badge/status-beta-F57C00" alt="Beta">
</p>

> **Beta.** 1.1 is the first public build. Browsing, copying, archives,
> previews and the interface are in daily use; file transfer and the update
> check are still being tested on different phones and can fail. Details on
> the [release page](https://github.com/cryndal-software/cryndal-files/releases).

Cryndal Files does the everyday things: browse storage, move files around,
unzip an archive, find something you saved last week. It also copies files
between two phones with no router, no internet and no account: Wi-Fi Direct,
the same Wi-Fi network, or a plain link you open in a PC browser.

No ads, no analytics, no cloud. The APK is a few hundred kilobytes because
there is no framework underneath it, just Android itself.

## Screenshots

| Home | Bookmarks | Send |
| --- | --- | --- |
| <img src="screenshots/1-home.png" width="220" alt="Home screen with storage, categories and shortcuts"> | <img src="screenshots/2-bookmarks.png" width="220" alt="Bookmarks drawer"> | <img src="screenshots/3-send.png" width="220" alt="Send screen with Wi-Fi Direct, Wi-Fi and Browser"> |

| Receive | About |
| --- | --- |
| <img src="screenshots/4-receive.png" width="220" alt="Receive screen showing this phone's name and addresses"> | <img src="screenshots/5-about.png" width="220" alt="About dialog"> |

## Features

### Files

- Browse internal storage, the SD card and the whole file system (root
  entries can be hidden from About).
- List view and grid view, with size, date and type sorting.
- Copy, move, rename, delete, create folder, share to other apps.
- Multi-select with a selection bar, and a clipboard that survives folder
  changes.
- Search inside the current folder.
- Zip and unzip; a whole folder can be zipped from the selection bar and
  sent as one file.
- Previews: thumbnails for images, larger tiles for pictures and audio,
  full-screen zoomable image viewer, text viewer and a zip browser.
- Recycle bin for deleted files, so a wrong tap is not the end.
- Bookmarks, recent files, storage overview and category shortcuts
  (App, Audio, Document, Image, Recent, Video).
- Light, dark, or follow the system theme.

### Send and receive

- **Wi-Fi Direct:** two phones find each other and connect directly. No
  router, no mobile data, no internet.
- **Same Wi-Fi or hotspot:** both phones on one network. The receiver shows
  its IP and port; the sender scans the network and lists every phone
  running Cryndal Files.
- **Browser:** the sending phone starts a small web server. Open the shown
  address on a PC and download the files from the page. Folders are zipped
  on the fly.
- Files land in `Download/CryndalShare` on the receiving phone.
- Live progress on both phones; a file with the same name is never
  overwritten (it gets a numbered name instead).

### Updates

The app checks GitHub for a newer release in the background on every
launch. When one exists, a dialog offers to download and install it. The
download goes to the app cache and opens the system installer; files and
settings are untouched. The check uses the `releases/latest` redirect and
the releases feed instead of the rate-limited `api.github.com`.

## Install

1. Download the latest APK from
   [Releases](https://github.com/cryndal-software/cryndal-files/releases).
2. Open it on the phone and allow installing from this source when Android
   asks.
3. Open Cryndal Files and grant "All files access" so it can manage storage.

Android 5.0 (API 21) and newer. Android 11 and newer needs the All files
access permission for full storage access; the app explains and opens the
right Settings page.

## Build

There is no Gradle and no Android Studio project. `build.sh` calls the
Android SDK build tools directly, which keeps the build fast and readable.

Requirements: JDK 17 or newer, Android SDK build-tools (`aapt`), `android.jar`
(API 34), `r8` or `d8`, `zipalign`, `apksigner`.

```sh
# put android.jar and r8.jar in sdk/
./build.sh
```

`build.sh` reads `testno.txt`, increments it, and writes
`CryndalFiles-<version>-test-<n>.apk` with versionCode `110 + n`. For a
release build, set `VERSION_NAME`/`BASE_CODE` in the script and sign with
your own key.

Signing is done with `apksigner` and a keystore passed through
`CRYNDAL_SIGNING_DIR` (default `$HOME/Keystores/cryndal`). Keys are never
committed.

## Project layout

```
AndroidManifest.xml        app manifest, permissions, activities and provider
build.sh                   aapt + javac + d8 + zipalign + apksigner
src/com/cryndal/files/
  MainActivity.java        home, file browser, drawer, selection, About, updates
  FileAdapter.java         list and grid adapter
  ImageLoader.java         thumbnail loading and cache
  ArchiveHelper.java       zip and unzip
  ShareActivity.java       send UI (Wi-Fi Direct / Wi-Fi / browser)
  ShareServer.java         HTTP server for browser downloads
  ReceiveActivity.java     receive UI
  ReceiveServer.java       HTTP + UDP receiver and discovery responder
  WifiDirect.java          Wi-Fi Direct peers and group owner handling
  Discover.java            subnet scan for phones running the app
  Net.java                 local IP addresses and interface helpers
  UpdateChecker.java       GitHub release check without api.github.com
  QrCode.java              QR rendering for the browser address
  FileProviderLite.java    minimal content provider for sharing URIs
  ...
res/                       layouts, drawables, themes, adaptive icon
screenshots/               README images
```

## Privacy

Cryndal Files does not collect anything. There is no analytics, no crash
reporter, no advertising ID and no account. The only network calls are the
update check to GitHub and the local file transfer servers you start
yourself, which listen on your own network.

## License

Mozilla Public License 2.0. See [LICENSE](LICENSE).

Every source file carries the MPL header:

```
Copyright (c) 2026 Cryndal Software

This Source Code Form is subject to the terms of the Mozilla Public
License, v. 2.0. If a copy of the MPL was not distributed with this
file, You can obtain one at https://mozilla.org/MPL/2.0/.
```

"Cryndal" and the Cryndal logo are trademarks of Cryndal Software. The
license covers the code, not the name or the icon.

## Links

- Website: https://cryndal.pages.dev/files
- Releases: https://github.com/cryndal-software/cryndal-files/releases
- Issues: https://github.com/cryndal-software/cryndal-files/issues
- Contact: contact.cryndal@gmail.com
