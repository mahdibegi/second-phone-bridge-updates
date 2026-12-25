# PhoneBridge shared wire protocol

This document is the single source of truth for what the Android companion, the iPhone native app
and the iPhone PWA put on the wire. Both transports (legacy Bluetooth LE and the direct Wi-Fi
WebRTC data channel) share the same application event vocabulary; the pairing, key agreement and
framing differ and are documented per transport. Everything here is implemented in
`android/` (Kotlin), `ios/Second Phone Bridge/` (Swift) and `wifi-transport.js` / `wifi-copy.js`
(PWA); the static checks in `tests/pwa-smoke.test.js` pin the important constants.

All strings are UTF-8. All base64 is unpadded URL-safe (`A–Z a–z 0–9 - _`). JSON only.

## 1. Identities

Both sides hold a P-256 ECDSA signing key pair. The public key travels as the 65-byte
uncompressed point (`0x04 || X || Y`), base64url-encoded. Signatures are IEEE-P1363 raw
r/s over SHA-256 (Android converts DER ↔ raw before sending).

- Android identity: `pairingId` (16 hex chars, stable per install), `androidKey` (signing public).
- iPhone identity: `clientKey` (signing public), `clientAgreeKey` (ECDH public), `clientName`.

## 2. Android pairing QR (Wi-Fi path)

One-time JSON QR, version `v: 1`, kind `spb-wifi-pair`, valid 120 seconds
(`PAIRING_TTL_MS = 120_000L`, judged only by Android's clock):

```
v, kind: "spb-wifi-pair", pairingId, deviceName, androidKey, token (32 bytes), expiresAt,
signalUrl: "https://<site>/api/v1", signature
```

Signature input (signed by `androidKey`):

```
PhoneBridge.WebRTC.v1|pair|<pairingId>|<token>|<androidKey>|<expiresAt>|<deviceName>|<signalUrl>
```

The iPhone accepts the QR only when `signalUrl.origin` equals the page's own origin (a
mismatch becomes a guided "open that site" recovery) and the PWA re-verifies the signature
and shows the first 6 bytes of SHA-256(`androidKey`) as the key fingerprint before approval.

## 3. HTTPS signaling service

Same-origin API only (the server rejects requests whose `Origin` does not match its own
site, taking reverse-proxy `X-Forwarded-*` headers into account). Rooms are keyed by
`spb:wifi:v1:<pairingId>:<sha256(token)>` and expire after 150 seconds
(`ROOM_TTL_SECONDS = 150`). Bearer token = the QR's one-time `token`.

| Method | Path | Behaviour |
| --- | --- | --- |
| POST | `/api/v1/rooms/<pairingId>/offer` | Stores the signed offer once (`201`); duplicate → `409` |
| GET | `/api/v1/rooms/<pairingId>/offer` | `200` with the offer once, `204` while absent/waiting, `410` after use, `401` wrong token |
| POST | `/api/v1/rooms/<pairingId>/answer` | `201` once, `409` before the offer was fetched or after use |
| GET | `/api/v1/rooms/<pairingId>/answer` | `200` with the answer once, `204` while waiting, `410` after use |
| DELETE | `/api/v1/rooms/<pairingId>` | Cancels the room (`{"cancelled": true}`) |

The service carries only the signed offer/answer envelopes; messages, contacts and files never
touch it. Rooms are stored in Redis when `UPSTASH_REDIS_REST_URL`/`_TOKEN` are configured,
otherwise in single-instance in-memory state with the same TTLs.

### Offer / answer payloads

```
v: 1, kind: "spb-wifi-offer" | "spb-wifi-answer", pairingId, token, androidKey,
clientKey, clientAgreeKey, clientName, expiresAt (90 s TTL), sdp, signature
```

Signature input:

```
PhoneBridge.WebRTC.v1|<kind: offer|answer>|<pairingId>|<token>|<androidKey>|<clientKey>|
<clientAgreeKey>|<expiresAt>|<clientName>|<sha256(sdp) as base64url>
```

The offer is signed by the iPhone (`clientKey`), the answer by Android (`androidKey`).
`validateSignal` rejects SDPs containing `typ relay` candidates on both the client and the
server; neither side uses STUN or TURN.

## 4. Wi-Fi session keys and mutual authentication

Both sides derive the same 32-byte root key:

```
shared  = ECDH(clientAgreePriv, androidSigningPub)   # fixed 32-byte X coordinate
prk     = HMAC-SHA256(tokenBytes, shared)
rootKey = HMAC-SHA256(prk, "SecondPhoneBridge.WebRTC.v1|<pairingId>" || 0x01)[0..32]
clientToAndroid = HMAC-SHA256(rootKey, "client-to-android")
androidToClient = HMAC-SHA256(rootKey, "android-to-client")
```

Android left-pads the Java `KeyAgreement` output to 32 bytes because WebCrypto's
`deriveBits` always returns the fixed length.

Handshake over the data channel (plain JSON, `v: 1`):

| Packet | Sender | Fields | Proof (HMAC-SHA256) |
| --- | --- | --- | --- |
| `auth.init` | iPhone | pairingId, token, clientKey, clientAgreeKey, clientNonce (24 B) | key `clientToAndroid`, message `auth-init\|1\|<pairingId>\|<token>\|<clientKey>\|<clientAgreeKey>\|<clientNonce>` |
| `auth.ack` | Android | pairingId, token, androidKey, clientNonce, androidNonce (24 B) | key `androidToClient`, message `auth-ack\|1\|…\|<clientNonce>\|<androidNonce>\|<androidKey>` |
| `auth.confirm` | iPhone | proof | key `clientToAndroid`, message `auth-confirm\|1\|<pairingId>\|<token>\|<clientNonce>\|<androidNonce>` |
| `auth.ready` | Android | pairingId, token, androidKey, proof | key `androidToClient`, message `auth-ready\|1\|…\|<clientNonce>\|<androidNonce>\|<androidKey>` |

