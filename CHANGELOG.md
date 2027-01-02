# Changelog

## 3.0.2 (2027-01-03)

Cryndal Files 3.0.2 fixes archive and file-operation bugs, tightens file
sharing security and speeds up heavy IO.

### Archives and file operations

- **Archive progress and cancel.** ZIP, 7Z, RAR, TAR and compressed single-file extraction and creation report real progress, file counts and byte percentage, and stop when cancelled.
- **Faster extraction.** Single-pass TAR/GZ/BZ2/XZ extraction, 128 KB IO buffers and directory entries skipped from archive listings.
- **No recursive copy.** Copying a folder into itself now stops with a clear error instead of recursing until storage fills.
- **Safer cache and sharing.** FileProvider blocks app-private data except cache, external-intent cache files older than 48 hours are cleaned up, and zip-slip checks are enforced on every extraction path.

### Performance and stability

- Bigger and fewer read/write buffers across copy, archive and editor IO.
- Root and Shizuku path handling fixes, plus small fixes in the image viewer, code editor, QR scanner and send flow.


## 3.0.1 (2027-01-01)

Cryndal Files 3.0.1 improves file thumbnails, background task notifications
and the update checker.

### Thumbnails

- **Video thumbnails.** Video files now show a frame thumbnail with a play badge in grid and list views.
- **APK icons.** APK files show the app icon straight from the package.
- **App folder badges.** Folders under `Android/data`, `Android/obb` and `Android/media` show the matching app icon as a badge.
- **Faster, steadier cache.** Image, video and APK thumbnails share a bounded in-memory cache with a concurrency limit and failed-decode memo, so large folders scroll without stalls.

### Notifications and updates

- **Quiet while in the app.** File copy, move, extract and compress tasks stay silent in the notification bar while the app is open; the foreground notification returns when the app goes to the background or you tap Background.
- **Background wake lock.** Long file operations hold a one-hour wake lock.
- **Update dialog changelog.** The update checker reads the GitHub release notes and shows what changed before you install.


## 3.0.0 (2026-12-31)

Cryndal Files 3.0.0 adds a built-in video and audio player, a full APK and
split APK installer, a paged hex editor and faster navigation.

### Cryndal Player

- **Built-in video player.** Media3 / ExoPlayer playback with NextLib FFmpeg
  software decoding for 10-bit video and 5.1 audio.
- **Decoder choice.** Pick Auto (hardware first, automatic software fallback),
  Hardware or Software (FFmpeg), and see the active decoder in Media Info.
- **Tracks and subtitles.** Switch audio tracks, adjust per-track volume, load
  embedded or external subtitles (`.srt`, `.ass`, `.ssa`, `.vtt`) and change
  subtitle text size.
- **Playback controls.** Speed, aspect ratio presets, repeat Off / One / All,
  A-B loop, sleep timer, screen lock, gesture seek and brightness / volume,
  Picture-in-Picture, background audio playback and Save Frame to
  `Pictures/CryndalPlayer`.
- **Audio player.** Queue and Up Next list, equalizer and bass boost, speed,
  sleep timer, share, decoder info and a mini player bar while browsing.
- **Image viewer.** Gallery swiping, zoom, slideshow, rotate and flip, colour
  filters, save copy, set as wallpaper and an EXIF details sheet.

### APK and split installer

- **Install directly in the app.** Supports `.apk`, `.apks`, `.xapk` and
  `.apkm` bundles, picks the right split set, copies OBB expansion data to
  `Android/obb`, and installs through Root, Shizuku or the system installer.
- **Clear progress and errors.** Shows preparing, install and permission
  steps with Retry, Open and Settings actions, plus readable messages for
  signature mismatch, wrong CPU architecture, blocked downgrade and storage
  errors.
- **Open with Cryndal Installer.** Tapping an APK or split bundle from another
  app or file manager opens the built-in installer.

### APK tools and code editor

- **APK & Splits tab.** Scans phone storage for `.apk`, `.apks`, `.xapk` and
  `.apkm` files, with search, single / split filters, sort by name, size or
  date, install, inspect, browse contents, share and delete.
- **APK inspector.** Package and version info, installed status, min / target
  SDK, ABIs, DEX count, zip entries, signing certificate subject and SHA-256,
  permissions and activities, services, receivers and providers.
- **Hex editor and AXML decoder.** Paged hex and ASCII editing for large
  binaries with fast byte patching, plus decoding of Android binary XML
  manifests into editable XML.
- **Edit inside archives.** Edit text and code files or patch bytes inside
  zip and APK archives and save the archive back; re-sign the APK before
  installing.
- **Open with Cryndal Code Editor / Text Editor.** External open and edit
  intents for source files, config files and plain text now land in the
  editor.

### Interface and performance

- New navigation transitions and animations across Home, browser and
  dashboard screens.
- Media category snapshot caching, installed app list caching and faster file
  thumbnail rendering.
- Refreshed theme, custom fonts (Plus Jakarta Sans, Space Grotesk, JetBrains
  Mono) and a new app icon.
- Release build ships three ABIs (`armeabi-v7a`, `arm64-v8a`, `x86_64`) and
  English resources only to keep the APK small.

### Install

Android 5.0 (API 21) or newer. Open the APK, allow installing from this
source, then grant "All files access" when the app asks. It is signed with the
same Cryndal release key as 2.0, so it installs straight over the old build
and keeps files and settings.
