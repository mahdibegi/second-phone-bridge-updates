# Android companion — delivery notes (version 1.3)

The Android app in this folder is the phone in your bag: it pairs with the iPhone (native app over
Bluetooth, or the installable PWA over Wi-Fi), keeps the link encrypted end to end, and performs the
phone-side work the iPhone cannot — reading contacts, call history and SMS, sending messages and
placing calls on a chosen SIM, relaying call audio, and receiving shared files.

It is a plain `Activity` + `Service` app in Kotlin. No Compose, no Hilt, no Room database: the app
stores two things — a KeyStore-wrapped identity and the last status text — so a database, an HTTP
client and a dependency-injection graph would be structure without a purpose. Everything the app
does is either local Android APIs or the live encrypted peer link.

## Install

Requirements: Android 10 (API 29) or newer.

**Side-load the release APK** (recommended; it is signed for upgrades):

```bash
adb install -r app-release.apk
```

or copy the APK to the phone and open it, allowing installs from that source when Android asks.

**Debug build** (`app-debug.apk`) installs the same package name, so uninstall the release build
first or install the debug one on a separate device.

**Google Play**: `app-release.aab` is the bundle to upload. Nothing in the app needs a server,
an account or an interstitial, so it does not require a Play-specific backend.

## First run

1. Open the app. The Home screen shows two cards: **Secure Wi‑Fi** (the PWA flow) and
   **Legacy Bluetooth connection** (the native iPhone app).
2. Grant the permissions the flow you want needs — the app explains each one in its own dialog
   before the system prompt appears.
3. Wi‑Fi: tap the round QR button at the bottom right, then follow the four steps in
   [README.md](README.md#pair-with-the-iphone-pwa-over-wi-fi).
4. Bluetooth: tap **Show Bluetooth pairing QR** and scan it with the native iPhone app.
5. SMS sync and replying additionally need this app set as the default SMS app; Settings offers
   the system role prompt for that.

## What is implemented

**Pairing and link**

- Native-iPhone Bluetooth LE pairing: the app advertises a GATT service, shows a QR encoding its
  pairing ID and P‑256 public key, and derives an AES‑GCM session key with ECDH + HKDF‑SHA256 once
  the iPhone sends `hello`. Every packet after that is a length-framed, sealed JSON envelope.
- PWA Wi‑Fi pairing: one-time QR from Android → signed offer QR from the iPhone (scanned with
  Android's camera) → signed answer QR from Android → mutual HMAC proof over the DataChannel before
  the app reports "authenticated". Signaling is QR-only: no STUN, TURN, local HTTP endpoint or
  self-signed certificate is involved, and ICE is restricted to host candidates.
- Trust on first use with an explicit approval dialog showing the iPhone's key fingerprint;
  reconnects by a trusted key need no second approval.
- Revocation on both sides: **Forget iPhone** on Android, `pair.revoke` from the iPhone, plus a
  persisted revocation list that refuses a revoked identity even with a fresh QR.
- Manual disconnect, cancel of an in-flight pairing, pairing-QR expiry (5 minutes), ICE-gathering
  and authentication timeouts, 10-second heartbeat with a 30-second dead-link cutoff, and an 8-second
  grace period before an ICE `DISCONNECTED` is reported as a drop.

**Data and phone actions (Bluetooth path)**

- Contacts, SMS conversations and call history sync on request, with contact photos sent as separate
  packets; SIM list where the platform exposes it.
- SMS sending on a chosen SIM with the carrier result reported back (`sms.sent` or `error`).
- Call placement on a chosen SIM through `TelecomManager`, incoming-call and call-state events to the
  iPhone, and answer/hang-up requests from the iPhone where Android permits it.
- Call audio relay: capability probe, 8 kHz mono G.711 µ-law frames downlink, iPhone-microphone
  uplink playback when the build is allowed it, and a one-tap audio-quality report from the iPhone.
- File receiving: chunked, acknowledged, with a 12 MB cap per transfer, saved into the app's private
  `Received` folder and listed in Home and Settings.

**App behaviour**

- English and Persian UI, full RTL mirroring, light and dark themes following the system setting.
- Foreground service with an ongoing notification, `START_STICKY`, and a connected-device service
  type so the link survives the app being backgrounded.
- Permission handling with an explanation dialog before each request, a denied state that says what
  is missing instead of failing silently, and a Settings screen that deep-links to the app's system
  permission page.
- The identity key is encrypted with an AES‑256 key held in the Android KeyStore and is never stored
  in the clear; `allowBackup` is off so it cannot leave the device through a backup.

## Permissions and why each one exists

| Permission | Used for | When asked |
| --- | --- | --- |
| `BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`, `BLUETOOTH_ADVERTISE` (API 31+) or legacy `BLUETOOTH`/`BLUETOOTH_ADMIN` | Advertising the GATT service and talking to the iPhone | Base setup |
| `READ_CONTACTS`, `READ_CALL_LOG`, `READ_PHONE_STATE` | The sync the iPhone requests | Base setup |
| `READ_SMS`, `SEND_SMS`, `RECEIVE_SMS`, `RECEIVE_MMS`, `RECEIVE_WAP_PUSH` + default-SMS role | Reading conversations and sending replies | Settings → Text message sending |
| `CALL_PHONE`, `ANSWER_PHONE_CALLS`, `RECORD_AUDIO` | Placing, answering and ending calls; audio probe | Settings → Call controls (optional) |
| `CAMERA` | Scanning the iPhone's Wi‑Fi offer QR | When scanning |
| `POST_NOTIFICATIONS` | The ongoing link notification | First run on Android 13+ |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Keeping the link alive in the background | Declared |
| `INTERNET`, `ACCESS_NETWORK_STATE`, `CHANGE_NETWORK_STATE` | The WebRTC data channel | Declared |
| `CAPTURE_AUDIO_OUTPUT` | Two-way call audio; only a system-signed build is granted it | Declared, ignored otherwise |

`MODIFY_PHONE_STATE` is only *checked* as an alternative grant; it is not declared, because ordinary
apps cannot hold it.

## Automated checks

See [TEST-REPORT.md](TEST-REPORT.md) for what was actually executed, and what could not be.
