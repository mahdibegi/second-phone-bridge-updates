# PhoneBridge PWA

This repository keeps the iOS app, Android companion and an installable web app. The PWA is served by the small Node.js server in `server.js`, which also provides expiring HTTPS signaling rooms for the direct Wi-Fi pairing flow. Its QR scanner is bundled locally; no client-side third-party scripts are loaded.

## Run/deploy

Run the top-level Dockerfile on a host that provides HTTPS and sets `PORT`. Configure `UPSTASH_REDIS_REST_URL` and `UPSTASH_REDIS_REST_TOKEN` for short-lived shared signaling state; without them, the PWA remains usable but Wi-Fi pairing reports that signaling is unavailable. Create an Upstash Redis database at <https://console.upstash.com/redis> and enter its HTTPS REST URL and Standard REST token in FreeMilk Project Details, then publish again. FreeMilk Run builds and publishes the server app preview. The Android build defaults to `https://second-phone-bridge-oanz--preview.freemilk.app/api/v1`; for another deployment, set the Gradle property `spbSignalingBaseUrl` or environment variable `SPB_SIGNALING_BASE_URL` to that PWA origin ending in `/api/v1`. The Android QR is rejected by the PWA if its URL does not match the PWA's own origin.

## iPhone install

Open the HTTPS address in Safari → Share → Add to Home Screen → Add. Details and verification instructions are in [docs/pwa-installation.md](docs/pwa-installation.md).

## Current scope and limitations

The installable PWA now includes Home, Calls, Messages, Contacts, Search, Call Log and Settings workflows, seven interface languages, RTL layouts, dark appearance support, and an explicitly local-only sample mode. Sample replies, contact notification rules, search history, call-log filtering and text export work in the browser and are marked as demo actions/data. The previous interactive sample page remains at `sample-preview.html`.

The PWA supports a one-scan Wi-Fi flow: scan Android's signed, short-lived QR, confirm the Android name and key fingerprint on the iPhone, then exchange signed WebRTC offer/answer signaling automatically through same-origin HTTPS endpoints. The server stores only token-hash-bound signaling data in Redis with a short TTL; the data channel remains direct, host-only WebRTC with no STUN, TURN or payload relay. Peers authenticate P-256 identities and protect channel packets with AES-GCM. Connected appears only after mutual authentication succeeds. Both phones must share an unrestricted Wi-Fi network, and iPhone Safari must be served over HTTPS with camera access and WebRTC support.

This milestone establishes the secure transport only. It does not sync contacts, SMS, call history or SIM data, send SMS/calls, transfer files, deliver phone notifications or relay call audio. Browser pairing keys are non-extractable CryptoKeys persisted in IndexedDB, not an iOS Keychain vault; browser storage can be cleared. Sample content remains local-only and is never presented as real phone data.

The feature inventory and device checks are in `docs/feature-parity-checklist.md` and `docs/pwa-verification.md`. Source implementation and preview publication do not count as a physical-device test; verify pairing, interruption, timeout, disconnect, forget/revoke and permissions on real iPhone Safari and Android hardware.
