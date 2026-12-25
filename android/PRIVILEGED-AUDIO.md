# Two-way cellular call audio on a rooted device (privileged install)

**This install is optional.** The companion runs completely on an ordinary, unrooted phone:
pairing, contacts, SMS, calls, files and the microphone-into-call test all work without any
privileged permission. Rooting is only ever needed for **downlink** capture — reading the
caller's voice out of the cellular call — on ROMs that forbid it to ordinary apps.

## Why there is no non-root way to capture caller audio

Every legitimate non-root path is closed by Android itself, not by this app:

- **The capture source is privilege-gated.** `VOICE_DOWNLINK`/`VOICE_CALL` recording requires
  `CAPTURE_AUDIO_OUTPUT`, a `signature|privileged` permission. On Android 10+ an ordinary app
  may open the source, but the platform feeds it silence or refuses it — exactly what the
  runtime probe reports. Developer options and **Wireless debugging** cannot help either: the
  `shell` user (and therefore ADB or Shizuku) cannot grant `signature|privileged` permissions,
  and `adb root` is disabled on production builds.
- **Playback capture excludes calls.** Android 10's MediaProjection audio capture
  (`AudioPlaybackCaptureConfiguration`) explicitly never captures cellular call audio.
- **A Bluetooth headset route is not a capture route.** The phone's cellular audio only leaves
  through its own HFP link, which an iPhone app cannot terminate (iOS apps cannot act as
  audio-profile peripherals) and another Android app cannot tap.

So the only unlock for the caller's voice on this ROM family is a privileged install
(below). The microphone direction — the iPhone's voice into the call — never needed it.

The two audio directions have different requirements:

- **Downlink (Android → iPhone):** capturing another app's cellular call needs
  `android.permission.CAPTURE_AUDIO_OUTPUT`, a `signature|privileged` permission Android grants
  only to a platform-signed or privileged-whitelisted install. Without it, the probe reports
  `downlinkOnly` or `unsupported` and the iPhone shows the fallback. This is the only part that
  can need a rooted (Magisk/KernelSU) privileged install.
- **Uplink (iPhone microphone → Android call):** an ordinary build can already attempt this,
  because playing into the voice-communication stream needs no privileged permission. But a
  locally playing AudioTrack proves nothing, so the companion ships a device-level test: during
  a real call it plays a short tone, the user confirms what the other side heard, and only a
  confirmed result enables the iPhone microphone. No root is required for the test or the uplink.

The rest of this file describes the optional privileged install for downlink capture.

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
reports readable downlink capture; the iPhone then streams the caller to the earpiece. The
microphone uplink does not depend on this install at all — it is gated by the tone test, which
runs on any install.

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
   should now report readable caller audio; the iPhone then plays the caller during calls. The
   separate **Test voice into the call** card on the same screen decides the microphone uplink,
   and works the same on an unrooted install.

### Without a PC: the release channel ships a ready module

The `latest` release on the updates repository also contains
`second-phone-bridge-privapp-module.zip` (plus a `.sha256`), built from the same signed APK the
channel publishes. Download it on the phone, uninstall the ordinary companion, and flash it in
the Magisk app — no computer needed for the packaging step.

### Manual fallback (root shell, no module installer)

If the module installer ever fails, the same overlay can be laid down by hand from a root shell
(`adb shell` → `su`, or the app's terminal):

```sh
su
MOD=/data/adb/modules/secondphonebridge_privapp
mkdir -p $MOD/system/priv-app/SecondPhoneBridge $MOD/system/etc/permissions
cp /sdcard/SecondPhoneBridge.apk $MOD/system/priv-app/SecondPhoneBridge/SecondPhoneBridge.apk
cp /sdcard/privapp-permissions-com.secondphonebridge.companion.xml \
   $MOD/system/etc/permissions/privapp-permissions-com.secondphonebridge.companion.xml
cat > $MOD/module.prop <<'EOF'
id=secondphonebridge_privapp
name=Second Phone Bridge (privileged call audio)
version=1.0
versionCode=1
author=PhoneBridge
description=Privileged install of the Second Phone Bridge companion for two-way call audio.
EOF
chmod -R 644 $MOD/system; chmod 644 $MOD/module.prop
reboot
```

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
