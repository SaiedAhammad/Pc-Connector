# PC Connector — Shared Network Protocol Specification

- **Protocol Version:** `1` (`0x01`)
- **Magic Header:** `0x50 0x43` (ASCII `"PC"`)
- **Target OS:** Android 8.0+ (API 26+) ↔ Windows 10 (64-bit, 1903+) & Windows 11
- **Transport:** Local LAN only (same Wi-Fi, Android Hotspot, or USB Tethering). No cloud relay, no paid services.

---

## 1. Network Ports

| Purpose | Protocol | Port | Direction | Notes |
| --- | --- | --- | --- | --- |
| Auto-Discovery | UDP Broadcast | `45820` | Phone ↔ PC | Discovers PC name, IPs, TLS port, fingerprint preview |
| Control, Pairing & Files | TCP + TLS 1.3 (1.2 fallback) | `45821` | Phone → PC | Framed packets, cert pinning required after pairing |
| Low-Latency Media/Input | UDP (AES-256-GCM session key) | `45822` | Bidirectional | Future items: audio PCM, webcam frames, rumble |
| Guest QR File Download | HTTP (LAN, token-scoped) | `45823` | Browser → PC | Future item 10: expires after 10 minutes |

### Connection Topologies (Windows 10)
1. **Same Wi-Fi:** Both phone and laptop share a router subnet (e.g. `192.168.0.x` or `192.168.1.x`). UDP broadcast to `255.255.255.255:45820` and subnet broadcast address works automatically.
2. **Phone Hotspot:** Laptop connects to phone's Wi-Fi hotspot (`192.168.43.x` or `192.168.x.x`). Both broadcast and manual IP work.
3. **USB Tethering:** Phone shares USB network adapter (`RNDIS`, typically `192.168.42.x`). Windows `DiscoveryServer` enumerates all non-loopback IPv4 interfaces and sends each IP in its reply. If firewall blocks UDP broadcast, **Manual IP** connects directly to TCP `45821`.

---

## 2. Binary Frame Format (TCP/TLS Port `45821`)

Every message on TCP/TLS uses an **8-byte fixed big-endian header** followed immediately by the payload bytes.

```
Byte 0..1 : Magic          = 0x50, 0x43 ("PC")
Byte 2    : Version        = 0x01
Byte 3    : PacketType     = uint8 (see table below)
Byte 4..7 : PayloadLength  = uint32 big-endian (max 16 MiB per frame)
Byte 8..N : Payload        = UTF-8 JSON object OR structured binary chunk
```

---

## 3. Packet Type Registry

### A. Discovery (UDP `45820`, plain UTF-8 JSON — never carries sensitive data)
| Value | JSON `"type"` | Direction | Description |
| --- | --- | --- | --- |
| — | `DISCOVER_REQUEST` | Phone → Broadcast | `{ "type": "DISCOVER_REQUEST", "clientName": "Pixel", "clientId": "uuid", "version": 1 }` |
| — | `DISCOVER_RESPONSE` | PC → Phone | `{ "type": "DISCOVER_RESPONSE", "pcId": "uuid", "pcName": "My-Laptop", "tlsPort": 45821, "ips": ["192.168.1.10"], "fingerprint": "AA:BB:...", "requiresPassword": true, "version": 1 }` |

### B. Security, Pairing & Handshake (TCP/TLS `45821`)
| Code | Name | Direction | Payload |
| --- | --- | --- | --- |
| `0x01` | `HELLO` | Phone → PC | `{ "deviceId": "uuid", "deviceName": "My Phone", "appVersion": "1.0.0", "language": "bn" }` |
| `0x02` | `HELLO_ACK` | PC → Phone | `{ "pcId": "uuid", "pcName": "My-Laptop", "paired": bool, "requiresPassword": bool, "fingerprint": "AA:BB:..." }` |
| `0x03` | `PAIR_REQUEST` | Phone → PC | `{ "deviceId": "uuid", "deviceName": "My Phone", "pin": "123456", "password": "...", "method": "pin|qr|password" }` |
| `0x04` | `PAIR_RESULT` | PC → Phone | `{ "ok": bool, "reason": "ok|bad_pin|bad_password|rejected|rate_limited", "token": "random-hex-256", "fingerprint": "AA:BB:..." }` |
| `0x05` | `CONNECT_REQUEST` | Phone → PC | `{ "deviceId": "uuid", "deviceName": "My Phone", "token": "random-hex-256" }` |
| `0x06` | `CONNECT_DECISION` | PC → Phone | `{ "accepted": bool, "reason": "accepted|rejected|invalid_token", "sessionId": "uuid", "udpKeyBase64": "..." }` |
| `0x07` | `PING` | Both | `{ "ts": 1735689600000 }` |
| `0x08` | `PONG` | Both | `{ "ts": 1735689600000 }` |
| `0x09` | `DISCONNECT` | Both | `{ "reason": "user" }` |
| `0x0A` | `ERROR` | Both | `{ "code": "unauthorized|bad_packet|io_error", "message": "..." }` |