The iPhone reports *connected* only after verifying `auth.ready`; Android reports
*authenticated* only after verifying `auth.confirm`. Android persists the trusted
`clientKey`/`clientName` at that point and deletes the signaling room.

## 5. Secure channel framing

After authentication every packet is one JSON envelope, `v: 1`, `type: "secure"`:

```
{ "v": 1, "type": "secure", "seq": <n>, "iv": <12-byte nonce>, "data": <ciphertext> }
```

- AES-256-GCM, 12-byte random IV, 128-bit tag.
- AAD: `PhoneBridge.WebRTC.v1|<pairingId>|<direction>|<seq>` with direction
  `client-to-android` (iPhone → Android) or `android-to-client` (Android → iPhone).
  This string is byte-for-byte identical on both sides; the legacy Bluetooth transport uses
  the same `PhoneBridge.WebRTC.v1` protocol prefix inside its sealed envelopes.
- Sequence numbers start at 1 per direction; a gap or repeat is a fatal protocol error
  (replay protection). Incoming packets are processed strictly one at a time, in order.

## 6. Application events (inside the secure channel)

Plain JSON inside the sealed payload, `v: 1`. Common fields: phone, text, date
(millis since the Android `BridgeProtocol` reference epoch), simID (Android subscription id),
messageID.

| Event | Direction | Meaning |
| --- | --- | --- |
| `heartbeat` / `heartbeat.ack` | both | 10 s keepalive, 30 s dead-link cutoff, echoes `nonce` |
| `pair.revoke` / `pair.revoke.ack` | iPhone → Android | Revokes the stored trust; Android adds the key to its revocation list |
| `sync.request` / `sync.result` | iPhone → Android / reply | Full or incremental sync (contacts, conversations, call log, SIMs, battery); incremental SMS takes a `newerThanMillis` cursor |
| `contact.photo` | Android → iPhone | One contact photo keyed by stable contact id |
| `sms.send` / `sms.result` | iPhone → Android / reply | Android checks the SMS role/permissions/subscription, acks the request, then reports the carrier's real `sent`/`failed` result for the same `messageID`; requests persist across restarts so a retry never double-sends |
| `sms.received` | Android → iPhone | A new inbound SMS with its provider row identity (stable `_id`, or a deterministic fallback), `read` and delivery `status` where Android provides them |
| `sms.statuses` | Android → iPhone | Delivery/read status updates for known messages |
| `call.request` / `call.started` / `call.result` | iPhone → Android / reply | Places a call on a chosen SIM; the result is Android's real outcome, and `call.started` is not "connected" |
| `call.answer` / `call.end` / `call.state` / `call.incoming` / `call.logged` | both | Answering/ending where Android permits it, live state events, and the synced call-log entry |
| `call.audio` / `call.audio.uplink` | Android ⇄ iPhone | 20 ms frames, 8 kHz mono G.711 µ-law, 160 bytes; uplink is the iPhone microphone, downlink is the caller |
| `call.audio_status` | Android → iPhone | Probed capability `twoWay` / `downlinkOnly` / `unsupported` with an honest detail string |
| `bridge.fragment` | both | Length-prefixed fragment reassembly for app messages over 16 KB (`id`, `index`, `count`, `data`); last fragment carries the SHA-256 `fileHash` |
| `file.ack` / `file.received` / `file.error` / `file.cancel` | both | Chunked transfer with per-chunk acks, 12 MB cap, integrity check; `file.received` only after Android verified and saved the complete file |
| `error` | Android → iPhone | A request Android refused, with the real reason |

## 7. Legacy Bluetooth transport (native iPhone app only)

BLE GATT, length-prefixed frames (4-byte big-endian length), 20 ms realtime frames for
`call.audio.uplink`. Session setup: iPhone sends `hello` with its pairing id and an ECDH
public key; Android answers `hello.ack` (`pairingID`, `publicKey`), both derive a shared
symmetric key and switch to sealed envelopes (`type: "secure"`, `combined` ciphertext) with
the same event vocabulary as section 6. Incoming calls surface through CallKit
(`ios/Second Phone Bridge/CallCoordinator.swift`); call audio is relayed through the audio
session CallKit activates.

## 8. Call-audio privileges — what can and cannot be granted

`CAPTURE_AUDIO_OUTPUT` is a `signature|privileged` permission. It **cannot** be granted by
any developer/debug toggle, by `adb shell pm grant` (Android answers "Not a changeable
permission type"), or by any user-visible setting. A build only holds it when it is:

- signed with the platform key (a custom ROM or `signapk` with the platform cert), or
- installed as a privileged app under `/system/priv-app/` with a matching
  `privapp-permissions-*.xml` whitelist — possible on a rooted device.

Without it, the runtime probe in `android/app/src/main/java/com/secondphonebridge/companion/CallAudioBridge.kt`
reports what the device actually allows (`downlinkOnly`, often `unsupported`) and every
client displays that instead of pretending. The uplink playback path exists and works, but
is only reported `twoWay` when the permission is genuinely held.
