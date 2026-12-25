# Install PhoneBridge PWA on iPhone

The PWA includes a direct, authenticated Wi-Fi pairing flow with the Android companion. After that encrypted connection is authenticated, it syncs real Android contacts, SMS, call history, SIM and battery data, sends SMS replies or call requests, and sends files to Android. It is not a replacement for the native iPhone app and cannot read iPhone SMS or relay iPhone cellular call audio.

## Install from Safari

1. Open the HTTPS PWA address in Apple Safari on the iPhone. Do not use an in-app browser for installation.
2. Tap Share.
3. Choose Add to Home Screen.
4. Keep the suggested name (or edit it), then tap Add.
5. Launch the new Home Screen icon. The app should open without Safari's browser chrome.

## Pair over Wi-Fi

The same-origin HTTPS signaling service must be configured before pairing. For the FreeMilk deployment, create an Upstash Redis database at <https://console.upstash.com/redis>, enter its HTTPS REST URL and Standard REST token as `UPSTASH_REDIS_REST_URL` and `UPSTASH_REDIS_REST_TOKEN` in Project Details, then publish again. The PWA reports signaling unavailable until both values are present.

1. Connect both phones to the same non-isolated Wi-Fi network and keep the PWA open in Safari or its Home Screen app.
2. On Android, open Secure Wi-Fi and choose Show one-time QR.
3. In the PWA, choose Pair / reconnect, allow camera access and scan the Android QR once. Check the Android name and key fingerprint, then approve on the iPhone.
4. Keep the PWA open while signed WebRTC offer/answer signaling exchanges automatically over HTTPS. Android does not scan a QR, and the iPhone does not scan a second QR. The connection appears only after both devices authenticate.

The HTTPS service carries only signed offer/answer signaling and stores a token-hash-bound Redis room for at most 150 seconds; it does not carry messages, contacts or files. WebRTC uses direct host candidates with no STUN, TURN or payload relay. Guest Wi-Fi isolation, VPNs and router policies can block direct connections. The Android QR and signaling room expire; restart with a fresh Android QR after cancellation or timeout. Disconnect preserves the trusted pairing; Forget revokes the identity when connected and removes the browser's saved keys. If the PWA is offline when forgotten locally, also use Forget on Android.

After authentication, the direct connection syncs only what Android's permissions allow and reports unavailable fields or failed actions honestly. Real copies are kept in PWA memory for the session and are removed by Forget. Safari camera and WebRTC behavior must still be confirmed on real devices.

If Add to Home Screen is missing, confirm the page is open in Safari and is served over HTTPS. iOS Safari does not use the Chromium `beforeinstallprompt` install flow; the Share sheet is the installation path.

## Offline shell and updates

Load the PWA once while online so its service worker can cache the app shell. Each shell file is cached separately, so one slow asset cannot leave the whole installation without an offline shell; the app document itself is the only file whose failure stops the install. If the shell has not been stored yet and the phone is offline, the app shows a short offline page instead of a browser error.

After a new version is published, reopen the PWA while online; if an update is waiting, Home and Settings show the update card, and the app reloads into that version only when the button is tapped. Offline mode covers only the installed shell, not live phone data: pairing, sync and file transfer need the network and both phones.

## Verification still required on a physical iPhone

The repository tooling can publish the HTTPS preview, but cannot add the app to the user's Home Screen. Verify the steps above on a real iPhone and record the iOS version, Safari version, successful standalone launch and offline-shell result in `docs/pwa-verification.md` before calling installation verified. The old `sample-preview.html` page stays a separate demo page with its own demo-only banner and is never the installed app.
