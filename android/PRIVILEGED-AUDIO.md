# Two-way cellular call audio on a rooted device (privileged install)

This is the **only** way an ordinary (non-platform-signed) build of the companion can hold
`android.permission.CAPTURE_AUDIO_OUTPUT` and relay both call directions:

- downlink: the caller's voice, captured on Android, streamed to the iPhone (8 kHz G.711 µ-law);
- uplink: the iPhone microphone, played back into the cellular call.

`CAPTURE_AUDIO_OUTPUT` is a `signature|privileged` permission. Android refuses to grant it at
runtime — `pm grant` answers "Not a changeable permission type", Developer options and
"Wireless debugging" have no switch for it, and the runtime probe in `CallAudioBridge.kt`
reports `downlinkOnly` or `unsupported` when the build does not hold it. The permission is only
given at install time to an app that is platform-signed **or** whitelisted in
`/system/etc/permissions/privapp-permissions-*.xml` while installed under `/system/priv-app/`.

The committed files make that install possible on a rooted (Magisk/KernelSU) device:

- `android/privapp/privapp-permissions-com.secondphonebridge.companion.xml` — the whitelist
  that grants the permission to our package when privileged.
- `android/scripts/build-magisk-module.sh` — packages a built APK plus the whitelist into a
  Magisk module zip (systemless overlay: no direct `/system` remount needed).

No app code changes are needed: the existing probe detects the privileged grant at runtime and
reports `twoWay`; the iPhone then enables the microphone uplink automatically.

## What this requires, honestly

1. **An unlocked bootloader.** On Xiaomi/POCO (the M2010J19CG ships MIUI) unlocking uses the
   official *Mi Unlock* tool from a Windows PC, needs a Mi account, a waiting period of days,
   and **wipes the whole phone**.
2. **Root via Magisk** (patch the boot image with the Magisk app, flash the patched image).
   KernelSU or another root manager also works; the module installer detects it.
3. Android 10+ (the app's own floor) — privileged audio capture works on 10–15.

Unlocking voids the warranty and, if done wrong, can brick the device. Do it only on a phone
you are willing to take that risk on.

## Steps

1. Build the companion APK:
   ```bash
   cd android
   ./gradlew :app:assembleRelease        # or :app:assembleDebug
   ```
2. Package the privileged module:
   ```bash
   ./scripts/build-magisk-module.sh      # uses app/build/outputs/apk/release/app-release.apk
   ```
3. Copy `dist/SecondPhoneBridge-privapp-module.zip` to the phone (USB, Wi-Fi, anything).
4. In the Magisk app: **Modules → Install from storage** → pick the zip → reboot.
5. Uninstall the ordinary companion first if it is installed (the priv-app replaces it; keeping
   both causes package conflicts).
6. After reboot, pair the iPhone again. The audio check in **Settings → Call controls and audio**
   should now report two-way; the PWA/native app shows "two-way call audio" and the iPhone
   microphone button works during calls.

## Verifying

```bash
adb shell dumpsys package com.secondphonebridge.companion | grep CAPTURE_AUDIO_OUTPUT
# expect: "granted=true" (and the app installed under /system/priv-app/SecondPhoneBridge/)
```

If `granted=false`, the whitelist file did not land in `/system/etc/permissions/` (check the
module's files under `/data/adb/modules/secondphonebridge_privapp/system/…` after reboot) or the
ROM enforces strict signer checks; some custom ROMs additionally require the priv-app to be
platform-signed. In that case the probe still reports the truth instead of pretending.

## What "Wireless debugging" can and cannot do here

The Developer options screen (**Wireless debugging**, the one with *IP address & Port* and
*Pair device with pairing code*) provides **adb over Wi-Fi**. It is useful in this workflow only
as a way to reach the phone from a PC without a cable — e.g. `adb connect <ip>:<port>` to copy
files or run the `dumpsys` check above after root is already set up. On a stock, non-rooted
phone it grants nothing: `adb` runs as the `shell` user, which cannot grant signature or
privileged permissions, and `adb root` is disabled on production builds. The permission path
above (privileged install on a rooted device) is the actual mechanism.