### C. Input Control (Item 4 & 7 — **requires `AUTHENTICATED`**)
| Code | Name | Direction | Payload |
| --- | --- | --- | --- |
| `0x10` | `MOUSE_MOVE` | Phone → PC | `{ "dx": 4.5, "dy": -2.0, "source": "touchpad|gyro" }` |
| `0x11` | `MOUSE_BUTTON` | Phone → PC | `{ "button": "left|right|middle", "action": "down|up|click|double", "leftHanded": false }` |
| `0x12` | `MOUSE_SCROLL` | Phone → PC | `{ "dx": 0, "dy": -120 }` |
| `0x13` | `KEY_TEXT` | Phone → PC | `{ "text": "হ্যালো Hello" }` (Win32 Unicode `KEYEVENTF_UNICODE`) |
| `0x14` | `KEY_COMBO` | Phone → PC | `{ "keys": ["CTRL", "C"] }` (VK codes mapped on Windows) |
| `0x15` | `KEY_EVENT` | Phone → PC | `{ "key": "ENTER", "action": "down|up|tap" }` |
| `0x16` | `CLIPBOARD_SYNC` | Both | `{ "text": "...", "source": "phone|pc" }` |

### D. File Transfer, Notes & Bubble Drop (Items 5 & 6 — **requires `AUTHENTICATED`**)
| Code | Name | Direction | Payload |
| --- | --- | --- | --- |
| `0x20` | `FILE_OFFER` | Both | `{ "transferId": "uuid", "fileName": "photo.jpg", "size": 123456, "mimeType": "image/jpeg", "sha256": "...", "origin": "manual|bubble_drop|share" }` |
| `0x21` | `FILE_OFFER_ACK` | Both | `{ "transferId": "uuid", "accepted": bool, "resumeOffset": 0 }` |
| `0x22` | `FILE_CHUNK` | Both | **Binary:** `[16-byte transferId ASCII/UUID hex len=36][uint64 offset][raw bytes <= 65536]` |
| `0x23` | `FILE_COMPLETE` | Both | `{ "transferId": "uuid", "sha256": "...", "ok": bool }` |
| `0x24` | `FILE_CANCEL` | Both | `{ "transferId": "uuid" }` |
| `0x25` | `NOTE_SEND` | Both | `{ "noteId": "uuid", "text": "...", "createdAt": 1735689600000 }` |
| `0x26` | `BUBBLE_PREVIEW` | Phone → PC | `{ "bubbleId": "uuid", "fileName": "doc.pdf", "size": 45000, "mimeType": "application/pdf", "edge": "top|right|left", "progress": 0.0..1.0 }` |
| `0x27` | `BUBBLE_COMMIT` | Phone → PC | `{ "bubbleId": "uuid" }` (triggers smooth launch animation, followed immediately by `FILE_OFFER` with `origin: "bubble_drop"`) |
| `0x28` | `BUBBLE_CANCEL` | Phone → PC | `{ "bubbleId": "uuid" }` (hides preview smoothly on PC) |
| `0x29` | `PC_FILES_LIST_REQ` | Phone → PC | `{ "path": "" }` (empty = Desktop/Downloads/Documents root) |
| `0x2A` | `PC_FILES_LIST_RES` | PC → Phone | `{ "path": "...", "entries": [{ "name": "...", "isDir": bool, "size": 0, "modified": 0 }] }` |
| `0x2B` | `PC_FILE_PULL_REQ` | Phone → PC | `{ "path": "..." }` (PC initiates `FILE_OFFER` back to phone) |

