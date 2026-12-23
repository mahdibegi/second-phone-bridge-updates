# Android companion — delivery notes (version 1.3)

The Android app in this folder is the phone in your bag: it pairs with the iPhone (native app over
Bluetooth, or the installable PWA over Wi-Fi), keeps the link encrypted end to end, and performs the
phone-side work the iPhone cannot — reading contacts, call history and SMS, sending messages and
placing calls on a chosen SIM, relaying call audio, and receiving shared files.

It is a plain `Activity` + `Service` app in Kotlin. No Compose, no Hilt, no Room database: the app
stores a KeyStore-wrapped identity and local status/trust state. Wi-Fi pairing uses the PWA's same-origin
HTTPS signaling API and an expiring Redis room; only signed WebRTC offer/answer data passes through it.
The authenticated WebRTC data channel stays direct and encrypted, and Bluetooth phone-data traffic
remains direct between devices.

## Install

Requirements: Android 10 (API 29) or newer.

**Side-load the release APK** (recommended; it is signed for upgrades):

```bash
adb install -r app-release.apk
```

or copy the APK to the phone and open it, allowing installs from that source when Android asks.

**Debug build** (`app-debug.apk`) installs the same package name, so uninstall the release build
first or install the debug one on a separate device.

**Google Play**: `app-release.aab` is the bundle to upload. The native Bluetooth workflow needs no
backend. The PWA's Wi-Fi pairing requires the configured HTTPS signaling service, but no user account
or Play-specific backend.

## First run

1. Open the app. The Home screen shows two cards: **Secure Wi‑Fi** (the PWA flow) and
   **Legacy Bluetooth connection** (the native iPhone app).
2. Grant the permissions the flow you want needs — the app explains each one in its own dialog
   before the system prompt appears.
3. Wi‑Fi: tap the round QR button at the bottom right, then follow the one-scan flow in
   [README.md](README.md#pair-with-the-iphone-pwa-over-wi-fi). The deployment's Redis-backed HTTPS signaling service must be configured first.
4. Bluetooth: tap **Show Bluetooth pairing QR** and scan it with the native iPhone app.
5. SMS sync and replying additionally need this app set as the default SMS app; Settings offers
   the system role prompt for that.

## What is implemented

**Pairing and link**

- Native-iPhone Bluetooth LE pairing: the app advertises a GATT service, shows a QR encoding its
  pairing ID and P‑256 public key, and derives an AES‑GCM session key with ECDH + HKDF‑SHA256 once
  the iPhone sends `hello`. Every packet after that is a length-framed, sealed JSON envelope.
- PWA Wi‑Fi pairing: Android displays one signed, short-lived QR; the iPhone scans it once and
  approves the Android name and key fingerprint. Signed SDP offer/answer signaling then travels
  automatically through the same-origin HTTPS service backed by a Redis room with a 150-second TTL.
  The DataChannel is direct, host-candidate WebRTC with no STUN, TURN or payload relay; the peers
  mutually authenticate with HMAC before Android reports the link as authenticated.
- Trust on first use is approved on the iPhone after checking Android's key fingerprint; a trusted
  iPhone identity may reconnect without repeating that approval.
- Revocation on both sides: **Forget iPhone** on Android, `pair.revoke` from the iPhone, plus a
  persisted revocation list that refuses a revoked identity even with a fresh QR.
- Manual disconnect, cancel of an in-flight pairing, QR expiry (120 seconds), ICE-gathering and
  authentication timeouts, 10-second heartbeat with a 30-second dead-link cutoff, and an 8-second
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
| `POST_NOTIFICATIONS` | The ongoing link notification | First run on Android 13+ |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Keeping the link alive in the background | Declared |
| `INTERNET`, `ACCESS_NETWORK_STATE`, `CHANGE_NETWORK_STATE` | HTTPS pairing signaling and the WebRTC data channel | Declared |
| `CAPTURE_AUDIO_OUTPUT` | Two-way call audio; only a system-signed build is granted it | Declared, ignored otherwise |

`MODIFY_PHONE_STATE` is only *checked* as an alternative grant; it is not declared, because ordinary
apps cannot hold it.

## Get the built packages

GitHub Actions builds the app on every change under `android-companion/`:

- Workflow: `https://github.com/mahdibegi/second-phone-bridge/actions/workflows/android-companion.yml`
- Open the newest green run, scroll to **Artifacts**, and download
  `second-phone-bridge-android`. It contains `app-release.apk`, `app-debug.apk` and
  `app-release.aab`.

GitHub requires you to be signed in to download artifacts from a private repository.

Build it yourself instead, with a JDK 17 and the Android SDK 35 installed:

```bash
cd android-companion
./scripts/make-release-keystore.sh      # once; creates keystore/ which is never committed
./gradlew :app:testDebugUnitTest        # the codec tests
./gradlew :app:assembleRelease :app:assembleDebug :app:bundleRelease
```

Outputs land in `app/build/outputs/apk/release/`, `apk/debug/` and `bundle/release/`.

**Updating over an installed build.** Both APKs use the same package name
(`com.secondphonebridge.companion`), so Android replaces the existing installation and keeps its
data — provided the signing key matches. CI restores the same generated key from the Actions cache on
each run; if that cache is ever evicted or rotated, Android will refuse the update with
`INSTALL_FAILED_UPDATE_INCOMPATIBLE`, and the fix is to uninstall the old build once. A build you
sign yourself with your own key has the same rule.

## Automated checks

See [TEST-REPORT.md](TEST-REPORT.md) for what was actually executed, and what could not be.

## Known limitations

These are properties of Android, not unfinished work; the app says so in its own UI instead of
pretending otherwise.

- **Two-way call audio** needs `CAPTURE_AUDIO_OUTPUT`, which only a system-signed build receives.
  A normally installed app gets downlink-only audio, or none, depending on the device. The probe
  reports which one, and the iPhone shows that result.
- **SMS** can only be read or sent while this app holds the default-SMS role. Without the role the
  app syncs no conversations and the reply path explains why.
- **Answering and ending a cellular call** from the iPhone depends on `ANSWER_PHONE_CALLS` plus
  device policy; some builds only allow `MODIFY_PHONE_STATE`, which ordinary apps cannot hold.
- **SIM labels and numbers** are often unavailable to apps; when the platform withholds them the
  sheet shows what it has rather than inventing a name.
- **Wi-Fi pairing is link-only in this version.** The milestone establishes the authenticated,
  encrypted DataChannel. Contacts, SMS, calls and file transfer over that channel are the next
  roadmap items; over Bluetooth they already work. The Home screen and Help state this in the app.
- **No background connection without the foreground service.** Android 12+ may stop the service when
  the user force-stops the app; the link then needs the app opened and the QR flow repeated.
- **Bluetooth LE requires hardware support.** Devices without BLE can still use Wi-Fi pairing; the
  manifest marks BLE as optional rather than hiding the app from them.
- **The app is not F-Droid or Play-policy certified.** Reading SMS and call log requires a
  default-SMS role and a declared core purpose; publishing to Play would need that justification
  reviewed. Nothing here bypasses those rules.

