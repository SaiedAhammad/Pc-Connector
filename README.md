# PC Connector

Free, open-source Android and Windows 10 toolkit for wireless control, secure pairing, file transfer, Bubble Drop, and more — built with **Kotlin + Jetpack Compose** (Android) and **C# .NET 8 WPF** (Windows 10 x64).

## Repository Layout

- `/assets/logo.svg` — Flat vector logo (converted to Android PNG icons and Windows `.ico` automatically in GitHub Actions)
- `/docs/protocol.md` — Shared binary/JSON network protocol followed identically by Android and Windows
- `/android` — Kotlin + Jetpack Compose Android app (APK)
- `/windows` — C# .NET 8 WPF self-contained x64 app + Inno Setup installer (`.exe`)
- `/.github/workflows/build.yml` — Automated CI build and GitHub Release publisher

## Build Status (Serial Order)

1. **Done:** Repo structure, shared protocol, SVG logo, English & Bangla UI, GitHub Actions producing APK + `.exe`
2. **Done:** Connection over same Wi-Fi, phone hotspot, or USB tethering; UDP auto-discovery & manual IP; phone taps Connect → laptop shows Accept/Reject dialog
3. **Done:** Security: pairing by 6-digit code, QR payload, or password; TLS with SHA-256 certificate pinning; strict server gate blocking commands before pairing & Accept
4. **Done:** Wireless mouse, keyboard (including Bangla Unicode), touchpad with multi-touch gestures, left-handed mode
5. **Done:** Two-way file transfer (all file types), drag-and-drop onto Windows app, send notes
6. **Done:** Bubble Drop inside the Android file screen (hold & drag to edge → smooth animated preview on Windows 10 → release sends, pull back cancels) + Android Share sheet receiver
7. **Next:** Gyro mouse, Bangla & voice typing, shortcuts, clipboard sync, custom remote layouts (Items 7–15)

## Required GitHub Secrets for Fixed Android Signing Key

Add these under **GitHub Repo → Settings → Secrets and variables → Actions**:

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

If secrets are not set yet, the workflow warns and outputs a debug-signed APK so you can still test immediately.

## Free Windows 10 Requirements (Zero Paid Tools)

- **Windows 10 64-bit** (1903 or newer). No Windows 11-only APIs (`MFCreateVirtualCamera` is never used).
- **Upcoming optional free drivers** (for Items 11, 13–15):
  - OBS Virtual Camera / `softcam` (DirectShow webcam on Windows 10)
  - `VirtualDrivers/Virtual-Audio-Driver`
  - `VirtualDrivers/Virtual-Display-Driver`
  - `ViGEmBus` (Windows 10 signed game controller bus)
