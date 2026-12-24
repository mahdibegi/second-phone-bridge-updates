# Test report — Android companion 1.3

This is a historical report for the checks run on commit `c3c0166`; it does not cover the newer Wi-Fi pairing, file-transfer hardening or uncommitted working-tree changes. It only lists checks that were actually executed, and says plainly what was not.

## Executed

All of the following ran in GitHub Actions (`ubuntu-latest`, JDK 17, Android SDK 35) on commit
`c3c0166` and passed. The job is the `Android companion` workflow; its run page carries the artifacts.

| Check | Task | Result |
| --- | --- | --- |
| G.711 µ-law codec, 5 tests: silence byte, idle decode, sign-preserving round trip within one quantisation step, sub-step collapse to silence, monotonic amplitude | `:app:testDebugUnitTest` | 5 passed |
| Kotlin compilation of every source file in the module | implied by the tasks below | no errors, warnings only (deprecated `IntentIntegrator`, `systemUiVisibility`, `EXTRA_INCOMING_NUMBER`) |
| Android resource linking — `AppTheme`, launcher icon, `values` and `values-fa` strings | `:app:processReleaseResources` | passed |
| Signed release APK | `:app:assembleRelease` | `app-release.apk` produced |
| Debug APK | `:app:assembleDebug` | `app-debug.apk` produced |
| Play bundle | `:app:bundleRelease` | `app-release.aab` produced |

What the build proves: the code compiles and links, the resources resolve, and installable packages are
produced. It does not prove the app behaves correctly on a phone.

## Not executed — and why

| Not run | Reason |
| --- | --- |
| Installation on a physical device or emulator | No Android device, emulator or `adb` is reachable from this environment. |
| UI walkthrough of Home, Settings and both pairing flows | Same reason; no instrumentation runner could be started. |
| `adb install` / launch check, package-name check on a device | Same reason. |
| Paired-device behaviour: Bluetooth LE handshake, Wi-Fi QR pairing, contact/SMS/call sync, SMS sending, call placement, call audio relay, file transfer | Requires two real phones and a carrier SIM; none of these can be simulated honestly. |
| iOS side of either pairing flow | The iPhone app and the PWA were not built or run in this session. |
| Performance, battery and memory profiling | No device. |

Anything not in the "Executed" table is unverified.

## First things to check by hand

1. Install a release APK signed with the same key as any existing installation, or install `app-debug.apk` on an Android 10+ phone; the app opens on Home with both cards.
2. Configure the PWA's Upstash-backed HTTPS signaling service. **Secure Wi-Fi** → Android displays
   one QR; the iPhone scans it once and approves the Android name and fingerprint. Signed WebRTC
   signaling then exchanges automatically, and both sides report authenticated only after mutual proof.
3. **Legacy Bluetooth** → the native iPhone app pairs from the QR, then a sync brings contacts,
   conversations and call history across.
4. Deny a permission and confirm the screen explains what is missing instead of failing silently.
5. Rotate to Persian (or set the phone language) and confirm the layout mirrors and text fits.

