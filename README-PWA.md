# PhoneBridge PWA

This repository keeps the iOS app, Android companion and an installable web app. The PWA is served from the repository root as plain static files, with no build step, remote JavaScript dependency or backend. Its QR scanner and generator libraries are bundled locally.

## Run/deploy

Serve the repository root over HTTPS. FreeMilk Run publishes the web app preview over HTTPS. For any other hosting, configure HTTPS and serve `index.html`, `manifest.webmanifest`, `sw.js`, `app.css`, `app.js`, `app-data.js`, `wifi-copy.js`, `wifi-transport.js`, `vendor/` and `icons/` from the same origin.

## iPhone install

Open the HTTPS address in Safari → Share → Add to Home Screen → Add. Details and verification instructions are in [docs/pwa-installation.md](docs/pwa-installation.md).

## Current scope and limitations

The installable PWA now includes Home, Calls, Messages, Contacts, Search, Call Log and Settings workflows, seven interface languages, RTL layouts, dark appearance support, and an explicitly local-only sample mode. Sample replies, contact notification rules, search history, call-log filtering and text export work in the browser and are marked as demo actions/data. The previous interactive sample page remains at `sample-preview.html`.

The PWA supports direct Wi-Fi pairing through a one-time Android QR, an iPhone-generated signed offer QR, and an Android-signed answer QR. It uses host-only WebRTC with no STUN, TURN, HTTP, self-signed certificate or network relay; peers authenticate P-256 identities and protect channel packets with AES-GCM. The connected indicator appears only after the mutual authentication handshake succeeds. Both phones must share an unrestricted Wi-Fi network, and iPhone Safari must be served over HTTPS with camera access and WebRTC support.

This milestone establishes the secure transport only. It does not sync contacts, SMS, call history or SIM data, send SMS/calls, transfer files, deliver phone notifications or relay call audio. Browser pairing keys are non-extractable CryptoKeys persisted in IndexedDB, not an iOS Keychain vault; browser storage can be cleared. Sample content remains local-only and is never presented as real phone data.

The feature inventory and device checks are in `docs/feature-parity-checklist.md` and `docs/pwa-verification.md`. Source implementation and preview publication do not count as a physical-device test; verify pairing, interruption, timeout, disconnect, forget/revoke and permissions on real iPhone Safari and Android hardware.
