<!--
  Copyright (c) 2026 Cryndal Software

  This Source Code Form is subject to the terms of the Mozilla Public
  License, v. 2.0. If a copy of the MPL was not distributed with this
  file, You can obtain one at https://mozilla.org/MPL/2.0/.
-->
# Contributing to Cryndal Files

Thank you for helping improve **Cryndal Files**! We welcome bug reports, documentation improvements, translations, and pull requests.

## Ways to Contribute

- **Report Bugs:** Open an issue using the [Bug Report template](.github/ISSUE_TEMPLATE/bug_report.yml) or email `report.cryndal@gmail.com`.
- **Suggest Features:** Open an issue using the [Feature Request template](.github/ISSUE_TEMPLATE/feature_request.yml).
- **Submit Pull Requests:** Fork the repository, build from a clean feature branch, and open a PR against `main`.

## Development Setup

1. **Prerequisites:**
   - **JDK 21**
   - **Android SDK** with Platform 36 (`compileSdk = 36`, `build-tools;36.0.0`)
   - **Node.js 20+** (optional, for verifying MPL-2.0 headers with `tools/add-headers.mjs`)

2. **Build & Run Tests Locally:**
   ```sh
   ./gradlew :app:testDebugUnitTest
   ./gradlew :app:assembleDebug
   ```

## Code & Contribution Guidelines

- **Keep It Lightweight & Private:** Avoid heavy dependencies, analytics SDKs, ad libraries, or unnecessary runtime permissions. Cryndal Files targets Android 5.0+ (`minSdk = 21`) with a minimal APK footprint (~2.3 MB release).
- **Language & UI:** Write all new Android code in **Kotlin** using **Jetpack Compose** and **Material 3** tokens from `ui/theme/Theme.kt`.
- **Architecture:** Follow the existing MVVM + `StateFlow` structure (`viewmodel/`, `data/`, `share/`, `shizuku/`, `service/`, `ui/`).
- **Security & Robustness:**
  - Validate archive extraction paths against Zip-Slip (`ArchiveHelper`).
  - Sanitize incoming file names in transfer receivers (`TransferServer`).
  - Handle Android runtime permissions and Scoped Storage edge cases gracefully across API 21–36.
- **MPL-2.0 License Headers:** Every new `.kt`, `.xml`, `.kts`, `.yml`, `.yaml`, `.pro`, `.toml`, or `.properties` file must include the Cryndal Software MPL-2.0 header at the top. You can run:
  ```sh
  node tools/add-headers.mjs
  ```

## Pull Request Checklist

- [ ] Code compiles cleanly (`./gradlew :app:assembleDebug`)
- [ ] Unit & Robolectric tests pass (`./gradlew :app:testDebugUnitTest`)
- [ ] Tested on real hardware or emulator across relevant Android API levels
- [ ] MPL-2.0 headers are present on all new/modified files
- [ ] Changes keep the app ad-free, tracker-free, and focused on user privacy