### E. Reserved Packet Types for Items 8–15 (All require `AUTHENTICATED`)
| Code Range | Module |
| --- | --- |
| `0x30` | `MEDIA_ACTION` | Phone → PC | `{ "action": "play_pause|next|prev|stop|mute|seek_back|seek_forward|fullscreen|space" }` |
| `0x31` | `VOLUME_DELTA` | Phone → PC | `{ "delta": 1 | -1 }` (supports phone hardware volume buttons) |
| `0x33` | `SLIDE_ACTION` | Phone → PC | `{ "action": "next|prev|start|end|blank" }` |
| `0x34`–`0x35` | `APP_LIST_REQ/RES` | Both | Enumerate launchable apps (YouTube, Netflix, VLC, Spotify, etc.) |
| `0x36` | `APP_LAUNCH` | Phone → PC | `{ "target": "youtube|netflix|vlc|spotify|chrome|edge|notepad|explorer|calc|browser" }` |
| `0x37` | `APP_SWITCH` | Phone → PC | `{ "action": "alt_tab|task_view|show_desktop|close_window|prev_tab|next_tab|new_tab|close_tab|back|forward|refresh" }` |
| `0x40` | `POWER_ACTION` | Phone → PC | `{ "action": "shutdown|sleep|restart|logoff", "confirmed": true }` |
| `0x48`–`0x4A` | `GUEST_LINK_CREATE/INFO/REVOKE` | Both | Zero-admin TCP HTTP server on port `45823`, 10-minute random 128-bit token expiry |
| `0x50`–`0x55` | Item 11: WASAPI Loopback Audio (`AUDIO_START`, `AUDIO_STOP`, `AUDIO_FORMAT`, `AUDIO_OUTPUT_MODE`: `phone|bluetooth|pc`) |
| `0x60`–`0x67` | Item 12: Remote Desktop, PC Webcam view, CPU/RAM/GPU stats |
| `0x70`–`0x79` | Item 13: Phone-as-Webcam + Mic (controls: focus, exposure, WB, zoom, brightness, saturation, rotate/flip/mirror, overlay text/image/video; output on Windows 10 via OBS Virtual Camera / DirectShow `softcam`) |
| `0x80`–`0x85` | Item 14: Game Controller (ViGEmBus Xbox 360/DS4 state, gyro/accel, rumble feedback) |
| `0x90`–`0x95` | Item 15: Virtual Displays (VirtualDrivers Virtual-Display-Driver, up to 4 displays) & Graphics Tablet pen input |

---

## 4. Security State Machine (Mandatory Enforcement)

Every TCP/TLS socket on the Windows server starts in `UNAUTHENTICATED`:

1. **TLS Handshake:** Server presents its locally generated self-signed X.509 RSA-2048/ECDSA certificate (`TlsCertificateManager`).
2. **Certificate Pinning:** On first pairing, the user compares or scans the SHA-256 fingerprint (6-digit pairing code or QR code). The Android client saves the fingerprint in `SharedPreferences` (or encrypted storage) and **strictly rejects** any future connection to that PC whose certificate SHA-256 fingerprint does not match.
3. **Pairing Gate:**
   - Only `HELLO`, `PAIR_REQUEST`, `CONNECT_REQUEST`, `PING`, `DISCONNECT` are allowed before authentication.
   - Any other packet type (`0x10`–`0x9F`) received before `AUTHENTICATED` **immediately returns `ERROR(unauthorized)`** and is dropped.
   - Failed pairing attempts are rate-limited (max 5 wrong attempts → 30-second cooldown).
   - Passwords are stored salted with PBKDF2-SHA256 on Windows; never stored in plaintext.
4. **Accept Gate (Even for paired devices):**
   - After `CONNECT_REQUEST` verifies the device token, Windows shows an **Accept / Reject dialog** with the phone's name and IP address.
   - The session enters `AUTHENTICATED` **only after the user clicks Accept on the laptop**.

---

## 5. Free Third-Party Drivers & Windows 10 Notes

| Feature | Windows 10 Solution (100% Free) | Licence | Note |
| --- | --- | --- | --- |
| Phone as Webcam (Item 13) | DirectShow virtual camera (`softcam` or OBS Virtual Camera) | MIT / GPL-2.0 | `MFCreateVirtualCamera` is Windows 11-only, so we do NOT use it |
| Virtual Audio (Item 11/13) | `VirtualDrivers/Virtual-Audio-Driver` | MIT (verify release before bundling) | Installed separately or linked in installer; never custom kernel driver |
| Game Controller (Item 14) | `ViGEmBus` (Windows 10 signed driver) | BSD-3-Clause | Note: upstream archived but signed release still works on Win10 x64 |
| Virtual Displays (Item 15) | `VirtualDrivers/Virtual-Display-Driver` (IddSampleDriver fork) | MIT | Supports Windows 10 1903+ (x64), up to 4 displays |

Never bundle unsigned kernel drivers or paid signing certificates.
