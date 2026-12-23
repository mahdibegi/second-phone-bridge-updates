# Install PhoneBridge PWA on iPhone

The PWA includes a direct, authenticated Wi-Fi pairing flow with the Android companion. This milestone establishes the encrypted connection only; phone data sync, SMS, calls and transfers are not connected.

## Install from Safari

1. Open the HTTPS PWA address in Apple Safari on the iPhone. Do not use an in-app browser for installation.
2. Tap Share.
3. Choose Add to Home Screen.
4. Keep the suggested name (or edit it), then tap Add.
5. Launch the new Home Screen icon. The app should open without Safari's browser chrome.

## Pair over Wi-Fi

1. Connect both phones to the same non-isolated Wi-Fi network and keep the PWA open in Safari or its Home Screen app.
2. On Android, open Secure Wi-Fi and choose Show one-time QR.
3. In the PWA, choose Pair / reconnect, allow camera access and scan the Android QR. Confirm the Android device shown.
4. Show the offer QR from the PWA to Android. On Android choose Scan iPhone offer and approve the iPhone if it is a new identity.
5. Scan the answer QR displayed by Android with the PWA. The connection is shown only after both devices authenticate.

Signaling is exchanged only by QR. WebRTC uses direct host candidates with no STUN, TURN, HTTP, self-signed certificate or relay service. Guest Wi-Fi isolation, VPNs and router policies can block direct connections. A QR and its signaling expire; restart pairing with a fresh Android QR after cancellation or timeout. Disconnect preserves the trusted pairing; Forget revokes the identity when connected and removes the browser's saved keys. If the PWA is offline when forgotten locally, also use Forget on Android.

The secure connection does not sync contacts, messages, calls or SIM data in this milestone. Safari camera and WebRTC behavior must still be confirmed on real devices.

If Add to Home Screen is missing, confirm the page is open in Safari and is served over HTTPS. iOS Safari does not use the Chromium `beforeinstallprompt` install flow; the Share sheet is the installation path.

## Offline shell and updates

Load the PWA once while online so its service worker can cache the app shell. After a new version is published, reopen the PWA while online; if an update is waiting, use the in-app Update available button and the app will reload into that version. Offline mode currently covers only the install shell, not phone data or queued SMS.

## Verification still required on a physical iPhone

The repository tooling can publish the HTTPS preview, but cannot add the app to the user's Home Screen. Verify the steps above on a real iPhone and record the iOS version, Safari version, successful standalone launch and offline-shell result in `docs/pwa-verification.md` before calling installation verified.
