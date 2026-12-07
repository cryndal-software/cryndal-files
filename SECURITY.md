<!--
  Copyright (c) 2026 Cryndal Software

  This Source Code Form is subject to the terms of the Mozilla Public
  License, v. 2.0. If a copy of the MPL was not distributed with this
  file, You can obtain one at https://mozilla.org/MPL/2.0/.
-->
# Security Policy

## Security Architecture Overview

Cryndal Files handles local storage, privileged Root/Shizuku filesystem access, archive extraction, and peer-to-peer Wi-Fi transfers. Key safeguards built into v2.0 include:

- **Zip-Slip Protection:** Archive extraction (`ZIP`, `7Z`, `RAR`, `TAR`, compressed tarballs) canonicalizes target paths and rejects directory traversal attempts (`../`).
- **Transfer Path Sanitization & Verification:** Incoming TurboShare v3 (`CSH3`) streams sanitize filenames, never overwrite existing files silently, and verify payload integrity with per-file **CRC32** checksums.
- **Zero Cloud & Zero Telemetry:** No user files, device identifiers, or usage metrics are ever transmitted to external servers. Local share listeners bind only on local interfaces (`49876`, `49877`, `8098`).
- **Scoped Storage & Privileged Boundaries:** Privileged I/O runs strictly via user-granted Root (`su`) or user-authorized Shizuku IPC (`IShizukuFileService`).

## Supported Versions

| Version | Supported |
| --- | --- |
| **2.0.x** | ✅ Active Security Updates |
| < 2.0 | ❌ Upgrade to 2.0+ |

## Reporting a Vulnerability

If you discover a security issue (such as path traversal, privilege escalation, or local network transfer vulnerabilities), **please report it privately before disclosing publicly**:

- **Primary Security Contact:** [contact.cryndal@gmail.com](mailto:contact.cryndal@gmail.com)
- **Bug Report Inbox:** [report.cryndal@gmail.com](mailto:report.cryndal@gmail.com)

Please include:
1. Affected Cryndal Files version and Android API level.
2. Clear reproduction steps or proof of concept.
3. Potential impact and suggested remediation (if any).

We aim to acknowledge reports within **48 hours** and ship fixes promptly via GitHub Releases.
